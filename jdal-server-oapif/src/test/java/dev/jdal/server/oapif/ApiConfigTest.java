package dev.jdal.server.oapif;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.*;
import dev.jdal.json.Json;
import dev.jdal.mapping.SourceUnavailableException;
import dev.jdal.mapping.Sources;
import dev.jdal.srs.SpatialReference;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** An API configured in JSON, with layers from several sources. */
class ApiConfigTest {

  @TempDir Path dir;

  @BeforeEach
  void data() {
    write("roads.gpkg", "roads", "internal");
    write("stations.gpkg", "stations");
  }

  /** A GeoPackage with one point, at 10 63, in each layer. */
  private void write(String file, String... layers) {
    try (Dataset ds = Jdal.create("GPKG", dir.resolve(file).toString(), Map.of())) {
      for (String name : layers) {
        Layer l =
            ds.createLayer(
                FeatureType.of(
                    name,
                    GeometryType.POINT,
                    SpatialReference.WGS84,
                    List.of(FieldDefn.of("title", FieldType.STRING))),
                Map.of());
        l.insert(Feature.builder(l.type()).set("title", name).geometry(Point.xy(10, 63)).build());
      }
    }
  }

  private ApiConfig config(String json) throws IOException {
    Path file = dir.resolve("api.json");
    Files.writeString(file, json);
    return ApiConfig.read(file.toString());
  }

  private static ApiResponse get(FeatureApi api, String path, String query) {
    return api.handle(new ApiRequest("GET", path, query, "http://localhost", null));
  }

  private static String text(ApiResponse response) throws IOException {
    try (response) {
      var out = new java.io.ByteArrayOutputStream();
      response.writeTo(out);
      return out.toString(StandardCharsets.UTF_8);
    }
  }

  private static final String TWO_SOURCES =
      """
      {"title": "Roads and stations",
       "crs": ["EPSG:25833"],
       "sources": [
         {"location": "roads.gpkg", "layers": ["Roads"],
          "mapping": {"layers": {"roads": {"name": "veg", "fields": {"title": "navn"}}}}},
         {"location": "stations.gpkg"}]}
      """;

  @Test
  void servesLayersOfSeveralSources() throws IOException {
    try (FeatureApi api = config(TWO_SOURCES).open()) {
      assertEquals(List.of("veg", "stations"), api.collections());
      assertTrue(text(get(api, "/", null)).contains("Roads and stations"));
      assertTrue(text(get(api, "/collections/veg", null)).contains("EPSG/0/25833"));
      assertTrue(text(get(api, "/collections/veg/items", null)).contains("\"navn\":\"roads\""));
      assertTrue(text(get(api, "/collections/stations/items", null)).contains("stations"));
      assertEquals(404, status(api, "/collections/internal"));
    }
  }

  private static int status(FeatureApi api, String path) throws IOException {
    try (ApiResponse r = get(api, path, null)) {
      return r.status();
    }
  }

  @Test
  void downloadsLayersOfSeveralSourcesInOneFile() throws IOException {
    Path file = dir.resolve("download.gpkg");
    try (FeatureApi api = config(TWO_SOURCES).open();
        ApiResponse r = get(api, "/download", "bbox=9,62,11,64");
        var out = Files.newOutputStream(file)) {
      assertEquals(200, r.status());
      r.writeTo(out);
    }
    try (Dataset ds = Jdal.open(file.toString())) {
      assertEquals(List.of("veg", "stations"), ds.layers().stream().map(Layer::name).toList());
      for (Layer l : ds.layers()) assertEquals(1, l.count(), l.name());
    }
  }

  @Test
  void readsOptions() throws IOException {
    ServerOptions options =
        config(
                """
                {"sources": [{"location": "stations.gpkg"}], "baseUrl": "https://example.org/api",
                 "downloadLimit": 0, "connections": 3, "concurrentDownloads": 1,
                 "areaSimplification": 0.2}
                """)
            .options();
    assertEquals("https://example.org/api", options.baseUrl());
    assertEquals(0, options.downloadLimit());
    assertEquals(3, options.connections());
    assertEquals(1, options.concurrentDownloads());
    assertEquals(0.2, options.areaSimplification());
  }

  @Test
  void rejectsMistakes() {
    var mistakes =
        Map.of(
            "[]", "must be an object",
            "{}", "needs sources",
            "{\"sources\": []}", "there is no source",
            "{\"sources\": [{}]}", "source 1, location",
            "{\"sources\": [{\"location\": \"a\", \"layer\": 1}]}", "unknown member 'layer'",
            "{\"sources\": [{\"location\": \"a\"}], \"titel\": \"x\"}", "unknown member 'titel'",
            "{\"sources\": [{\"location\": \"a\"}], \"connections\": 0}", "At least one",
            "{\"sources\": [{\"location\": \"a\"}], \"downloadLimit\": 1.5}", "whole number",
            "{\"sources\": [{\"location\": \"a\"}], \"areaSimplification\": -1}", "not negative",
            "{\"sources\": [{\"location\": \"a\"}], \"crs\": [\"nope\"]}", "unknown crs nope");
    mistakes.forEach(
        (json, message) -> {
          var e = assertThrows(JdalException.class, () -> ApiConfig.parse(json), json);
          assertTrue(e.getMessage().contains(message), json + ": " + e.getMessage());
        });
  }

  private void fails(String sources, String message) throws IOException {
    ApiConfig config = config("{\"sources\": " + sources + "}");
    var e = assertThrows(JdalException.class, config::open);
    assertTrue(e.getMessage().contains(message), e.getMessage());
  }

  @Test
  void rejectsWhatTheSourcesDoNotAllow() throws IOException {
    fails(
        "[{\"location\": \"stations.gpkg\"}, {\"location\": \"stations.gpkg\"}]",
        "sources 1 and 2 both have a layer 'stations'");
    fails(
        "[{\"location\": \"stations.gpkg\", \"layers\": [\"roads\"]}]",
        "no layer 'roads' in source 1");
    fails(
        "[{\"location\": \"stations.gpkg\"}, {\"location\": \"missing.gpkg\"}]",
        "Cannot open source 2");
  }

  /** Moves a source away, or back. */
  private void move(String from, String to) throws IOException {
    Files.move(dir.resolve(from), dir.resolve(to));
  }

  @Test
  void keepsServingWhenASourceFails() throws IOException {
    ApiConfig config = config(TWO_SOURCES);
    var datasets = config.sources().opener(Duration.ZERO);
    datasets.get().close(); // the first opening finds the layers
    move("stations.gpkg", "away.gpkg");
    // what a server sees when it opens another connection while a source is down
    try (FeatureApi api = new FeatureApi(datasets, config.options())) {
      assertEquals(List.of("veg", "stations"), api.collections());
      assertEquals(200, status(api, "/collections"));
      assertEquals(200, status(api, "/collections/stations"));
      assertEquals(200, status(api, "/collections/stations/schema"));
      assertEquals(200, status(api, "/collections/veg/items"));
      try (ApiResponse r = get(api, "/collections/stations/items", null)) {
        assertEquals(503, r.status());
        assertNotNull(r.headers().get("Retry-After"));
      }
      assertEquals(503, status(api, "/collections/stations/items/1"));
      // a download that lacks a part is no download
      try (ApiResponse r = get(api, "/download", null)) {
        assertEquals(503, r.status());
        var out = new java.io.ByteArrayOutputStream();
        r.writeTo(out);
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("stations"));
      }
      try (ApiResponse r = get(api, "/download", "collections=veg")) {
        assertEquals(200, r.status());
      }

      move("away.gpkg", "stations.gpkg");
      assertTrue(text(get(api, "/collections/stations/items", null)).contains("stations"));
    }
  }

  @Test
  void leavesAFailedSourceAloneForAWhile() throws IOException {
    var datasets = config(TWO_SOURCES).sources().opener(Duration.ofHours(1));
    datasets.get().close();
    move("stations.gpkg", "away.gpkg");
    datasets.get().close(); // fails, and is noted
    move("away.gpkg", "stations.gpkg");
    try (Dataset ds = datasets.get()) {
      Layer stations = ds.requireLayer("stations");
      assertThrows(SourceUnavailableException.class, stations::count);
      assertTrue(ds.isUsable());
      assertEquals(1, ds.requireLayer("veg").count());
    }
  }

  @Test
  void startsWithoutAnOptionalSource() throws IOException {
    var config =
        config(
            """
            {"sources": [{"location": "stations.gpkg"},
                         {"location": "missing.gpkg", "optional": true}]}
            """);
    var warnings =
        Diagnostics.capture(
            () -> {
              try (FeatureApi api = config.open()) {
                assertEquals(List.of("stations"), api.collections());
              }
            });
    assertTrue(
        warnings.stream().anyMatch(w -> w.contains("Source 2 is left out")), warnings.toString());
    fails("[{\"location\": \"missing.gpkg\", \"optional\": true}]", "no source can be opened");
  }

  @Test
  void identifiesFeaturesByAField() throws IOException {
    for (String mapping :
        List.of(
            "{\"layers\": {\"stations\": {\"id\": \"title\"}}}",
            "{\"layers\": {\"stations\": {\"id\": \"title\", \"fields\": {\"title\": \"navn\"}}}}",
            "{\"layers\": {\"stations\": {\"id\": \"title\", \"collect\":"
                + " {\"ident\": {\"from\": {\"navn\": \"title\"}}}}}}")) {
      var config =
          config(
              "{\"sources\": [{\"location\": \"stations.gpkg\", \"mapping\": "
                  + mapping
                  + "}]}");
      try (FeatureApi api = config.open()) {
        String items = text(get(api, "/collections/stations/items", null));
        assertTrue(items.contains("\"id\":\"stations\""), items);
        String item = text(get(api, "/collections/stations/items/stations", null));
        assertTrue(item.contains("/collections/stations/items/stations\""), item);
        assertEquals(404, status(api, "/collections/stations/items/Stations"));
        assertEquals(404, status(api, "/collections/stations/items/1"));
        String schema = text(get(api, "/collections/stations/schema", null));
        assertTrue(Json.parse(schema).toString().contains("\"type\":\"string\",\"readOnly\""), schema);
      }
    }
    fails(
        "[{\"location\": \"stations.gpkg\", \"mapping\": {\"layers\": {\"stations\":"
            + " {\"id\": \"nope\"}}}}]",
        "no field 'nope'");
    fails(
        "[{\"location\": \"stations.gpkg\", \"mapping\": {\"layers\": {\"stations\":"
            + " {\"id\": \"title\", \"drop\": [\"title\"]}}}}]",
        "is the id but is left out");
  }

  @Test
  void fillsInSettings() {
    var json =
        Json.parse(
            """
            [{"location": "PG:dbname=gis password=${PASSWORD}", "options": {"A": "${PASSWORD}"}}]
            """);
    var source = Sources.parse(json, "/data", Map.of("PASSWORD", "s$cr\\et")::get).sources();
    assertEquals("PG:dbname=gis password=s$cr\\et", source.getFirst().location());
    assertEquals("s$cr\\et", source.getFirst().options().get("A"));
    assertFalse(source.toString().contains("s$cr"));
    var e = assertThrows(JdalException.class, () -> Sources.parse(json, null, name -> null));
    assertTrue(e.getMessage().contains("the setting PASSWORD is not set"), e.getMessage());
  }
}
