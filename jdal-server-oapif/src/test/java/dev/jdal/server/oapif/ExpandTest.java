package dev.jdal.server.oapif;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.*;
import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonValue;
import dev.jdal.srs.SpatialReference;
import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Downloads that follow links: {@code expand}. */
class ExpandTest {

  @TempDir Path dir;

  private static final String CONFIG =
      """
      {"sources": [{"location": "data.gpkg", "mapping": {"layers": {
         "areas": {"id": "code"}, "holes": {"id": "code"}, "surveys": {"id": "code"}}}}],
       "downloadLimit": 5000,
       "collections": {
         "areas": {"links": {
           "holes": {"to": "holes",
                     "through": {"table": "pairs", "from": "area", "to": "hole"}}}},
         "holes": {"links": {
           "areas": {"to": "areas", "through": {"table": "pairs", "from": "hole", "to": "area"}},
           "surveys": {"to": "surveys", "inverseField": "hole"}}},
         "surveys": {"links": {
           "drilled": {"to": "holes", "field": "hole"},
           "readings": {"to": "readings", "inverseField": "survey"}}}}}
      """;

  private int files;

  /**
   * Area a1 has holes h1 and h2, a2 has h2, a3 none. h1 has surveys s1 and s2, s3 has no hole. s1
   * has two readings, which are in a table without an id field. Hole h2 is far from the others.
   */
  @BeforeEach
  void data() {
    try (Dataset ds = Jdal.create("GPKG", dir.resolve("data.gpkg").toString(), Map.of())) {
      write(ds, "areas", new double[] {10, 10, 10}, List.of("code"), row("a1"), row("a2"),
          row("a3"));
      write(ds, "holes", new double[] {10, 20}, List.of("code"), row("h1"), row("h2"));
      write(ds, "pairs", null, List.of("area", "hole"), row("a1", "h1"), row("a1", "h2"),
          row("a2", "h2"), row("a3", "gone"));
      write(ds, "surveys", null, List.of("code", "hole"), row("s1", "h1"), row("s2", "h1"),
          row("s3", null));
      write(ds, "readings", null, List.of("survey", "value"), row("s1", "1"), row("s1", "2"));
    }
  }

  private static List<String> row(String... values) {
    return Arrays.asList(values);
  }

  /** A layer of text fields; with {@code longitudes}, of points at latitude 63. */
  @SafeVarargs
  private static void write(
      Dataset ds, String name, double[] longitudes, List<String> fields, List<String>... rows) {
    Layer layer =
        ds.createLayer(
            FeatureType.of(
                name,
                longitudes != null ? GeometryType.POINT : GeometryType.NONE,
                longitudes != null ? SpatialReference.WGS84 : null,
                fields.stream().map(f -> FieldDefn.of(f, FieldType.STRING)).toList()),
            Map.of());
    for (int r = 0; r < rows.length; r++) {
      var feature = Feature.builder(layer.type());
      for (int i = 0; i < rows[r].size(); i++) feature.set(fields.get(i), rows[r].get(i));
      if (longitudes != null) feature.geometry(Point.xy(longitudes[r], 63));
      layer.insert(feature.build());
    }
  }

  private FeatureApi open(String json) throws IOException {
    Path file = dir.resolve("api.json");
    Files.writeString(file, json);
    return ApiConfig.read(file.toString()).open();
  }

  private record Answer(int status, Map<String, String> headers, byte[] body) {
    String text() {
      return new String(body, StandardCharsets.UTF_8);
    }
  }

  private static Answer send(FeatureApi api, String method, String url, String body)
      throws IOException {
    URI uri = URI.create(url);
    InputStream in =
        body == null ? null : new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
    try (ApiResponse r =
        api.handle(
            new ApiRequest(
                method, uri.getRawPath(), uri.getRawQuery(), "http://localhost", in))) {
      var out = new java.io.ByteArrayOutputStream();
      r.writeTo(out);
      return new Answer(r.status(), r.headers(), out.toByteArray());
    }
  }

  private static JsonObject geojson(FeatureApi api, String url) throws IOException {
    Answer a = send(api, "GET", url, null);
    assertEquals(200, a.status(), a.text());
    assertEquals("application/geo+json", a.headers().get("Content-Type"));
    return (JsonObject) Json.parse(a.text());
  }

  /** The values of some field in each layer of a downloaded GeoPackage. */
  private Map<String, List<String>> tables(Answer a) throws IOException {
    assertEquals(200, a.status(), a.text());
    Path file = Files.write(dir.resolve("got" + files++ + ".gpkg"), a.body());
    var out = new LinkedHashMap<String, List<String>>();
    try (Dataset ds = Jdal.open(file.toString())) {
      for (Layer l : ds.layers()) {
        try (Stream<Feature> s = l.features()) {
          out.put(
              l.name(),
              s.map(
                      f ->
                          f.values().stream()
                              .map(String::valueOf)
                              .reduce((x, y) -> x + "-" + y)
                              .orElse(""))
                  .sorted()
                  .toList());
        }
      }
    }
    return out;
  }

  private static JsonValue at(JsonValue value, Object... path) {
    for (Object step : path) {
      value =
          step instanceof Integer i
              ? ((JsonArray) value).get(i)
              : ((JsonObject) value).get((String) step);
    }
    return value;
  }

  private static String text(JsonValue value, Object... path) {
    return at(value, path).asString(null);
  }

  /** The values of a property in a list of features, sorted. */
  private static List<String> values(JsonValue features, String property) {
    var out = new ArrayList<String>();
    ((JsonArray) features).forEach(f -> out.add(text(f, "properties", property)));
    out.sort(null);
    return out;
  }

  private static JsonValue feature(JsonValue features, String code) {
    for (JsonValue f : (JsonArray) features) {
      if (code.equals(text(f, "properties", "code"))) return f;
    }
    throw new AssertionError("No feature " + code + " in " + features);
  }

  @Test
  void geoJsonNestsWhatIsAskedFor() throws IOException {
    try (FeatureApi api = open(CONFIG)) {
      JsonObject got =
          geojson(api, "/download?f=geojson&collections=areas&expand=holes.surveys.readings");
      assertEquals("3", got.get("numberReturned").toString());
      JsonValue areas = got.get("features");
      JsonValue a1 = feature(areas, "a1");
      assertEquals("areas", text(a1, "collection"));
      JsonValue holes = at(a1, "properties", "holes");
      assertEquals(List.of("h1", "h2"), values(holes, "code"));
      JsonValue h1 = feature(holes, "h1");
      assertEquals("holes", text(h1, "collection"));
      assertEquals("h1", text(h1, "id"));
      assertEquals("[10,63]", at(h1, "geometry", "coordinates").toString().replace(".0", ""));
      assertEquals(List.of("s1", "s2"), values(at(h1, "properties", "surveys"), "code"));
      JsonValue s1 = feature(at(h1, "properties", "surveys"), "s1");
      assertEquals(List.of("1", "2"), values(at(s1, "properties", "readings"), "value"));
      // nothing related is an empty list, whatever kind the link is
      assertEquals("[]", at(feature(areas, "a3"), "properties", "holes").toString());
      assertEquals(
          "[]", at(feature(holes, "h2"), "properties", "surveys").toString());
      // links that are not expanded stay links
      assertEquals(
          "http://localhost/collections/areas/items?holes=h1", text(h1, "properties", "areas", "href"));
      assertEquals(
          "http://localhost/collections/holes/items/h1",
          text(s1, "properties", "drilled", "href"));
    }
  }

  @Test
  void aLinkByAFieldIsOneFeatureOrNull() throws IOException {
    try (FeatureApi api = open(CONFIG)) {
      JsonValue surveys =
          geojson(api, "/download?f=geojson&collections=surveys&expand=drilled").get("features");
      assertEquals("h1", text(feature(surveys, "s1"), "properties", "drilled", "properties", "code"));
      assertEquals("null", at(feature(surveys, "s3"), "properties", "drilled").toString());
    }
  }

  @Test
  void geoPackageHasEachFeatureOnceAndThePairs() throws IOException {
    try (FeatureApi api = open(CONFIG)) {
      var got =
          tables(
              send(
                  api,
                  "GET",
                  "/download?collections=areas&expand=holes.surveys.readings,holes.areas",
                  null));
      assertEquals(List.of("a1", "a2", "a3"), got.get("areas"));
      assertEquals(List.of("h1", "h2"), got.get("holes"));
      assertEquals(List.of("s1-h1", "s2-h1"), got.get("surveys"));
      assertEquals(List.of("s1-1", "s1-2"), got.get("readings"));
      // only the pairs of features that are in the file
      assertEquals(List.of("a1-h1", "a1-h2", "a2-h2"), got.get("pairs"));
    }
  }

  @Test
  void whatIsReachedHasItsTableAlsoWhenEmpty() throws IOException {
    try (FeatureApi api = open(CONFIG)) {
      var got =
          tables(
              send(
                  api,
                  "POST",
                  "/download",
                  "{\"collections\": [\"areas\"], \"expand\": [\"holes.surveys\"],"
                      + " \"bbox\": [99, 62, 100, 64]}"));
      assertEquals(
          Map.of("areas", List.of(), "holes", List.of(), "surveys", List.of(), "pairs", List.of()),
          got);
    }
  }

  @Test
  void theAreaRestrictsWhereThePathsStartOnly() throws IOException {
    try (FeatureApi api = open(CONFIG)) {
      // h2 is at longitude 20, outside the box, and comes along with its area
      var got =
          tables(
              send(
                  api,
                  "GET",
                  "/download?collections=areas&expand=holes&bbox=9,62,11,64",
                  null));
      assertEquals(List.of("h1", "h2"), got.get("holes"));
      // a chosen collection has those in the area and those that are reached
      got =
          tables(
              send(
                  api,
                  "GET",
                  "/download?collections=areas,holes&expand=holes&bbox=9,62,11,64",
                  null));
      assertEquals(List.of("h1", "h2"), got.get("holes"));
    }
  }

  @Test
  void postAndAnotherCrs() throws IOException {
    try (FeatureApi api = open(CONFIG)) {
      Answer a =
          send(
              api,
              "POST",
              "/download",
              "{\"f\": \"geojson\", \"collections\": [\"areas\"], \"expand\": [\"holes\"],"
                  + " \"crs\": \"http://www.opengis.net/def/crs/EPSG/0/4326\"}");
      assertEquals(200, a.status(), a.text());
      assertEquals(
          "<http://www.opengis.net/def/crs/EPSG/0/4326>", a.headers().get("Content-Crs"));
      assertEquals(
          "attachment; filename=\"download.geojson\"", a.headers().get("Content-Disposition"));
      JsonValue a1 = feature(((JsonObject) Json.parse(a.text())).get("features"), "a1");
      // latitude first, also in what is nested
      JsonValue h1 = feature(at(a1, "properties", "holes"), "h1");
      assertEquals("[63,10]", at(h1, "geometry", "coordinates").toString().replace(".0", ""));
    }
  }

  @Test
  void geoJsonWithoutExpansion() throws IOException {
    try (FeatureApi api = open(CONFIG)) {
      JsonObject got = geojson(api, "/download?f=geojson&collections=areas,holes");
      assertEquals("5", got.get("numberReturned").toString());
      assertEquals("areas", text(got, "features", 0, "collection"));
      assertEquals("holes", text(got, "features", 3, "collection"));
    }
  }

  @Test
  void moreParentsThanOneQueryTakes() throws IOException {
    Path file = dir.resolve("many.gpkg");
    try (Dataset ds = Jdal.create("GPKG", file.toString(), Map.of())) {
      var parents = new ArrayList<List<String>>();
      var children = new ArrayList<List<String>>();
      for (int i = 0; i < 1203; i++) {
        parents.add(row("p" + i));
        children.add(row("c" + i, "p" + i));
      }
      @SuppressWarnings("unchecked")
      List<String>[] p = parents.toArray(List[]::new), c = children.toArray(List[]::new);
      write(ds, "parents", null, List.of("code"), p);
      write(ds, "children", null, List.of("code", "parent"), c);
    }
    String config =
        """
        {"sources": [{"location": "many.gpkg", "mapping": {"layers": {
           "parents": {"id": "code"}, "children": {"id": "code"}}}}],
         "collections": {
           "parents": {"links": {"children": {"to": "children", "inverseField": "parent"}}},
           "children": {"links": {"of": {"to": "parents", "field": "parent"}}}}}
        """;
    try (FeatureApi api = open(config)) {
      var got =
          tables(
              send(api, "GET", "/download?collections=parents&expand=children.of", null));
      assertEquals(1203, got.get("parents").size());
      assertEquals(1203, got.get("children").size());
    }
  }

  @Test
  void limits() throws IOException {
    // areas, holes and surveys: 3 + 2 + 2 features, and h2 and its none twice in GeoJSON
    try (FeatureApi api = open(CONFIG.replace("5000", "7"))) {
      String url = "/download?collections=areas&expand=holes.surveys";
      assertEquals(List.of("h1", "h2"), tables(send(api, "GET", url, null)).get("holes"));
      Answer a = send(api, "GET", url + "&f=geojson", null);
      assertEquals(400, a.status(), a.text());
      assertTrue(a.text().contains("More than 7 features"), a.text());
      assertTrue(a.text().contains("or expand less"), a.text());
    }
    try (FeatureApi api = open(CONFIG.replace("5000", "6"))) {
      Answer a = send(api, "GET", "/download?collections=areas&expand=holes.surveys", null);
      assertEquals(400, a.status(), a.text());
      assertTrue(a.text().contains("More than 6 features"), a.text());
    }
  }

  private static void refused(FeatureApi api, String query, String message) throws IOException {
    Answer a = send(api, "GET", "/download?" + query, null);
    assertEquals(400, a.status(), a.text());
    assertTrue(a.text().contains(message), a.text());
  }

  @Test
  void mistakes() throws IOException {
    try (FeatureApi api = open(CONFIG)) {
      refused(api, "expand=nothing", "no chosen collection has the link 'nothing'");
      refused(api, "collections=surveys&expand=holes", "no chosen collection has the link 'holes'");
      refused(api, "collections=areas&expand=holes.readings", "holes has no link 'readings'");
      refused(api, "collections=areas&expand=holes.", "holes has no link ''");
      refused(
          api,
          "collections=areas&expand=" + "holes.areas.".repeat(5) + "holes",
          "more than 8 links");
      refused(api, "f=csv", "Unsupported format: csv");
      Answer a = send(api, "POST", "/download", "{\"expand\": \"holes\"}");
      assertEquals(400, a.status(), a.text());
      assertTrue(a.text().contains("expand must be a list"), a.text());
    }
  }

  /**
   * Boreholes with methods of two kinds, which have data under names of their own and one name that
   * they share. Cores lead on, through parts, to data of the parts.
   */
  private static final String METHODS =
      """
      {"sources": [{"location": "methods.gpkg", "mapping": {"layers": {
         "boreholes": {"id": "code"}, "soundings": {"id": "code"}, "cores": {"id": "code"},
         "parts": {"id": "code"}}}}],
       "collections": {
         "boreholes": {"links": {
           "methods": {"to": ["soundings", "cores"], "inverseField": "owner", "child": true}}},
         "soundings": {"links": {
           "of": {"to": "boreholes", "field": "owner"},
           "readings": {"to": "readings", "inverseField": "owner", "child": true},
           "data": {"to": "readings", "inverseField": "owner", "child": true}}},
         "cores": {"links": {
           "of": {"to": "boreholes", "field": "owner"},
           "parts": {"to": "parts", "inverseField": "owner", "child": true},
           "data": {"to": "logs", "inverseField": "owner", "child": true}}},
         "parts": {"links": {"data": {"to": "logs", "inverseField": "owner", "child": true}}}}}
      """;

  private FeatureApi methods(String config) throws IOException {
    Path file = dir.resolve("methods.gpkg");
    try (Dataset ds = Jdal.create("GPKG", file.toString(), Map.of())) {
      List<String> fields = List.of("code", "owner");
      write(ds, "boreholes", null, List.of("code"), row("b1"), row("b2"));
      write(ds, "soundings", null, fields, row("s1", "b1"));
      write(ds, "cores", null, fields, row("c1", "b1"), row("c2", "b2"));
      write(ds, "parts", null, fields, row("p1", "c1"));
      write(ds, "readings", null, fields, row("r1", "s1"));
      write(ds, "logs", null, fields, row("l1", "c1"), row("l2", "p1"));
    }
    return open(config);
  }

  private static String download(String expand) {
    return "/download?f=geojson&collections=boreholes&expand=" + expand;
  }

  @Test
  void aLinkToSeveralCollectionsGivesTheFeaturesOfAll() throws IOException {
    try (FeatureApi api = methods(METHODS)) {
      JsonValue boreholes = geojson(api, download("methods")).get("features");
      JsonValue b1 = at(feature(boreholes, "b1"), "properties", "methods");
      assertEquals(List.of("c1", "s1"), values(b1, "code"));
      assertEquals("soundings", text(feature(b1, "s1"), "collection"));
      assertEquals("cores", text(feature(b1, "c1"), "collection"));
      assertEquals(
          List.of("c2"),
          values(at(feature(boreholes, "b2"), "properties", "methods"), "code"));
      // items cannot give it
      String item = send(api, "GET", "/collections/boreholes/items/b1", null).text();
      assertFalse(item.contains("methods"), item);
      String schema = send(api, "GET", "/collections/boreholes/schema", null).text();
      assertFalse(schema.contains("methods"), schema);
    }
  }

  @Test
  void aNameIsFollowedWhereThereIsSuchALink() throws IOException {
    try (FeatureApi api = methods(METHODS)) {
      // only the soundings have readings
      JsonValue b1 =
          at(geojson(api, download("methods.readings")), "features", 0, "properties", "methods");
      assertEquals(
          List.of("r1"), values(at(feature(b1, "s1"), "properties", "readings"), "code"));
      assertFalse(((JsonObject) at(feature(b1, "c1"), "properties")).has("readings"));
      // both have data, each of its own kind
      b1 = at(geojson(api, download("methods.data")), "features", 0, "properties", "methods");
      assertEquals(List.of("r1"), values(at(feature(b1, "s1"), "properties", "data"), "code"));
      assertEquals(List.of("l1"), values(at(feature(b1, "c1"), "properties", "data"), "code"));
      refused(
          api,
          "expand=methods.nothing",
          "none of the 2 collections reached has the link 'nothing'");
    }
  }

  @Test
  void wildcardsFollowChildLinks() throws IOException {
    try (FeatureApi api = methods(METHODS)) {
      var one = tables(send(api, "GET", "/download?collections=boreholes&expand=methods.*", null));
      assertEquals(List.of("r1-s1"), one.get("readings"));
      assertEquals(List.of("p1-c1"), one.get("parts"));
      assertEquals(List.of("l1-c1"), one.get("logs")); // not yet those of the parts
      var all = tables(send(api, "GET", "/download?collections=boreholes&expand=**", null));
      assertEquals(List.of("l1-c1", "l2-p1"), all.get("logs"));
      assertEquals(List.of("c1-b1", "c2-b2"), all.get("cores"));
      // and the same, said in other ways
      assertEquals(all, tables(send(api, "GET", "/download?collections=boreholes&expand=*.**", null)));
      JsonValue b1 = at(geojson(api, download("**,methods.readings")), "features", 0, "properties");
      JsonValue methods = at(b1, "methods");
      assertEquals(
          List.of("l2"),
          values(
              at(at(feature(methods, "c1"), "properties", "parts"), 0, "properties", "data"),
              "code"));
      // the link back is not a child link
      assertTrue(
          text(feature(methods, "s1"), "properties", "of", "href").endsWith("/boreholes/items/b1"));
      // nothing to follow
      assertEquals(
          List.of("readings"),
          List.copyOf(
              tables(send(api, "GET", "/download?collections=readings&expand=*", null)).keySet()));
      refused(api, "expand=**.methods", "** must end its path");
    }
  }

  @Test
  void allTheWayDownMustHaveAnEnd() throws IOException {
    String round =
        METHODS.replace(
            "\"of\": {\"to\": \"boreholes\", \"field\": \"owner\"},",
            "\"of\": {\"to\": \"boreholes\", \"field\": \"owner\", \"child\": true},");
    try (FeatureApi api = methods(round)) {
      refused(api, "collections=boreholes&expand=**", "** goes round, from soundings back to boreholes");
    }
  }

  /**
   * Many areas that share three holes, so that what they lead to comes again in later batches, by a
   * table of pairs, by a field and as a chosen collection.
   */
  @Test
  void whatManyBatchesLeadToIsWrittenOnce() throws IOException {
    Path file = dir.resolve("shared.gpkg");
    try (Dataset ds = Jdal.create("GPKG", file.toString(), Map.of())) {
      var areas = new ArrayList<List<String>>();
      var pairs = new ArrayList<List<String>>();
      var visits = new ArrayList<List<String>>();
      for (int i = 0; i < 130; i++) {
        areas.add(row("a" + i));
        for (int h = 0; h < 3; h++) pairs.add(row("a" + i, "h" + h));
        visits.add(row("v" + i, "h" + i % 3));
      }
      List<List<String>> surveys = new ArrayList<>();
      for (int h = 0; h < 3; h++) surveys.add(row("s" + h, "h" + h));
      write(ds, "areas", null, List.of("code"), all(areas));
      write(ds, "holes", null, List.of("code"), row("h0"), row("h1"), row("h2"));
      write(ds, "pairs", null, List.of("area", "hole"), all(pairs));
      write(ds, "surveys", null, List.of("code", "hole"), all(surveys));
      write(ds, "visits", null, List.of("code", "hole"), all(visits));
    }
    String config =
        """
        {"sources": [{"location": "shared.gpkg", "mapping": {"layers": {
           "areas": {"id": "code"}, "holes": {"id": "code"}, "surveys": {"id": "code"},
           "visits": {"id": "code"}}}}],
         "collections": {
           "areas": {"links": {"holes": {"to": "holes",
               "through": {"table": "pairs", "from": "area", "to": "hole"}}}},
           "holes": {"links": {
               "areas": {"to": "areas",
                         "through": {"table": "pairs", "from": "hole", "to": "area"}},
               "surveys": {"to": "surveys", "inverseField": "hole"}}},
           "visits": {"links": {"at": {"to": "holes", "field": "hole"}}}}}
        """;
    try (FeatureApi api = open(config)) {
      // by pairs, with the holes in one place only
      var got =
          tables(send(api, "GET", "/download?collections=areas&expand=holes.surveys", null));
      assertEquals(130, got.get("areas").size());
      assertEquals(List.of("h0", "h1", "h2"), got.get("holes"));
      assertEquals(3, got.get("surveys").size());
      assertEquals(390, got.get("pairs").size());
      // by a field
      got = tables(send(api, "GET", "/download?collections=visits&expand=at.surveys", null));
      assertEquals(130, got.get("visits").size());
      assertEquals(List.of("h0", "h1", "h2"), got.get("holes"));
      assertEquals(3, got.get("surveys").size());
      // chosen too, reached before and after, and the pairs gone through from both ends
      got =
          tables(
              send(
                  api,
                  "GET",
                  "/download?collections=visits,holes,areas&expand=at.surveys,surveys,holes.areas",
                  null));
      assertEquals(130, got.get("areas").size());
      assertEquals(List.of("h0", "h1", "h2"), got.get("holes"));
      assertEquals(3, got.get("surveys").size());
      assertEquals(390, got.get("pairs").size());
      // in GeoJSON each structure is whole, whatever batch it is in
      JsonValue visits =
          geojson(api, "/download?f=geojson&collections=visits&expand=at.surveys").get("features");
      assertEquals(130, ((JsonArray) visits).size());
      for (JsonValue visit : (JsonArray) visits) {
        assertEquals(1, ((JsonArray) at(visit, "properties", "at", "properties", "surveys")).size());
      }
    }
  }

  @SuppressWarnings("unchecked")
  private static List<String>[] all(List<List<String>> rows) {
    return rows.toArray(List[]::new);
  }

  @Test
  void aDownloadNeedNotHaveALimit() throws IOException {
    String url = "/download?collections=areas&expand=holes.surveys";
    for (String config :
        List.of(CONFIG.replace("5000", "-1"), CONFIG.replace("\"downloadLimit\": 5000,", ""))) {
      try (FeatureApi api = open(config)) {
        assertEquals(List.of("h1", "h2"), tables(send(api, "GET", url, null)).get("holes"));
        geojson(api, url + "&f=geojson");
        assertEquals(200, send(api, "GET", "/download?collections=areas", null).status());
        String openapi = send(api, "GET", "/api", null).text();
        assertFalse(openapi.contains("at most"), openapi);
      }
    }
  }
}
