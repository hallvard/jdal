package dev.jdal.mapping;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.*;
import dev.jdal.srs.SpatialReference;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MappingTest {

  private static final String ROADS =
      """
      {"layers": {"VEG": {"name": "roads", "fields": {"navn": "name", "Lengde": "length"}}}}
      """;

  @TempDir Path dir;

  private Dataset source() {
    String path = dir.resolve("veg.gpkg").toString();
    try (Dataset ds = Jdal.create("GPKG", path, Map.of())) {
      for (String layerName : List.of("veg", "other")) {
        Layer l =
            ds.createLayer(
                FeatureType.of(
                    layerName,
                    GeometryType.POINT,
                    SpatialReference.fromEpsg(4326),
                    List.of(
                        FieldDefn.of("navn", FieldType.STRING),
                        FieldDefn.of("lengde", FieldType.INTEGER))),
                Map.of());
        for (int i = 1; i <= 5; i++) {
          l.insert(
              Feature.builder(l.type())
                  .set("navn", "v" + i)
                  .set("lengde", i * 10)
                  .geometry(Point.xy(i, 60))
                  .build());
        }
      }
    }
    return Jdal.open(path);
  }

  private static List<Object> names(Stream<Feature> features) {
    try (features) {
      return features.map(f -> f.get("name")).toList();
    }
  }

  @Test
  void renamesLayersAndFields() {
    try (Dataset ds = Mapping.parse(ROADS).apply(source())) {
      assertEquals(List.of("roads", "other"), ds.layers().stream().map(Layer::name).toList());
      Layer roads = ds.requireLayer("roads");
      assertEquals("roads", roads.type().name());
      assertEquals(
          List.of("name", "length"), roads.type().fields().stream().map(FieldDefn::name).toList());
      assertEquals(30, roads.feature(3).orElseThrow().get("length"));
      assertEquals(5, roads.count());
      assertTrue(ds.layer("veg").isEmpty());
      assertEquals("navn", ds.requireLayer("other").type().fields().getFirst().name());
      assertFalse(roads.can(Capability.SEQUENTIAL_WRITE));
    }
  }

  @Test
  void filtersUseTheNewNames() {
    try (Dataset ds = Mapping.parse(ROADS).apply(source())) {
      Layer roads = ds.requireLayer("roads");
      Query q = Query.sql("length > 10 AND name <> 'v4'");
      assertEquals(List.of("v2", "v3", "v5"), names(roads.features(q)));
      assertEquals(List.of("v2", "v3"), names(roads.features(q.withLimit(2))));
      assertEquals(List.of("v3", "v5"), names(roads.features(q, 1)));
      assertEquals(3, roads.count(q));
      assertEquals(List.of("v2", "v3"), names(roads.features(q.withBbox(box(1.5, 3.5)))));
      Query predicate = Query.where(f -> f.get("name").equals("v2"));
      assertEquals(List.of("v2"), names(roads.features(predicate)));
      assertEquals(List.of("v4", "v5"), names(roads.features(Query.ALL, 3)));
      try (Stream<Feature> s =
          ds.executeSql("SELECT name FROM roads WHERE length = 50").features()) {
        assertEquals(List.of("v5"), names(s));
      }
    }
  }

  private static Envelope box(double minX, double maxX) {
    return new Envelope(minX, 59, maxX, 61);
  }

  @Test
  void namesCanBeSwapped() {
    Mapping swap =
        Mapping.parse(
            """
            {"layers": {"veg": {"name": "other", "fields": {"navn": "lengde", "lengde": "navn"}},
                        "other": {"name": "veg"}}}
            """);
    try (Dataset ds = swap.apply(source())) {
      Feature f = ds.requireLayer("other").features(Query.sql("navn = 20")).findFirst().orElseThrow();
      assertEquals("v2", f.get("lengde"));
    }
  }

  @Test
  void droppedFieldsCannotBeSeenOrQueried() {
    Mapping mapping =
        Mapping.parse(
            """
            {"layers": {"veg": {"drop": ["NAVN"], "fields": {"lengde": "navn"}}}}
            """);
    try (Dataset ds = mapping.apply(source())) {
      Layer veg = ds.requireLayer("veg");
      assertEquals(List.of("navn"), veg.type().fields().stream().map(FieldDefn::name).toList());
      assertEquals(List.of(30), veg.feature(3).orElseThrow().values());
      // "navn" is now the length, and the dropped names are gone from filters and SQL
      assertEquals(1, veg.count(Query.sql("navn = 30")));
      assertThrows(RuntimeException.class, () -> veg.count(Query.sql("lengde = 30")));
    }
    try (Dataset ds = Mapping.parse("{\"layers\": {\"veg\": {\"drop\": [\"navn\"]}}}")
        .apply(Jdal.open(sourcePath()))) {
      Layer veg = ds.requireLayer("veg");
      assertThrows(RuntimeException.class, () -> veg.count(Query.sql("navn = 'v1'")));
      assertThrows(
          RuntimeException.class, () -> ds.executeSql("SELECT navn FROM veg").features().toList());
      try (Stream<Feature> s = veg.features(Query.sql("lengde = 20"))) {
        assertEquals(List.of(List.of(20)), s.map(Feature::values).toList());
      }
    }
  }

  @Test
  void onlyKeptFieldsAreSeenIncludingNoneAddedLater() {
    Mapping mapping =
        Mapping.parse(
            "{\"layers\": {\"veg\": {\"keep\": [\"LENGDE\"], \"fields\": {\"lengde\": \"length\"}}}}");
    source().close();
    try (Dataset ds = Jdal.open(sourcePath(), true, Map.of())) {
      ds.requireLayer("veg").addField(FieldDefn.of("secret", FieldType.STRING));
    }
    try (Dataset ds = mapping.apply(Jdal.open(sourcePath()))) {
      Layer veg = ds.requireLayer("veg");
      assertEquals(List.of("length"), veg.type().fields().stream().map(FieldDefn::name).toList());
      assertEquals(List.of(30), veg.feature(3).orElseThrow().values());
      assertEquals(1, veg.count(Query.sql("length = 30")));
      assertThrows(RuntimeException.class, () -> veg.count(Query.sql("navn = 'v1'")));
      assertThrows(RuntimeException.class, () -> veg.count(Query.sql("secret IS NULL")));
    }
    try (Dataset ds =
        Mapping.parse("{\"layers\": {\"veg\": {\"keep\": []}}}").apply(Jdal.open(sourcePath()))) {
      Feature f = ds.requireLayer("veg").feature(3).orElseThrow();
      assertEquals(List.of(), f.values());
      assertNotNull(f.geometry());
    }
  }

  @Test
  void theSourceGetsTheFilterWithItsOwnNames() throws Exception {
    source().close();
    try (var c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + sourcePath());
        var st = c.createStatement()) {
      // a geometry that cannot be decoded: reading this row fails
      st.execute("UPDATE veg SET geom = x'00' WHERE navn = 'v5'");
    }
    try (Dataset ds = Mapping.parse(ROADS).apply(Jdal.open(sourcePath()))) {
      Layer roads = ds.requireLayer("roads");
      assertThrows(JdalException.class, () -> names(roads.features()));
      assertEquals(List.of("v2"), names(roads.features(Query.sql("name = 'V2'"))));
      // the arithmetic stays here, the comparison goes to the source
      assertEquals(
          List.of("v3"), names(roads.features(Query.sql("length = 30 AND length + 1 = 31"))));
      assertEquals(
          List.of("v1", "v2"), names(roads.features(Query.sql("NOT (length > 20) AND fid < 4"))));
    }
  }

  @Test
  void mistakesAreReported() {
    assertMessage("not valid JSON", "{");
    assertMessage("unknown member 'layer'", "{\"layer\": {}}");
    assertMessage("unknown member 'field'", "{\"layers\": {\"veg\": {\"field\": {}}}}");
    assertMessage("non-empty string", "{\"layers\": {\"veg\": {\"name\": \"\"}}}");
    assertMessage("mapped twice", "{\"layers\": {\"veg\": {}, \"VEG\": {}}}");
    assertMessage("no layer 'road'", "{\"layers\": {\"road\": {}}}");
    assertMessage("no field 'nvn'", "{\"layers\": {\"veg\": {\"fields\": {\"nvn\": \"n\"}}}}");
    assertMessage("two layers", "{\"layers\": {\"veg\": {\"name\": \"Other\"}}}");
    assertMessage("drop must be an array", "{\"layers\": {\"veg\": {\"drop\": \"navn\"}}}");
    assertMessage("no field 'nvn'", "{\"layers\": {\"veg\": {\"drop\": [\"nvn\"]}}}");
    assertMessage(
        "both renamed and dropped",
        "{\"layers\": {\"veg\": {\"drop\": [\"Navn\"], \"fields\": {\"navn\": \"n\"}}}}");
    assertMessage(
        "either keep or drop", "{\"layers\": {\"veg\": {\"keep\": [\"navn\"], \"drop\": []}}}");
    assertMessage("keep must be an array", "{\"layers\": {\"veg\": {\"keep\": \"navn\"}}}");
    assertMessage("no field 'nvn'", "{\"layers\": {\"veg\": {\"keep\": [\"nvn\"]}}}");
    assertMessage(
        "renamed but not kept",
        "{\"layers\": {\"veg\": {\"keep\": [], \"fields\": {\"navn\": \"n\"}}}}");
    assertMessage(
        "two fields", "{\"layers\": {\"veg\": {\"fields\": {\"navn\": \"Lengde\"}}}}");
  }

  private void assertMessage(String expected, String json) {
    try (Dataset ds = Jdal.open(sourcePath())) {
      var e = assertThrows(JdalException.class, () -> Mapping.parse(json).apply(ds));
      assertTrue(e.getMessage().contains(expected), e.getMessage());
    }
  }

  private String sourcePath() {
    Path path = dir.resolve("veg.gpkg");
    if (!java.nio.file.Files.exists(path)) source().close();
    return path.toString();
  }
}
