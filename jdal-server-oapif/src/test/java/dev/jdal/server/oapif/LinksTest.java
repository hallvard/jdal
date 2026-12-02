package dev.jdal.server.oapif;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.*;
import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import dev.jdal.json.JsonValue;
import dev.jdal.srs.SpatialReference;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Links between collections: by a field here, a field there, and a table of pairs. */
class LinksTest {

  @TempDir Path dir;

  private static final String CONFIG =
      """
      {"sources": [{"location": "data.gpkg", "mapping": {"layers": {
         "areas": {"id": "code"}, "holes": {"id": "code"}, "surveys": {"id": "code"}}}}],
       "collections": {
         "areas": {"links": {
           "holes": {"to": "holes", "title": "Hole",
                     "through": {"table": "pairs", "from": "area", "to": "hole"}},
           "documents": {"to": "documents", "inverseField": "area",
                         "description": "What is written about the area"}}},
         "holes": {"links": {
           "areas": {"to": "areas", "through": {"table": "pairs", "from": "hole", "to": "area"}},
           "surveys": {"to": "surveys", "inverseField": "hole"}}},
         "surveys": {"links": {"drilled": {"to": "holes", "field": "hole"}}},
         "documents": {"links": {"about": {"to": "areas", "field": "area"}}}}}
      """;

  @BeforeEach
  void data() {
    try (Dataset ds = Jdal.create("GPKG", dir.resolve("data.gpkg").toString(), Map.of())) {
      write(ds, "areas", true, List.of("code"), List.of("a 1"), List.of("a2"), List.of("a3"));
      write(ds, "holes", true, List.of("code", "kind"), List.of("h1", "x"), List.of("h2", "y"),
          List.of("h3", "x"));
      write(ds, "pairs", false, List.of("area", "hole"), List.of("a 1", "h1"),
          List.of("a 1", "h2"), List.of("a2", "h2"));
      write(ds, "surveys", true, List.of("code", "hole"), List.of("s1", "h1"),
          java.util.Arrays.asList("s2", null));
      write(ds, "documents", false, List.of("area"), List.of("a 1"), List.of("a2"));
    }
  }

  @SafeVarargs
  private static void write(
      Dataset ds, String name, boolean points, List<String> fields, List<String>... rows) {
    Layer layer =
        ds.createLayer(
            FeatureType.of(
                name,
                points ? GeometryType.POINT : GeometryType.NONE,
                points ? SpatialReference.WGS84 : null,
                fields.stream().map(f -> FieldDefn.of(f, FieldType.STRING)).toList()),
            Map.of());
    for (List<String> row : rows) {
      var feature = Feature.builder(layer.type());
      for (int i = 0; i < row.size(); i++) feature.set(fields.get(i), row.get(i));
      if (points) feature.geometry(Point.xy(10, 63));
      layer.insert(feature.build());
    }
  }

  private FeatureApi open(String json) throws IOException {
    Path file = dir.resolve("api.json");
    Files.writeString(file, json);
    return ApiConfig.read(file.toString()).open();
  }

  private static String text(FeatureApi api, String url, int status) throws IOException {
    URI uri = URI.create(url);
    try (ApiResponse r =
        api.handle(
            new ApiRequest("GET", uri.getRawPath(), uri.getRawQuery(), "http://localhost", null))) {
      var out = new java.io.ByteArrayOutputStream();
      r.writeTo(out);
      assertEquals(status, r.status(), url + ": " + out);
      return out.toString(StandardCharsets.UTF_8);
    }
  }

  private static JsonObject get(FeatureApi api, String url) throws IOException {
    return (JsonObject) Json.parse(text(api, url, 200));
  }

  private static JsonObject properties(JsonObject feature) {
    return (JsonObject) feature.get("properties");
  }

  private static String member(JsonValue object, String... path) {
    for (String name : path) object = ((JsonObject) object).get(name);
    return ((JsonString) object).value();
  }

  /** The values of a property in the features at a link's URL. */
  private static List<String> follow(FeatureApi api, String href, String property)
      throws IOException {
    var out = new ArrayList<String>();
    ((JsonArray) get(api, href).get("features"))
        .forEach(f -> out.add(member(f, "properties", property)));
    return out;
  }

  @Test
  void describesLinkProperties() throws IOException {
    try (FeatureApi api = open(CONFIG)) {
      String schema = get(api, "/collections/areas/schema").toString();
      assertTrue(schema.contains("\"description\":\"What is written about the area\""), schema);
    }
  }

  @Test
  void followsLinksThroughATable() throws IOException {
    try (FeatureApi api = open(CONFIG)) {
      JsonObject area = properties(get(api, "/collections/areas/items/a%201"));
      assertEquals("Hole", member(area, "holes", "title"));
      String href = member(area, "holes", "href");
      assertEquals("http://localhost/collections/holes/items?areas=a%201", href);
      assertEquals(List.of("h1", "h2"), follow(api, href, "code"));
      // and back
      JsonObject hole = properties(get(api, "/collections/holes/items/h2"));
      assertEquals("areas", member(hole, "areas", "title"));
      assertEquals(
          List.of("a 1", "a2"), follow(api, member(hole, "areas", "href"), "code"));
      // nothing paired, no features
      assertEquals(List.of(), follow(api, "/collections/holes/items?areas=a3", "code"));
      assertEquals(List.of(), follow(api, "/collections/holes/items?areas=A%201", "code"));
      // with other restrictions, and paged
      assertEquals(List.of("h1"), follow(api, "/collections/holes/items?areas=a%201&kind=x", "code"));
      JsonObject page = get(api, "/collections/holes/items?areas=a%201&limit=1&offset=1");
      assertEquals("2", page.get("numberMatched").toString());
      assertEquals(
          List.of("h2"),
          follow(api, "/collections/holes/items?areas=a%201&bbox=9,62,11,64&offset=1", "code"));
      // the table of pairs is no collection
      assertFalse(api.collections().contains("pairs"));
      text(api, "/collections/pairs", 404);
    }
  }

  @Test
  void followsLinksByAField() throws IOException {
    try (FeatureApi api = open(CONFIG)) {
      JsonObject hole = properties(get(api, "/collections/holes/items/h1"));
      assertEquals(List.of("s1"), follow(api, member(hole, "surveys", "href"), "code"));

      JsonObject survey = properties(get(api, "/collections/surveys/items/s1"));
      assertEquals("h1", member(survey, "drilled", "title"));
      assertEquals("http://localhost/collections/holes/items/h1", member(survey, "drilled", "href"));
      // an empty field has no link
      assertFalse(properties(get(api, "/collections/surveys/items/s2")).has("drilled"));

      // a collection without an id field is linked to and from by feature ids
      JsonObject area = properties(get(api, "/collections/areas/items/a%201"));
      String documents = member(area, "documents", "href");
      assertEquals(List.of("a 1"), follow(api, documents, "area"));
      JsonObject document = (JsonObject) ((JsonArray) get(api, documents).get("features")).get(0);
      assertEquals("a 1", member(document, "properties", "about", "title"));
    }
  }

  @Test
  void describesLinks() throws IOException {
    try (FeatureApi api = open(CONFIG)) {
      assertTrue(text(api, "/collections/holes/queryables", 200).contains("\"areas\""));
      assertTrue(text(api, "/api", 200).contains("\"areas\""));
      JsonObject schema = get(api, "/collections/surveys/schema");
      assertEquals("object", member(schema, "properties", "drilled", "type"));
      text(api, "/collections/holes/items?surveys=s1", 400); // not a link through a table
    }
  }

  /** {@code links} is {@code {collection: {name: link}}}; the configuration has them per collection. */
  private void fails(String links, String message) {
    String collections = links;
    if (Json.parse(links) instanceof JsonObject o) {
      var out = JsonObject.builder();
      o.members().forEach((id, all) -> out.put(id, JsonObject.builder().put("links", all).build()));
      collections = out.build().toString();
    }
    String json =
        "{\"sources\": [{\"location\": \"data.gpkg\"}], \"collections\": " + collections + "}";
    var e = assertThrows(JdalException.class, () -> open(json).close(), links);
    assertTrue(e.getMessage().contains(message), e.getMessage());
  }

  @Test
  void refusesLinksThatDoNotFit() throws IOException {
    fails("[]", "collections must be an object");
    fails("{\"holes\": {\"x\": {\"to\": \"areas\"}}}", "needs one of field, inverseField");
    fails("{\"holes\": {\"x\": {\"to\": \"areas\", \"feild\": \"a\"}}}", "unknown member 'feild'");
    fails("{\"holes\": {\"x\": {\"to\": \"areas\", \"field\": \"nope\"}}}", "no field 'nope'");
    fails(
        "{\"holes\": {\"x\": {\"to\": \"areas\", \"inverseField\": \"nope\"}}}",
        "areas has no field 'nope'");
    fails(
        "{\"holes\": {\"kind\": {\"to\": \"areas\", \"field\": \"code\"}}}",
        "a property has that name");
    String through =
        "{\"areas\": {\"holes\": {\"to\": \"holes\", \"through\":"
            + " {\"table\": \"pairs\", \"from\": \"area\", \"to\": \"hole\"}}}}";
    fails(through, "areas needs an id field");
    var e =
        assertThrows(
            JdalException.class,
            () ->
                open(CONFIG.replace("\"areas\": {\"to\": \"areas\", \"through\"", "\"x\": {\"to\":"
                        + " \"areas\", \"field\": \"code\"}, \"y\": {\"to\": \"holes\", \"through\""))
                    .close());
    assertTrue(e.getMessage().contains("needs the link back"), e.getMessage());
  }

  @Test
  void leavesOutLinksToWhatIsNotThere() throws IOException {
    String json =
        "{\"sources\": [{\"location\": \"data.gpkg\", \"layers\": [\"surveys\"]}], \"collections\":"
            + " {\"surveys\": {\"links\": {\"drilled\": {\"to\": \"holes\","
            + " \"field\": \"hole\"}}}}}";
    var warnings =
        Diagnostics.capture(
            () -> {
              try (FeatureApi api = open(json)) {
                assertFalse(text(api, "/collections/surveys/items", 200).contains("drilled"));
              } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
              }
            });
    assertTrue(
        warnings.stream().anyMatch(w -> w.contains("no collection holes")), warnings.toString());
  }
}
