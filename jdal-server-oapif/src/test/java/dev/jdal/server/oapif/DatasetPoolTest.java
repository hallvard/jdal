package dev.jdal.server.oapif;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.*;
import dev.jdal.srs.SpatialReference;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DatasetPoolTest {

  @TempDir Path dir;

  private String path;

  /** Every dataset that was opened. */
  private final List<Spy> opened = new CopyOnWriteArrayList<>();

  /** What reading features does first, in every dataset. */
  private volatile Runnable onRead = () -> {};

  private final AtomicBoolean databaseDown = new AtomicBoolean();

  /** A dataset that can be watched and broken. */
  private final class Spy implements Dataset {
    private final Dataset data = Jdal.open(path);
    volatile boolean broken;
    volatile boolean closed;

    @Override
    public String name() {
      return data.name();
    }

    @Override
    public Driver driver() {
      return data.driver();
    }

    @Override
    public List<Layer> layers() {
      Layer layer = data.layers().getFirst();
      return List.of(
          new Layer() {
            @Override
            public String name() {
              return layer.name();
            }

            @Override
            public FeatureType type() {
              return layer.type();
            }

            @Override
            public Set<Capability> capabilities() {
              return layer.capabilities();
            }

            @Override
            public Stream<Feature> features() {
              onRead.run();
              if (broken) throw new JdalException("connection lost");
              return layer.features();
            }
          });
    }

    @Override
    public boolean isUsable() {
      return !broken;
    }

    @Override
    public void close() {
      closed = true;
      data.close();
    }
  }

  private final Supplier<Dataset> datasets =
      () -> {
        if (databaseDown.get()) throw new JdalException("password is secret, and no database");
        Spy spy = new Spy();
        opened.add(spy);
        return spy;
      };

  @BeforeEach
  void data() {
    path = dir.resolve("data.gpkg").toString();
    try (Dataset ds = Jdal.create("GPKG", path, Map.of())) {
      Layer l =
          ds.createLayer(
              FeatureType.of(
                  "places",
                  GeometryType.POINT,
                  SpatialReference.WGS84,
                  List.of(FieldDefn.of("n", FieldType.INTEGER))),
              Map.of());
      for (int n = 0; n < 50; n++) {
        l.insert(Feature.builder(l.type()).set("n", n).geometry(Point.xy(n % 10, 60)).build());
      }
    }
  }

  private static ServerOptions options() {
    return ServerOptions.defaults().withConnections(4);
  }

  private record Answer(int status, Map<String, String> headers, String body) {}

  private static Answer ask(FeatureApi api, ApiRequest request) throws IOException {
    try (ApiResponse r = api.handle(request)) {
      var out = new ByteArrayOutputStream();
      r.writeTo(out);
      return new Answer(r.status(), r.headers(), out.toString(StandardCharsets.UTF_8));
    }
  }

  private static Answer get(FeatureApi api, String path, String query) throws IOException {
    return ask(api, ApiRequest.get(path, query, "http://host/api"));
  }

  private static final String ITEMS = "/collections/places/items";

  private static String features(Answer a) {
    assertEquals(200, a.status(), a.body());
    return a.body().replaceAll("\"timeStamp\":\"[^\"]*\"", "");
  }

  @Test
  void requestsReadSideBySide() throws Exception {
    try (FeatureApi api = new FeatureApi(datasets, options());
        var threads = Executors.newFixedThreadPool(2)) {
      var together = new CyclicBarrier(2);
      onRead =
          () -> {
            try {
              together.await(10, TimeUnit.SECONDS); // only passes if both are reading
            } catch (Exception e) {
              throw new IllegalStateException(e);
            }
          };
      Future<Answer> a = threads.submit(() -> get(api, ITEMS, "limit=1"));
      Future<Answer> b = threads.submit(() -> get(api, ITEMS, "limit=1"));
      assertEquals(200, a.get(20, TimeUnit.SECONDS).status());
      assertEquals(200, b.get(20, TimeUnit.SECONDS).status());
      assertEquals(2, opened.size());
    }
  }

  @Test
  void manyRequestsAtOnceAnswerAsOneAtATime() throws Exception {
    List<String> queries =
        List.of("limit=3", "limit=5&offset=20", "n=7", "bbox=2,59,4,61", "limit=2&n=13");
    try (FeatureApi api = new FeatureApi(datasets, options());
        var threads = Executors.newFixedThreadPool(16)) {
      List<String> expected = new ArrayList<>();
      for (String q : queries) expected.add(features(get(api, ITEMS, q)));
      List<Future<String>> answers = new ArrayList<>();
      for (int i = 0; i < 400; i++) {
        String q = queries.get(i % queries.size());
        answers.add(threads.submit(() -> features(get(api, ITEMS, q))));
      }
      for (int i = 0; i < answers.size(); i++) {
        assertEquals(expected.get(i % queries.size()), answers.get(i).get(60, TimeUnit.SECONDS));
      }
      assertTrue(opened.size() <= 4, "no more than the connections allowed: " + opened.size());
    }
    assertTrue(opened.stream().allMatch(s -> s.closed), "the pool closes what it opened");
  }

  @Test
  void aLostDatasetIsReplaced() throws Exception {
    try (FeatureApi api = new FeatureApi(datasets, options())) {
      String before = features(get(api, ITEMS, "limit=3"));
      opened.forEach(s -> s.broken = true);
      assertEquals(before, features(get(api, ITEMS, "limit=3")));
      assertEquals(2, opened.size());
      assertTrue(opened.getFirst().closed);

      // while no new one can be opened, say so without saying why
      opened.forEach(s -> s.broken = true);
      databaseDown.set(true);
      Answer down = get(api, ITEMS, "limit=3");
      assertEquals(503, down.status());
      assertFalse(down.body().contains("secret"), down.body());
      databaseDown.set(false);
      assertEquals(before, features(get(api, ITEMS, "limit=3")));
    }
  }

  @Test
  void otherFailuresKeepTheDataset() throws Exception {
    try (FeatureApi api = new FeatureApi(datasets, options())) {
      onRead =
          () -> {
            throw new JdalException("a bug");
          };
      assertEquals(500, get(api, ITEMS, "limit=3").status());
      onRead = () -> {};
      assertEquals(200, get(api, ITEMS, "limit=3").status());
      assertEquals(400, get(api, ITEMS, "wrong=1").status());
      assertEquals(1, opened.size());
    }
  }

  @Test
  void downloadsAreLimitedAndLeaveRoomForOthers() throws Exception {
    var started = new CountDownLatch(1);
    var go = new CountDownLatch(1);
    var first = new AtomicBoolean(true);
    ApiRequest download =
        new ApiRequest("GET", "/download", null, "http://host", new ByteArrayInputStream(new byte[0]));
    try (FeatureApi api = new FeatureApi(datasets, options().withConcurrentDownloads(1));
        var threads = Executors.newSingleThreadExecutor()) {
      onRead =
          () -> {
            if (first.getAndSet(false)) {
              started.countDown();
              try {
                go.await(10, TimeUnit.SECONDS);
              } catch (InterruptedException e) {
                throw new IllegalStateException(e);
              }
            }
          };
      Future<Integer> slow = threads.submit(() -> ask(api, download).status());
      assertTrue(started.await(10, TimeUnit.SECONDS));
      Answer second = ask(api, download);
      assertEquals(503, second.status());
      assertEquals("10", second.headers().get("Retry-After"));
      assertEquals(200, get(api, ITEMS, "limit=1").status()); // while the download goes on
      go.countDown();
      assertEquals(200, slow.get(20, TimeUnit.SECONDS));
      assertEquals(200, ask(api, download).status());
    }
  }

  @Test
  void aCallersDatasetIsLeftOpen() throws Exception {
    Spy mine = new Spy();
    try (FeatureApi api = new FeatureApi(mine, options())) {
      assertEquals(200, get(api, ITEMS, "limit=1").status());
      mine.broken = true; // there is nothing to replace it with
      assertEquals(500, get(api, ITEMS, "limit=1").status());
    }
    assertFalse(mine.closed);
    mine.close();
  }
}
