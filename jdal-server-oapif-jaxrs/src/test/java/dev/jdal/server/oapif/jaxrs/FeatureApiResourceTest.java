package dev.jdal.server.oapif.jaxrs;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import dev.jdal.core.Dataset;
import dev.jdal.core.Jdal;
import dev.jdal.core.Layer;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldType;
import dev.jdal.geom.GeometryType;
import dev.jdal.geom.Point;
import dev.jdal.server.oapif.FeatureApi;
import dev.jdal.server.oapif.FeatureServer;
import dev.jdal.server.oapif.ServerOptions;
import dev.jdal.srs.SpatialReference;
import jakarta.ws.rs.Path;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import org.glassfish.jersey.jdkhttp.JdkHttpServerFactory;
import org.glassfish.jersey.server.ResourceConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The resource, run by Jersey, answers as the stand-alone server does. */
class FeatureApiResourceTest {

  @Path("/features")
  public static class Features extends FeatureApiResource {
    private final FeatureApi api;

    Features(FeatureApi api) {
      this.api = api;
    }

    @Override
    protected FeatureApi api() {
      return api;
    }
  }

  @TempDir java.nio.file.Path dir;

  private Dataset data;
  private HttpServer jakarta;
  private FeatureServer standalone;
  private String mounted;
  private final HttpClient client = HttpClient.newHttpClient();

  @BeforeEach
  void start() throws IOException {
    String path = dir.resolve("data.gpkg").toString();
    try (Dataset ds = Jdal.create("GPKG", path, Map.of())) {
      Layer l =
          ds.createLayer(
              FeatureType.of(
                  "my places",
                  GeometryType.POINT,
                  SpatialReference.WGS84,
                  List.of(FieldDefn.of("name", FieldType.STRING))),
              Map.of());
      for (int i = 0; i < 3; i++) {
        l.insert(
            Feature.builder(l.type()).set("name", "ø " + i).geometry(Point.xy(10 + i, 60)).build());
      }
    }
    data = Jdal.open(path);
    ServerOptions options = ServerOptions.defaults().withPort(0);
    standalone = FeatureServer.start(data, options);
    ResourceConfig config = new ResourceConfig();
    config.register(new Features(new FeatureApi(data, options)));
    jakarta = JdkHttpServerFactory.createHttpServer(URI.create("http://127.0.0.1:0/app/"), config);
    mounted = "http://127.0.0.1:" + jakarta.getAddress().getPort() + "/app/features";
  }

  @AfterEach
  void stop() {
    jakarta.stop(0);
    standalone.close();
    data.close();
    client.close();
  }

  private HttpResponse<String> send(String method, String url, String body) throws Exception {
    return client.send(
        HttpRequest.newBuilder(URI.create(url))
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  /** The body with the parts that differ between two answers taken out. */
  private static String normalized(String body, String base) {
    return body.replace(base, "BASE").replaceAll("\"timeStamp\":\"[^\"]*\"", "\"timeStamp\":\"\"");
  }

  @Test
  void answersAsTheStandaloneServer() throws Exception {
    String root = standalone.uri().toString().replaceAll("/$", "");
    for (String path :
        List.of(
            "",
            "/",
            "/conformance",
            "/api",
            "/collections",
            "/collections/my%20places",
            "/collections/my%20places/queryables",
            "/collections/my%20places/schema",
            "/collections/my%20places/items",
            "/collections/my%20places/items?limit=1&offset=1",
            "/collections/my%20places/items?name=%C3%B8%202",
            "/collections/my%20places/items?bbox=10.5,59,11.5,61",
            "/collections/my%20places/items/2",
            "/collections/my%20places/items/99",
            "/collections/nothing",
            "/collections/my%20places/items?wrong=1")) {
      var expected = send("GET", root + path, null);
      var actual = send("GET", mounted + path, null);
      assertEquals(expected.statusCode(), actual.statusCode(), path);
      assertEquals(normalized(expected.body(), root), normalized(actual.body(), mounted), path);
      for (String header : List.of("Content-Type", "Content-Crs")) {
        assertEquals(
            expected.headers().firstValue(header).map(v -> v.replace(";charset=UTF-8", "")),
            actual.headers().firstValue(header).map(v -> v.replace(";charset=UTF-8", "")),
            path + " " + header);
      }
    }
  }

  @Test
  void downloadsAndRemovesTheFile() throws Exception {
    long before = temporaryDownloads();
    var get =
        client.send(
            HttpRequest.newBuilder(URI.create(mounted + "/download?bbox=9,59,10.5,61")).build(),
            HttpResponse.BodyHandlers.ofFile(dir.resolve("get.gpkg")));
    assertEquals(200, get.statusCode());
    assertEquals(
        "application/geopackage+sqlite3", get.headers().firstValue("Content-Type").orElseThrow());
    try (Dataset ds = Jdal.open(get.body().toString())) {
      assertEquals(1, ds.layers().getFirst().count());
    }
    var post =
        send(
            "POST",
            mounted + "/download",
            "{\"area\": {\"type\": \"Polygon\", \"coordinates\":"
                + " [[[9, 59], [13, 59], [13, 61], [9, 59]]]}}");
    assertEquals(200, post.statusCode());
    assertTrue(post.body().startsWith("SQLite format 3"));
    assertEquals(400, send("POST", mounted + "/download", "{").statusCode());
    assertEquals(405, send("HEAD", mounted + "/download", null).statusCode());
    assertEquals(before, temporaryDownloads());
  }

  private static long temporaryDownloads() throws IOException {
    try (var files = Files.list(java.nio.file.Path.of(System.getProperty("java.io.tmpdir")))) {
      return files.filter(f -> f.getFileName().toString().startsWith("jdal-download-")).count();
    }
  }

  @Test
  void otherMethodsAreRefused() throws Exception {
    assertEquals(200, send("HEAD", mounted + "/collections", null).statusCode());
    assertEquals(
        "", new String(send("HEAD", mounted, null).body().getBytes(StandardCharsets.UTF_8)));
    assertEquals(405, send("DELETE", mounted + "/collections", null).statusCode());
  }
}
