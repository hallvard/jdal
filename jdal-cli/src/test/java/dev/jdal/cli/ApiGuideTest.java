package dev.jdal.cli;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.Dataset;
import dev.jdal.core.Diagnostics;
import dev.jdal.core.Jdal;
import dev.jdal.core.Layer;
import dev.jdal.core.Query;
import dev.jdal.core.SpatialOp;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldType;
import dev.jdal.geom.Envelope;
import dev.jdal.geom.GeometryType;
import dev.jdal.geom.Point;
import dev.jdal.geom.Wkt;
import dev.jdal.srs.CoordinateTransformation;
import dev.jdal.srs.SpatialReference;
import dev.jdal.utils.Translate;
import dev.jdal.utils.TranslateOptions;
import dev.jdal.vsi.Vsi;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The code of the usage guide (.claude/skills/jdal/SKILL.md), so that the examples stay correct.
 */
class ApiGuideTest {

  @TempDir Path dir;

  private String createCities() {
    String path = dir.resolve("cities.gpkg").toString();
    FeatureType type =
        FeatureType.of(
            "cities",
            GeometryType.POINT,
            SpatialReference.fromEpsg(4326),
            List.of(
                FieldDefn.of("name", FieldType.STRING), FieldDefn.of("pop", FieldType.INTEGER)));
    try (Dataset ds = Jdal.create("GPKG", path, Map.of())) {
      Layer layer = ds.createLayer(type, Map.of());
      layer.insert(
          Feature.builder(layer.type())
              .set("name", "Oslo")
              .set("pop", 700000)
              .geometry(Point.xy(10.75, 59.91))
              .build());
      layer.insert(
          Feature.builder(layer.type())
              .set("name", "Bergen")
              .set("pop", 285000)
              .geometry(Point.xy(5.32, 60.39))
              .build());
      layer.insert(
          Feature.builder(layer.type())
              .set("name", "Alta")
              .set("pop", 20000)
              .geometry(Point.xy(23.27, 69.97))
              .build());
    }
    return path;
  }

  @Test
  void serve() throws java.io.IOException {
    try (Dataset ds = Jdal.open(createCities());
        var server =
            dev.jdal.server.oapif.FeatureServer.start(
                ds, dev.jdal.server.oapif.ServerOptions.defaults().withPort(0))) {
      assertEquals(List.of("cities"), server.collections());
    }
  }

  @Test
  void severalSources() throws java.io.IOException {
    createCities();
    var config = dir.resolve("api.json");
    java.nio.file.Files.writeString(
        config,
        """
        {"title": "Cities twice",
         "crs": ["EPSG:25833"],
         "downloadLimit": 50000,
         "sources": [
           {"location": "cities.gpkg", "layers": ["cities"]},
           {"location": "cities.gpkg", "mapping": {"layers": {"cities": {"name": "byer"}}}}
         ]}
        """);
    try (var api = dev.jdal.server.oapif.ApiConfig.read(config.toString()).open()) {
      assertEquals(List.of("cities", "byer"), api.collections());
    }
  }

  @Test
  void providedFields() throws Exception {
    var mapping =
        dev.jdal.mapping.Mapping.parse(
            """
            {"layers": {"cities": {"provide": {
                "label": {"template": "{name} ({pop})"},
                "slug": {"template": "{name:lower:url}"}}}}}
            """);
    try (Dataset ds = mapping.apply(Jdal.open(createCities()));
        var server =
            dev.jdal.server.oapif.FeatureServer.start(
                ds, dev.jdal.server.oapif.ServerOptions.defaults().withPort(0));
        var client = java.net.http.HttpClient.newHttpClient()) {
      assertEquals(1, ds.requireLayer("cities").count(Query.sql("label = 'Alta (20000)'")));
      var request =
          java.net.http.HttpRequest.newBuilder(
                  server.uri().resolve("collections/cities/items?label=Alta%20(20000)"))
              .build();
      String body = client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString()).body();
      assertTrue(body.replace(" ", "").contains("\"slug\":\"alta\""), body);
      assertTrue(body.contains("Alta (20000)"), body);
      assertFalse(body.contains("Oslo"), body);
    }
  }

  @Test
  void convertedFields() throws Exception {
    var mapping =
        dev.jdal.mapping.Mapping.parse(
            """
            {"layers": {"cities": {"convert": {"name": "upper"}}}}
            """);
    try (Dataset ds = mapping.apply(Jdal.open(createCities()))) {
      var cities = ds.requireLayer("cities");
      assertEquals("name", cities.type().fields().get(0).name());
      assertEquals(1, cities.count(Query.sql("name = 'ALTA'")));
      assertEquals("ALTA", cities.featureByValue("name", "ALTA").orElseThrow().get("name"));
      assertTrue(cities.featureByValue("name", "Alta").isEmpty());
    }
  }

  @Test
  void mapping() throws Exception {
    var mapping =
        dev.jdal.mapping.Mapping.parse(
            """
            {"layers": {"cities": {"name": "byer", "fields": {"name": "navn", "pop": "innbyggere"}}}}
            """);
    try (Dataset ds = mapping.apply(Jdal.open(createCities()));
        var server =
            dev.jdal.server.oapif.FeatureServer.start(
                ds, dev.jdal.server.oapif.ServerOptions.defaults().withPort(0));
        var client = java.net.http.HttpClient.newHttpClient()) {
      assertEquals(2, ds.requireLayer("byer").count(Query.sql("innbyggere > 100000")));
      var request =
          java.net.http.HttpRequest.newBuilder(
                  server.uri().resolve("collections/byer/items?navn=Alta"))
              .build();
      String body = client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString()).body();
      assertTrue(body.replace(" ", "").contains("\"innbyggere\":20000"), body);
      assertFalse(body.contains("Oslo"), body);
    }
    var hidden = dev.jdal.mapping.Mapping.parse("{\"layers\": {\"cities\": {\"drop\": [\"pop\"]}}}");
    try (Dataset ds = hidden.apply(Jdal.open(dir.resolve("cities.gpkg").toString()));
        var server =
            dev.jdal.server.oapif.FeatureServer.start(
                ds, dev.jdal.server.oapif.ServerOptions.defaults().withPort(0));
        var client = java.net.http.HttpClient.newHttpClient()) {
      var handler = java.net.http.HttpResponse.BodyHandlers.ofString();
      var get = java.net.http.HttpRequest.newBuilder();
      var items = client.send(get.uri(server.uri().resolve("collections/cities/items")).build(), handler);
      assertFalse(items.body().contains("700000"), items.body());
      var filtered =
          client.send(
              get.uri(server.uri().resolve("collections/cities/items?pop=700000")).build(), handler);
      assertEquals(400, filtered.statusCode());
      var queryables =
          client.send(
              get.uri(server.uri().resolve("collections/cities/queryables")).build(), handler);
      assertFalse(queryables.body().contains("\"pop\""), queryables.body());
      // nor does a download have the field
      var file =
          client.send(
              get.uri(server.uri().resolve("download")).build(),
              java.net.http.HttpResponse.BodyHandlers.ofFile(dir.resolve("download.gpkg")));
      try (Dataset downloaded = Jdal.open(file.body().toString())) {
        assertEquals(
            List.of("name"),
            downloaded.requireLayer("cities").type().fields().stream()
                .map(FieldDefn::name)
                .toList());
      }
    }
  }

  @Test
  void datatypes() throws Exception {
    var mapping =
        dev.jdal.mapping.Mapping.parse(
            """
            {"datatypes": {"Info": ["navn", "folk"]},
             "layers": {"cities": {"collect": {"info": {"type": "Info",
                        "from": {"navn": "name", "folk": "pop"}}}}}}
            """);
    String path = createCities();
    try (Dataset ds = mapping.apply(Jdal.open(path));
        var server =
            dev.jdal.server.oapif.FeatureServer.start(
                ds, dev.jdal.server.oapif.ServerOptions.defaults().withPort(0));
        var client = java.net.http.HttpClient.newHttpClient()) {
      var handler = java.net.http.HttpResponse.BodyHandlers.ofString();
      var uri = server.uri().resolve("collections/cities/items?info.navn=Alta");
      String body =
          client.send(java.net.http.HttpRequest.newBuilder(uri).build(), handler).body();
      assertTrue(
          body.replace(" ", "").contains("\"info\":{\"navn\":\"Alta\",\"folk\":20000}"), body);
      assertFalse(body.contains("Oslo"), body);

      // a format without objects gets flat fields
      try (Dataset out = Jdal.create("GPKG", dir.resolve("flat.gpkg").toString(), Map.of())) {
        Translate.translate(ds, out, TranslateOptions.defaults());
      }
      String json = dir.resolve("nested.geojson").toString();
      try (Dataset out = Jdal.create("GeoJSON", json, Map.of())) {
        Translate.translate(ds, out, TranslateOptions.defaults());
      }
      assertTrue(
          Vsi.global().readString(json).replace(" ", "").contains("\"info\":{\"navn\":\"Oslo\""));
    }
    try (Dataset flat = Jdal.open(dir.resolve("flat.gpkg").toString())) {
      assertEquals(
          List.of("info_navn", "info_folk"),
          flat.requireLayer("cities").type().fields().stream().map(FieldDefn::name).toList());
      assertEquals(1, flat.requireLayer("cities").count(Query.sql("info_navn = 'oslo'")));
    }
  }

  @Test
  void datatypesRoundTrip() {
    String types =
        """
        "datatypes": {"Info": ["navn", {"name": "folk", "type": "Integer"}]}
        """;
    String collect =
        "{" + types + ", \"layers\": {\"cities\": {\"collect\": {\"info\": {\"type\": \"Info\","
            + " \"prefix\": \"i_\"}}, \"name\": \"byer\"}}}";
    String nested = "{" + types + ", \"layers\": {\"byer\": {\"nested\": {\"info\": \"Info\"}}}}";
    String flatten =
        "{" + types + ", \"layers\": {\"byer\": {\"flatten\": {\"info\": {\"type\": \"Info\","
            + " \"prefix\": \"i_\"}}}}}";

    // columns
    String columns = dir.resolve("columns.gpkg").toString();
    try (Dataset source = Jdal.open(createCities());
        Dataset renamed =
            dev.jdal.mapping.Mapping.parse(
                    "{\"layers\": {\"cities\": {\"fields\": {\"name\": \"i_navn\", \"pop\": \"i_folk\"}}}}")
                .apply(source);
        Dataset out = Jdal.create("GPKG", columns, Map.of())) {
      Translate.translate(renamed, out, TranslateOptions.defaults());
    }
    // to nested GeoJSON
    String first = dir.resolve("byer.geojson").toString();
    Translate.translate(
        columns,
        first,
        TranslateOptions.defaults(),
        ds -> dev.jdal.mapping.Mapping.parse(collect).apply(ds));
    // taken as an object again, it is written as it was
    String second = dir.resolve("again").resolve("byer.geojson").toString();
    dir.resolve("again").toFile().mkdir();
    Translate.translate(
        first,
        second,
        TranslateOptions.defaults(),
        ds -> dev.jdal.mapping.Mapping.parse(nested).apply(ds));
    assertEquals(read(first), read(second));
    // and flattened, the columns are back
    String back = dir.resolve("back.gpkg").toString();
    Translate.translate(
        first,
        back,
        TranslateOptions.defaults(),
        ds -> dev.jdal.mapping.Mapping.parse(flatten).apply(ds));
    try (Dataset a = Jdal.open(columns);
        Dataset b = Jdal.open(back)) {
      Layer before = a.layers().getFirst(), after = b.layers().getFirst();
      assertEquals(
          before.type().fields().stream().map(f -> f.name() + " " + f.type()).toList(),
          after.type().fields().stream().map(f -> f.name() + " " + f.type()).toList());
      assertEquals(
          before.features().map(Feature::values).toList(),
          after.features().map(Feature::values).toList());
    }
  }

  private static String read(String path) {
    try {
      return Vsi.global().readString(path);
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  @Test
  void codelistsAndSchema() throws Exception {
    var mapping =
        dev.jdal.mapping.Mapping.parse(
            """
            {"codelists": {"Navn": {"Oslo": "Hovedstad", "Bergen": null}, "Folk": [20000, 700000]},
             "datatypes": {"Info": ["navn", "folk"]},
             "layers": {"cities": {"codelists": {"name": "Navn", "pop": "Folk"},
                 "collect": {"info": {"type": "Info", "from": {"navn": "name", "folk": "pop"}}}}}}
            """);
    try (Dataset ds = mapping.apply(Jdal.open(createCities()));
        var server =
            dev.jdal.server.oapif.FeatureServer.start(
                ds, dev.jdal.server.oapif.ServerOptions.defaults().withPort(0));
        var client = java.net.http.HttpClient.newHttpClient()) {
      var handler = java.net.http.HttpResponse.BodyHandlers.ofString();
      java.util.function.Function<String, java.net.http.HttpResponse<String>> get =
          path -> {
            try {
              return client.send(
                  java.net.http.HttpRequest.newBuilder(server.uri().resolve(path)).build(), handler);
            } catch (Exception e) {
              throw new IllegalStateException(e);
            }
          };
      assertTrue(
          get.apply("collections/cities")
              .body()
              .contains("http://www.opengis.net/def/rel/ogc/1.0/schema"));
      var response = get.apply("collections/cities/schema");
      assertEquals(
          "application/schema+json", response.headers().firstValue("Content-Type").orElseThrow());
      var schema = (dev.jdal.json.JsonObject) dev.jdal.json.Json.parse(response.body());
      var properties = schema.path("properties");
      assertEquals("id", properties.path("id").path("x-ogc-role").asString(null));
      assertEquals("geometry-point", properties.path("geom").path("format").asString(null));
      assertEquals("#/$defs/Info", properties.path("info").path("$ref").asString(null));
      var members = schema.path("$defs").path("Info").path("properties");
      assertEquals("[\"Oslo\",\"Bergen\",null]", members.path("navn").path("enum").toJson());
      assertEquals("[\"string\",\"null\"]", members.path("navn").path("type").toJson());
      assertEquals(
          "Hovedstad", members.path("navn").path("oneOf").path(0).path("title").asString(null));
      assertEquals("[20000,700000,null]", members.path("folk").path("enum").toJson());
      assertEquals("null", members.path("folk").path("oneOf").toJson());

      String queryables = get.apply("collections/cities/queryables").body();
      assertTrue(queryables.replace(" ", "").contains("\"enum\":[20000,700000]"), queryables);

      // the codelists go along into a download
      var file =
          client.send(
              java.net.http.HttpRequest.newBuilder(server.uri().resolve("download")).build(),
              java.net.http.HttpResponse.BodyHandlers.ofFile(dir.resolve("codes.gpkg")));
      try (Dataset downloaded = Jdal.open(file.body().toString())) {
        var fields = downloaded.requireLayer("cities").type().fields();
        assertEquals("Navn", fields.getFirst().domain().name());
        assertEquals("Hovedstad", fields.getFirst().domain().codes().get("Oslo"));
      }
    }
  }

  @Test
  void readFilterAndQuery() {
    String path = createCities();
    try (Dataset ds = Jdal.open(path)) {
      Layer layer = ds.requireLayer("cities");
      assertEquals(
          List.of("name:String", "pop:Integer"),
          layer.type().fields().stream()
              .map(f -> f.name() + ":" + f.type().displayName())
              .toList());

      // attribute filter (OGR SQL WHERE syntax), bounding box and limit in one query
      Query q = Query.sql("pop > 100000").withBbox(new Envelope(0, 55, 15, 65)).withLimit(10);
      try (Stream<Feature> s = layer.features(q)) {
        assertEquals(List.of("Oslo", "Bergen"), s.map(f -> (String) f.get("name")).toList());
      }
      // a polygon: exact intersection (jdal-ops)
      Query inPolygon =
          Query.spatial(
              SpatialOp.INTERSECTS, Wkt.read("POLYGON ((0 58, 12 58, 12 62, 0 62, 0 58))"));
      assertEquals(2, layer.count(inPolygon));
      assertEquals(3, layer.count());
      assertEquals(
          "POINT (10.75 59.91)",
          layer.features(Query.sql("name = 'Oslo'")).findFirst().orElseThrow().geometry().toWkt());
    }
  }

  @Test
  void sql() {
    String path = createCities();
    try (Dataset ds = Jdal.open(path)) {
      // GeoPackage and PostGIS run the statement in the database; "OGRSQL" selects the generic
      // engine
      try (Layer r =
          ds.executeSql("SELECT name, pop FROM cities WHERE pop > 100000 ORDER BY pop DESC")) {
        assertEquals(
            List.of("Oslo", "Bergen"), r.features().map(f -> (String) f.get("name")).toList());
      }
      try (Layer r =
          ds.executeSql("SELECT name, OGR_GEOM_AREA FROM cities WHERE name LIKE 'B%'", "OGRSQL")) {
        assertEquals(1, r.count());
      }
      try (Layer r = ds.executeSql("SELECT count(*) FROM cities", "OGRSQL")) {
        assertEquals(3, ((Number) r.features().findFirst().orElseThrow().get(0)).intValue());
      }
    }
  }

  @Test
  void updateAndDelete() {
    String path = createCities();
    try (Dataset ds = Jdal.open(path, true, Map.of())) { // true: update mode
      Layer layer = ds.requireLayer("cities");
      Feature oslo = layer.features(Query.sql("name = 'Oslo'")).findFirst().orElseThrow();
      layer.update(oslo.with("pop", 710000));
      assertTrue(
          layer.delete(layer.features(Query.sql("name = 'Alta'")).findFirst().orElseThrow().fid()));
    }
    try (Dataset ds = Jdal.open(path)) {
      Layer layer = ds.requireLayer("cities");
      assertEquals(2, layer.count());
      assertEquals(
          710000, layer.features(Query.sql("name = 'Oslo'")).findFirst().orElseThrow().get("pop"));
    }
  }

  @Test
  void convertWithTheApi() {
    String path = createCities();
    String out = dir.resolve("cities.geojson").toString();
    long n =
        Translate.translate(
            path,
            out,
            TranslateOptions.defaults()
                .withDriver("GeoJSON")
                .withTargetSrs(SpatialReference.fromEpsg(25833))
                .withWhere(f -> ((Integer) f.get("pop")) > 100000)
                .withLimit(5));
    assertEquals(2, n);
    try (Dataset ds = Jdal.open(out)) {
      Point oslo = (Point) ds.layers().getFirst().features().findFirst().orElseThrow().geometry();
      assertEquals(262410, oslo.x(), 100); // UTM 33N, central meridian 15 east
    }
  }

  @Test
  void crsAndGeometry() {
    var toUtm =
        CoordinateTransformation.between(
            SpatialReference.fromEpsg(4326), SpatialReference.fromEpsg(25833));
    Point p = (Point) toUtm.transform(Point.xy(10.75, 59.91));
    assertEquals(262410, p.x(), 100);
    assertEquals("POINT (1 2)", Wkt.read("POINT(1 2)").toWkt());
    assertEquals(new Envelope(0, 0, 2, 1), Wkt.read("LINESTRING (0 0, 2 1)").envelope());
  }

  @Test
  void virtualFilesAndWarnings() throws Exception {
    Vsi.global().writeString("/vsimem/guide_cities.csv", "name,pop\nOslo,700000\nBergen,285000\n");
    try (Dataset ds =
        Jdal.open("/vsimem/guide_cities.csv", false, Map.of("AUTODETECT_TYPE", "YES"))) {
      assertEquals(2, ds.layers().getFirst().count());
      assertEquals(FieldType.INTEGER, ds.layers().getFirst().type().fields().get(1).type());
    }
    List<String> warnings =
        Diagnostics.capture(
            () ->
                Jdal.open("/vsimem/guide_cities.csv", false, Map.of("SEPARATOR", "SEMICOLON"))
                    .close());
    assertNotNull(warnings);
    Vsi.global().delete("/vsimem/guide_cities.csv");
  }
}
