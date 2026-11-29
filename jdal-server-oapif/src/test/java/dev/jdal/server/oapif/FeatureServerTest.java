package dev.jdal.server.oapif;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.Dataset;
import dev.jdal.core.Diagnostics;
import dev.jdal.core.Jdal;
import dev.jdal.core.JdalException;
import dev.jdal.core.Layer;
import dev.jdal.core.Query;
import dev.jdal.core.memory.MemoryDataset;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldSubType;
import dev.jdal.feature.FieldType;
import dev.jdal.geom.Envelope;
import dev.jdal.geom.GeometryType;
import dev.jdal.geom.Point;
import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonNumber;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import dev.jdal.json.JsonValue;
import dev.jdal.srs.CoordinateTransformation;
import dev.jdal.srs.SpatialReference;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FeatureServerTest {

  private static final List<String> NAMES = List.of("Oslo", "Bergen", "Alta");
  private static final double[][] PLACES = {{10.75, 59.91}, {5.32, 60.39}, {23.27, 69.97}};

  @TempDir Path dir;

  private final HttpClient client = HttpClient.newHttpClient();
  private Dataset dataset;
  private FeatureServer server;

  @AfterEach
  void stop() {
    if (server != null) server.close();
    if (dataset != null) dataset.close();
  }

  private static void fill(Dataset ds, int epsg) {
    SpatialReference srs = epsg == 0 ? null : SpatialReference.fromEpsg(epsg);
    Layer layer =
        ds.createLayer(
            FeatureType.of(
                "cities",
                GeometryType.POINT,
                srs,
                List.of(
                    FieldDefn.of("name", FieldType.STRING),
                    FieldDefn.of("founded", FieldType.DATE))),
            Map.of());
    CoordinateTransformation t =
        epsg == 0 ? null : CoordinateTransformation.between(SpatialReference.WGS84, srs);
    for (int i = 0; i < NAMES.size(); i++) {
      Point p = Point.xy(PLACES[i][0], PLACES[i][1]);
      layer.insert(
          Feature.builder(layer.type())
              .set("name", NAMES.get(i))
              .set("founded", LocalDate.of(1000 + 100 * i, 1, 1))
              .geometry(t == null ? p : t.transform(p))
              .build());
    }
  }

  private void serve(int epsg) throws Exception {
    String path = dir.resolve("cities.gpkg").toString();
    try (Dataset ds = Jdal.create("GPKG", path, Map.of())) {
      fill(ds, epsg);
    }
    dataset = Jdal.open(path);
    server = FeatureServer.start(dataset, ServerOptions.defaults().withPort(0));
  }

  private HttpResponse<String> send(String method, String path) throws Exception {
    return client.send(
        HttpRequest.newBuilder(server.uri().resolve(path))
            .method(method, HttpRequest.BodyPublishers.noBody())
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private JsonObject get(String path) throws Exception {
    HttpResponse<String> r = send("GET", path);
    assertEquals(200, r.statusCode(), r.body());
    return (JsonObject) Json.parse(r.body());
  }

  private static List<String> names(JsonObject collection) {
    List<String> out = new ArrayList<>();
    for (JsonValue f : (JsonArray) collection.path("features")) {
      out.add(((JsonString) f.path("properties").path("name")).value());
    }
    return out;
  }

  private static String link(JsonObject o, String rel) {
    for (JsonValue l : (JsonArray) o.path("links")) {
      if (l.path("rel").asString("").equals(rel)) return l.path("href").asString("");
    }
    return null;
  }

  private static long number(JsonValue v) {
    return ((JsonNumber) v).longValue();
  }

  @Test
  void metadata() throws Exception {
    serve(4326);
    assertTrue(link(get("/"), "data").endsWith("/collections"));
    assertTrue(Json.write(get("/conformance")).contains("conf/core"));
    assertTrue(get("/api").path("paths") instanceof JsonObject);
    JsonObject c = get("/collections/cities");
    assertEquals("cities", c.path("id").asString(""));
    JsonArray box = (JsonArray) ((JsonArray) c.path("extent").path("spatial").path("bbox")).get(0);
    assertEquals(5.32, ((JsonNumber) box.get(0)).doubleValue(), 1e-9);
  }

  @Test
  void pagesWithNextAndPrevious() throws Exception {
    serve(4326);
    JsonObject first = get("/collections/cities/items?limit=2");
    assertEquals(List.of("Oslo", "Bergen"), names(first));
    assertEquals(3, number(first.path("numberMatched")));
    assertEquals(2, number(first.path("numberReturned")));
    assertNull(link(first, "prev"));

    JsonObject second = get(link(first, "next"));
    assertEquals(List.of("Alta"), names(second));
    assertNull(link(second, "next"));
    assertNotNull(link(second, "prev"));
  }

  @Test
  void bboxAndDatetime() throws Exception {
    serve(4326);
    assertEquals(List.of("Oslo"), names(get("/collections/cities/items?bbox=10,59,11,60")));
    assertEquals(
        List.of("Bergen", "Alta"),
        names(get("/collections/cities/items?datetime=1100-01-01T00:00:00Z/..")));
    assertEquals(
        List.of("Bergen"), names(get("/collections/cities/items?datetime=1100-01-01&limit=5")));
  }

  @Test
  void reprojectsToCrs84() throws Exception {
    serve(25833);
    JsonObject oslo = get("/collections/cities/items?bbox=10,59,11,60");
    assertEquals(List.of("Oslo"), names(oslo));
    JsonArray c =
        (JsonArray) ((JsonArray) oslo.path("features")).get(0).path("geometry").path("coordinates");
    assertEquals(10.75, ((JsonNumber) c.get(0)).doubleValue(), 1e-6);
    assertEquals(59.91, ((JsonNumber) c.get(1)).doubleValue(), 1e-6);
    // boxes that are too large to project still select correctly
    assertEquals(NAMES, names(get("/collections/cities/items?bbox=-180,-90,180,90")));
    // across the antimeridian, from 170 east to 6 east
    assertEquals(List.of("Bergen"), names(get("/collections/cities/items?bbox=170,50,6,65")));
  }

  @Test
  void singleFeature() throws Exception {
    serve(4326);
    JsonObject f = (JsonObject) ((JsonArray) get("/collections/cities/items").path("features")).get(1);
    JsonObject one = get("/collections/cities/items/" + number(f.path("id")));
    assertEquals("Bergen", one.path("properties").path("name").asString(""));
    assertNotNull(link(one, "collection"));
  }

  @Test
  void errors() throws Exception {
    serve(4326);
    for (String bad :
        List.of("limit=0", "limit=x", "offset=-1", "bbox=1,2,3", "datetime=soon", "colour=red")) {
      assertEquals(400, send("GET", "/collections/cities/items?" + bad).statusCode(), bad);
    }
    assertEquals(404, send("GET", "/collections/rivers").statusCode());
    assertEquals(404, send("GET", "/collections/cities/items/999").statusCode());
    assertEquals(405, send("POST", "/collections/cities/items").statusCode());
    assertEquals(200, send("HEAD", "/collections").statusCode());
  }

  private static final String EPSG = "http://www.opengis.net/def/crs/EPSG/0/";

  private static double[] firstPosition(JsonObject collection) {
    JsonValue c =
        ((JsonArray) collection.path("features")).get(0).path("geometry").path("coordinates");
    JsonArray a = (JsonArray) c;
    return new double[] {
      ((JsonNumber) a.get(0)).doubleValue(), ((JsonNumber) a.get(1)).doubleValue()
    };
  }

  @Test
  void propertyParameters() throws Exception {
    serve(4326);
    String items = "/collections/cities/items";
    // texts match exactly, unlike in OGR SQL; several parameters must all hold
    assertEquals(List.of("Oslo"), names(get(items + "?name=Oslo")));
    assertEquals(List.of(), names(get(items + "?name=oslo")));
    assertEquals(List.of("Bergen"), names(get(items + "?founded=1100-01-01")));
    assertEquals(List.of(), names(get(items + "?name=Oslo&founded=1100-01-01")));
    assertEquals(List.of(), names(get(items + "?name=%27%20OR%20%271%27%3D%271")));
    assertEquals(1, number(get(items + "?name=Alta&limit=1").path("numberMatched")));
    assertEquals(400, send("GET", items + "?founded=yesterday").statusCode());
    assertEquals(400, send("GET", items + "?name=a&name=b").statusCode());
    assertTrue(Json.write(get("/api")).contains("\"name\":\"founded\""));
  }

  @Test
  void queryables() throws Exception {
    serve(4326);
    JsonObject c = get("/collections/cities");
    String url = link(c, "http://www.opengis.net/def/rel/ogc/1.0/queryables");
    HttpResponse<String> r = send("GET", url);
    assertEquals("application/schema+json", r.headers().firstValue("Content-Type").orElseThrow());
    JsonObject q = (JsonObject) Json.parse(r.body());
    assertEquals(url, q.path("$id").asString(""));
    assertEquals("string", q.path("properties").path("name").path("type").asString(""));
    assertEquals("date", q.path("properties").path("founded").path("format").asString(""));
    JsonObject properties = (JsonObject) q.path("properties");
    assertEquals(3, properties.members().size(), r.body());
    assertTrue(r.body().contains("\"format\":\"geometry-point\""), r.body());
    assertTrue(r.body().contains("\"additionalProperties\":false"), r.body());
    assertTrue(Json.write(get("/conformance")).contains("conf/queryables-query-parameters"));
  }

  /** Every simple queryable works as a parameter, whatever its type. */
  @Test
  void parametersOfAllTypes() throws Exception {
    MemoryDataset ds = new MemoryDataset("m");
    dataset = ds;
    Layer layer =
        ds.createLayer(
            FeatureType.of(
                "t",
                GeometryType.NONE,
                null,
                List.of(
                    FieldDefn.of("i", FieldType.INTEGER64),
                    FieldDefn.of("r", FieldType.REAL),
                    FieldDefn.of("b", FieldType.INTEGER, FieldSubType.BOOLEAN),
                    FieldDefn.of("d", FieldType.DATE),
                    FieldDefn.of("t", FieldType.TIME),
                    FieldDefn.of("dt", FieldType.DATETIME),
                    FieldDefn.of("odd \"name", FieldType.STRING),
                    FieldDefn.of("list", FieldType.STRING_LIST),
                    FieldDefn.of("limit", FieldType.INTEGER))),
            Map.of());
    layer.insert(
        Feature.builder(layer.type())
            .set("i", 5_000_000_000L)
            .set("r", 2.5)
            .set("b", 1)
            .set("d", LocalDate.of(2020, 3, 4))
            .set("t", LocalTime.of(10, 30))
            .set("dt", OffsetDateTime.parse("2020-03-04T10:30:00Z"))
            .set("odd \"name", "x")
            .build());
    server = FeatureServer.start(ds, ServerOptions.defaults().withPort(0));
    for (String ok :
        List.of(
            "i=5000000000",
            "r=2.5",
            "b=true",
            "d=2020-03-04",
            "t=10:30:00",
            "dt=2020-03-04T10:30:00Z",
            "odd%20%22name=x")) {
      assertEquals(1, number(get("/collections/t/items?" + ok).path("numberMatched")), ok);
    }
    for (String bad : List.of("i=x", "r=NaN", "b=maybe", "d=x", "t=x", "dt=x", "list=a")) {
      assertEquals(400, send("GET", "/collections/t/items?" + bad).statusCode(), bad);
    }
    // lists, and fields named like a parameter of the API, are not queryables
    JsonObject properties = (JsonObject) get("/collections/t/queryables").path("properties");
    assertFalse(properties.members().containsKey("list"));
    assertFalse(properties.members().containsKey("limit"));
  }

  @Test
  void collectionsListTheirCrs() throws Exception {
    serve(25833);
    JsonObject c = get("/collections/cities");
    assertEquals(EPSG + "25833", c.path("storageCrs").asString(""));
    String all = Json.write(c.path("crs"));
    for (String uri : List.of("OGC/1.3/CRS84", "EPSG/0/4326", "EPSG/0/3857", "EPSG/0/25833")) {
      assertTrue(all.contains(uri), all);
    }
  }

  @Test
  void outputCrs() throws Exception {
    serve(25833);
    String oslo = "/collections/cities/items?name=Oslo";
    HttpResponse<String> r = send("GET", oslo + "&crs=" + EPSG + "25833");
    assertEquals("<" + EPSG + "25833>", r.headers().firstValue("Content-Crs").orElseThrow());
    double[] stored = firstPosition((JsonObject) Json.parse(r.body()));
    try (Stream<Feature> s = dataset.requireLayer("cities").features()) {
      assertEquals(s.findFirst().orElseThrow().geometry(), Point.xy(stored[0], stored[1]));
    }
    // EPSG:4326 is latitude first, CRS84 longitude first
    assertArrayEquals(
        new double[] {59.91, 10.75}, firstPosition(get(oslo + "&crs=" + EPSG + "4326")), 1e-6);
    assertArrayEquals(new double[] {10.75, 59.91}, firstPosition(get(oslo)), 1e-6);
    assertEquals(400, send("GET", oslo + "&crs=" + EPSG + "27700").statusCode());
  }

  @Test
  void bboxCrs() throws Exception {
    serve(25833);
    String items = "/collections/cities/items?bbox=";
    assertEquals(List.of("Oslo"), names(get(items + "59,10,60,11&bbox-crs=" + EPSG + "4326")));
    // in the storage CRS: around Oslo in UTM 33
    assertEquals(
        List.of("Oslo"),
        names(get(items + "200000,6600000,300000,6700000&bbox-crs=" + EPSG + "25833")));
    assertEquals(
        List.of("Oslo"),
        names(get(items + "1100000,8300000,1300000,8500000&bbox-crs=" + EPSG + "3857")));
    assertEquals(400, send("GET", items + "2,1,1,2&bbox-crs=" + EPSG + "3857").statusCode());
  }

  /** What jdal's client reads from the service is what is in the source. */
  @Test
  void roundTripThroughTheClient() throws Exception {
    serve(4326);
    String url = "OAPIF:" + server.uri();
    try (Dataset remote = Jdal.open(url, false, Map.of("PAGE_SIZE", "2"))) {
      Layer layer = remote.requireLayer("cities");
      Layer source = dataset.requireLayer("cities");
      assertEquals(3, layer.count());
      try (Stream<Feature> a = layer.features();
          Stream<Feature> b = source.features()) {
        assertEquals(
            b.map(f -> f.fid() + " " + f.get("name") + " " + f.geometry().toWkt()).toList(),
            a.map(f -> f.fid() + " " + f.get("name") + " " + f.geometry().toWkt()).toList());
      }
      assertEquals(1, layer.count(Query.bbox(new Envelope(10, 59, 11, 60))));
    }
  }

  @Test
  void dataWithoutCrsMustLookGeographic() throws Exception {
    MemoryDataset ds = new MemoryDataset("m");
    dataset = ds;
    Layer layer =
        ds.createLayer(FeatureType.of("p", GeometryType.POINT, null, List.of()), Map.of());
    layer.insert(Feature.builder(layer.type()).geometry(Point.xy(500000, 6600000)).build());
    List<String> warnings =
        Diagnostics.capture(
            () ->
                assertThrows(
                    JdalException.class,
                    () -> FeatureServer.start(ds, ServerOptions.defaults().withPort(0))));
    assertTrue(warnings.getFirst().contains("has no CRS"), warnings.toString());
    server =
        FeatureServer.start(
            ds,
            ServerOptions.defaults().withPort(0).withSourceSrs(SpatialReference.fromEpsg(25833)));
    assertEquals(List.of("p"), server.collections());
  }
}
