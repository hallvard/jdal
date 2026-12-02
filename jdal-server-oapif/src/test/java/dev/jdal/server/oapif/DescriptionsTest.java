package dev.jdal.server.oapif;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.*;
import dev.jdal.json.Json;
import dev.jdal.json.JsonObject;
import dev.jdal.srs.SpatialReference;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Titles and descriptions of collections and properties, configured in JSON. */
class DescriptionsTest {

  @TempDir Path dir;

  @BeforeEach
  void data() {
    try (Dataset ds = Jdal.create("GPKG", dir.resolve("stations.gpkg").toString(), Map.of())) {
      Layer l =
          ds.createLayer(
              FeatureType.of(
                  "stations",
                  GeometryType.POINT,
                  SpatialReference.WGS84,
                  List.of(
                      FieldDefn.of("name", FieldType.STRING),
                      FieldDefn.of("height", FieldType.REAL))),
              Map.of());
      l.insert(
          Feature.builder(l.type())
              .set("name", "Oslo")
              .set("height", 23.0)
              .geometry(Point.xy(10, 59))
              .build());
    }
  }

  private FeatureApi api(String descriptions) throws IOException {
    Path file = dir.resolve("api.json");
    Files.writeString(
        file,
        "{\"sources\": [{\"location\": \"stations.gpkg\"}], \"collections\": " + descriptions + "}");
    return ApiConfig.read(file.toString()).open();
  }

  private static JsonObject get(FeatureApi api, String path) throws IOException {
    try (ApiResponse r = api.handle(new ApiRequest("GET", path, null, "http://localhost", null))) {
      assertEquals(200, r.status(), path);
      var out = new java.io.ByteArrayOutputStream();
      r.writeTo(out);
      return (JsonObject) Json.parse(out.toString(StandardCharsets.UTF_8));
    }
  }

  private static final String DESCRIBED =
      """
      {"stations": {"title": "Weather stations", "description": "Where the weather is measured",
                    "properties": {"name": {"title": "Name", "description": "What people call it"},
                                   "height": {"description": "Metres above sea level"}}}}
      """;

  @Test
  void describesCollectionsAndProperties() throws IOException {
    try (FeatureApi api = api(DESCRIBED)) {
      String collection = get(api, "/collections/stations").toString();
      assertTrue(collection.contains("\"title\":\"Weather stations\""), collection);
      assertTrue(collection.contains("\"description\":\"Where the weather is measured\""), collection);
      assertTrue(get(api, "/collections").toString().contains("Weather stations"));

      for (String path : List.of("/collections/stations/schema", "/collections/stations/queryables")) {
        String schema = get(api, path).toString();
        assertTrue(schema.contains("\"title\":\"Weather stations\""), schema);
        assertTrue(schema.contains("\"title\":\"Name\""), schema);
        assertTrue(schema.contains("\"description\":\"What people call it\""), schema);
        assertTrue(schema.contains("\"description\":\"Metres above sea level\""), schema);
        assertTrue(schema.contains("\"title\":\"height\""), "a property without a title: " + schema);
      }
    }
  }

  @Test
  void usesTheIdWithoutADescription() throws IOException {
    try (FeatureApi api = api("{}")) {
      String collection = get(api, "/collections/stations").toString();
      assertTrue(collection.contains("\"title\":\"stations\""), collection);
      assertFalse(collection.contains("\"description\""), collection);
    }
  }

  @Test
  void leavesOutWhatIsNotThere() throws IOException {
    var warnings =
        Diagnostics.capture(
            () -> {
              try (FeatureApi api =
                  api(
                      "{\"nothing\": {\"title\": \"x\"},"
                          + " \"stations\": {\"properties\": {\"nope\": {\"title\": \"x\"}}}}")) {
                assertEquals(List.of("stations"), api.collections());
              } catch (IOException e) {
                throw new RuntimeException(e);
              }
            });
    assertTrue(warnings.stream().anyMatch(w -> w.contains("description of nothing")), warnings.toString());
    assertTrue(warnings.stream().anyMatch(w -> w.contains("property nope of stations")), warnings.toString());
  }

  @Test
  void rejectsMistakes() {
    var mistakes =
        Map.of(
            "{\"stations\": {\"titel\": \"x\"}}", "unknown member 'titel'",
            "{\"stations\": {\"title\": \"\"}}", "title must be a non-empty string",
            "{\"stations\": {\"properties\": {\"name\": {\"label\": \"x\"}}}}", "unknown member 'label'",
            "{\"stations\": 1}", "must be an object",
            "[]", "must be an object");
    mistakes.forEach(
        (descriptions, message) -> {
          var e =
              assertThrows(
                  JdalException.class,
                  () ->
                      ApiConfig.parse(
                          "{\"sources\": [{\"location\": \"a\"}], \"collections\": "
                              + descriptions
                              + "}"),
                  descriptions);
          assertTrue(e.getMessage().contains(message), descriptions + ": " + e.getMessage());
        });
  }
}
