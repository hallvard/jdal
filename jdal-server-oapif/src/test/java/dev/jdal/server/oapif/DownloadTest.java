package dev.jdal.server.oapif;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.*;
import dev.jdal.srs.CoordinateTransformation;
import dev.jdal.srs.SpatialReference;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The download of an area as GeoPackage. */
class DownloadTest {

  @TempDir Path dir;

  private Dataset data;
  private FeatureServer server;
  private final HttpClient client = HttpClient.newHttpClient();
  private int files;

  /** Points at longitude 5..14, latitude 60: in WGS 84, in UTM 33, and a table without geometry. */
  @BeforeEach
  void start() throws IOException {
    String path = dir.resolve("data.gpkg").toString();
    try (Dataset ds = Jdal.create("GPKG", path, Map.of())) {
      for (int epsg : new int[] {4326, 25833}) {
        Layer l =
            ds.createLayer(
                FeatureType.of(
                    "e" + epsg,
                    GeometryType.POINT,
                    SpatialReference.fromEpsg(epsg),
                    List.of(FieldDefn.of("x", FieldType.INTEGER))),
                Map.of());
        var t = CoordinateTransformation.between(SpatialReference.WGS84, l.type().srs());
        for (int x = 5; x < 15; x++) {
          l.insert(
              Feature.builder(l.type()).set("x", x).geometry(t.transform(Point.xy(x, 60))).build());
        }
      }
      Layer table =
          ds.createLayer(
              FeatureType.of("codes", List.of(FieldDefn.of("code", FieldType.STRING))), Map.of());
      table.insert(Feature.builder(table.type()).set("code", "a").build());
    }
    data = Jdal.open(path);
    server = FeatureServer.start(data, ServerOptions.defaults().withPort(0).withCors(true));
  }

  @AfterEach
  void stop() {
    server.close();
    data.close();
    client.close();
  }

  private HttpResponse<byte[]> send(HttpRequest.Builder request) throws Exception {
    return client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
  }

  private HttpResponse<byte[]> get(String path) throws Exception {
    return send(HttpRequest.newBuilder(server.uri().resolve(path)));
  }

  private HttpResponse<byte[]> post(String json) throws Exception {
    URI uri = server.uri().resolve("download");
    return send(
        HttpRequest.newBuilder(uri)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(json)));
  }

  /** The values of x per layer of the downloaded file. */
  private Map<String, List<Object>> contents(HttpResponse<byte[]> r) throws IOException {
    assertEquals(200, r.statusCode(), new String(r.body(), StandardCharsets.UTF_8));
    assertEquals(
        "application/geopackage+sqlite3", r.headers().firstValue("Content-Type").orElseThrow());
    Path file = Files.write(dir.resolve("got" + files++ + ".gpkg"), r.body());
    var out = new java.util.LinkedHashMap<String, List<Object>>();
    try (Dataset ds = Jdal.open(file.toString())) {
      for (Layer l : ds.layers()) {
        try (Stream<Feature> s = l.features()) {
          out.put(l.name(), s.map(f -> f.get(0)).toList());
        }
      }
    }
    return out;
  }

  private static final List<Object> SEVEN_TO_NINE = List.of(7, 8, 9);

  @Test
  void aBoxTakesTheFeaturesOfEveryCollectionInIt() throws Exception {
    var r = get("download?bbox=6.5,59,9.5,61");
    assertEquals(
        Map.of("e4326", SEVEN_TO_NINE, "e25833", SEVEN_TO_NINE), contents(r));
    assertEquals(
        "attachment; filename=\"download.gpkg\"",
        r.headers().firstValue("Content-Disposition").orElseThrow());
    // latitude first in the EPSG CRS
    assertEquals(
        Map.of("e4326", SEVEN_TO_NINE),
        contents(
            get(
                "download?collections=e4326&bbox=59,6.5,61,9.5"
                    + "&bbox-crs=http://www.opengis.net/def/crs/EPSG/0/4326")));
  }

  @Test
  void aPolygonAndAnotherCrs() throws Exception {
    // a triangle that holds the points at 7, 8 and 9, in longitude and latitude
    String body =
        "{\"collections\": [\"e25833\"], \"area\": {\"type\": \"Polygon\", \"coordinates\":"
            + " [[[6.5, 59.9], [9.5, 59.9], [9.5, 60.5], [6.5, 59.9]]]},"
            + " \"crs\": \"http://www.opengis.net/def/crs/EPSG/0/3857\"}";
    var r = post(body);
    assertEquals(Map.of("e25833", SEVEN_TO_NINE), contents(r));
    try (Dataset ds = Jdal.open(dir.resolve("got0.gpkg").toString())) {
      Layer l = ds.layers().getFirst();
      assertEquals(3857, l.type().srs().epsg());
      assertEquals(7 * 111_319.49, l.feature(3).orElseThrow().geometry().envelope().minX(), 10);
    }
  }

  @Test
  void aLargeAreaIsNotProjected() throws Exception {
    assertEquals(
        10, contents(get("download?collections=e25833&bbox=-100,0,100,80")).get("e25833").size());
  }

  @Test
  void withoutAnAreaEverythingIsTakenAlsoTables() throws Exception {
    var all = contents(get("download"));
    assertEquals(10, all.get("e4326").size());
    assertEquals(List.of("a"), all.get("codes"));
  }

  @Test
  void limitsAndMistakes() throws Exception {
    assertStatus(400, get("download?bbox=1,2,3"), "bbox needs 4 numbers");
    assertStatus(400, get("download?bbox=9,59,6,61"), "minimum above");
    assertStatus(400, get("download?collections=nothing"), "No collection nothing");
    assertStatus(400, get("download?collections=codes&bbox=1,2,3,4"), "no geometry");
    assertStatus(400, get("download?limit=3"), "Unknown parameter");
    assertStatus(400, get("download?crs=EPSG:25833"), "Unsupported CRS");
    assertStatus(400, post("{"), "not JSON");
    assertStatus(400, post("{\"polygon\": 1}"), "Unknown member");
    assertStatus(
        400,
        post("{\"area\": {\"type\": \"Point\", \"coordinates\": [1, 2]}}"),
        "Polygon or MultiPolygon");
    assertStatus(
        400,
        post("{\"area\": {\"type\": \"Polygon\", \"coordinates\": [[[1, 2], [3, 4]]]}}"),
        "not closed");
    assertStatus(413, post(" ".repeat(1_000_001)), "too large");
    server.close();
    server = FeatureServer.start(data, ServerOptions.defaults().withPort(0).withDownloadLimit(5));
    assertStatus(400, get("download?collections=e4326"), "More than 5 features");
    assertStatus(400, get("download?bbox=6.5,59,9.5,61"), "More than 5 features"); // 3 + 3
    assertEquals(3, contents(get("download?collections=e4326&bbox=6.5,59,9.5,61")).get("e4326").size());
    server.close();
    server = FeatureServer.start(data, ServerOptions.defaults().withPort(0).withDownloadLimit(0));
    assertStatus(404, get("download"), "No such resource");
    assertFalse(new String(get("").body(), StandardCharsets.UTF_8).contains("download"));
  }

  @Test
  void aSimplifiedAreaTakesTheSameFeatures() throws Exception {
    // a notch from below leaves out the points at 9 and 10, which a hull of the area takes in
    String area =
        "\"area\": {\"type\": \"Polygon\", \"coordinates\": [[[6.5, 59.9], [8.5, 59.9],"
            + " [8.5, 60.2], [10.5, 60.2], [10.5, 59.9], [12.5, 59.9], [12.5, 60.5], [6.5, 60.5],"
            + " [6.5, 59.9]]]}";
    List<Object> outsideTheNotch = List.of(7, 8, 11, 12);
    for (double simplification : new double[] {0, 1, 0.1, 4, 1000}) {
      server.close();
      server =
          FeatureServer.start(
              data,
              ServerOptions.defaults().withPort(0).withAreaSimplification(simplification));
      // in the CRS of the area, and in another
      assertEquals(
          Map.of("e4326", outsideTheNotch, "e25833", outsideTheNotch),
          contents(post("{\"collections\": [\"e4326\", \"e25833\"], " + area + "}")),
          "simplification " + simplification);
      var json =
          post("{\"collections\": [\"e25833\"], \"f\": \"geojson\", " + area + "}");
      assertEquals(
          outsideTheNotch.size(),
          new String(json.body(), StandardCharsets.UTF_8).split("\"x\":", -1).length - 1);
    }
    // the features that only the hull takes do not count against the limit
    server.close();
    server =
        FeatureServer.start(
            data,
            ServerOptions.defaults().withPort(0).withAreaSimplification(0.1).withDownloadLimit(4));
    assertEquals(
        Map.of("e4326", outsideTheNotch),
        contents(post("{\"collections\": [\"e4326\"], " + area + "}")));
  }

  @Test
  void methodsAndPreflight() throws Exception {
    URI download = server.uri().resolve("download");
    var head =
        send(HttpRequest.newBuilder(download).method("HEAD", HttpRequest.BodyPublishers.noBody()));
    assertEquals(405, head.statusCode());
    var preflight =
        send(HttpRequest.newBuilder(download).method("OPTIONS", HttpRequest.BodyPublishers.noBody()));
    assertEquals(204, preflight.statusCode());
    assertTrue(
        preflight.headers().firstValue("Access-Control-Allow-Methods").orElseThrow().contains("POST"));
    var post =
        send(
            HttpRequest.newBuilder(server.uri().resolve("collections"))
                .POST(HttpRequest.BodyPublishers.ofString("{}")));
    assertEquals(405, post.statusCode());
  }

  private static void assertStatus(int status, HttpResponse<byte[]> r, String message) {
    String body = new String(r.body(), StandardCharsets.UTF_8);
    assertEquals(status, r.statusCode(), body);
    assertTrue(body.contains(message), body);
  }
}
