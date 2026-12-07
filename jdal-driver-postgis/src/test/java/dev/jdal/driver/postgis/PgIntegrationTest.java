package dev.jdal.driver.postgis;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.*;
import dev.jdal.srs.SpatialReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Needs a PostGIS database. Set {@code JDAL_TEST_PG} to a connection string, e.g. {@code
 * PG:host=localhost dbname=jdal user=postgres password=postgres}, for example against {@code docker
 * run -p 5432:5432 -e POSTGRES_PASSWORD=postgres postgis/postgis}. Skipped otherwise. The test
 * creates and drops the tables {@code jdal_it_*}.
 */
class PgIntegrationTest {

  static String conn;

  @BeforeAll
  static void connection() {
    conn = System.getenv("JDAL_TEST_PG");
    Assumptions.assumeTrue(conn != null && !conn.isBlank(), "JDAL_TEST_PG not set");
  }

  @Test
  void rowsAreStreamedAlsoWhenReadsAreNested() {
    String name = "jdal_it_stream";
    try (Dataset ds = Jdal.open(conn, true, Map.of())) {
      Layer l =
          ds.createLayer(
              FeatureType.of(
                  name, GeometryType.NONE, null, List.of(FieldDefn.of("n", FieldType.INTEGER))),
              Map.of("OVERWRITE", "YES"));
      for (int n = 0; n < 3500; n++) l.insert(Feature.builder(l.type()).set("n", n).build());
    }
    try (Dataset ds = Jdal.open(conn)) {
      Layer l = ds.requireLayer(name);
      try (var outer = l.features()) {
        var rows = outer.iterator();
        rows.next();
        // another read starts and ends while this one has more portions to fetch
        try (var inner = l.features(Query.sql("n < 5"))) {
          assertEquals(5, inner.count());
        }
        assertEquals(3500, l.count());
        int n = 1;
        while (rows.hasNext()) {
          rows.next();
          n++;
        }
        assertEquals(3500, n);
      }
      try (var early = l.features()) {
        early.iterator().next(); // closed before the end
      }
      assertEquals(10, l.count(Query.sql("n < 10")));
    } finally {
      try (Dataset ds = Jdal.open(conn, true, Map.of())) {
        ds.deleteLayer(name);
      }
    }
  }

  @Test
  void textAndUuidKeysAreIds() {
    try (Dataset ds = Jdal.open(conn, true, Map.of())) {
      ds.executeSql("DROP TABLE IF EXISTS jdal_it_text, jdal_it_uuid", "PostgreSQL");
      ds.executeSql("CREATE TABLE jdal_it_text (lokalid text PRIMARY KEY, n int)", "PostgreSQL");
      ds.executeSql(
          "INSERT INTO jdal_it_text VALUES ('c', 3), ('a', 1), ('B', 2), ('d/e f', 4)",
          "PostgreSQL");
      ds.executeSql("CREATE TABLE jdal_it_uuid (id uuid PRIMARY KEY, n int)", "PostgreSQL");
      ds.executeSql(
          "INSERT INTO jdal_it_uuid VALUES ('0000009f-3c5a-426b-b280-08bff5220b02', 1)",
          "PostgreSQL");
    }
    try (Dataset ds = Jdal.open(conn)) {
      Layer text = ds.requireLayer("jdal_it_text");
      assertEquals(Optional.of("lokalid"), text.idField());
      assertEquals(1, text.featureByValue("lokalid", "a").orElseThrow().get(1));
      assertEquals(4, text.featureByValue("lokalid", "d/e f").orElseThrow().get(1));
      assertTrue(text.featureByValue("lokalid", "A").isEmpty(), "case matters for an id");
      assertEquals("B", text.featureByValue("n", "2").orElseThrow().get(0));
      assertTrue(text.featureByValue("n", "two").isEmpty());
      // pages come in the order of the key
      var ids = new ArrayList<Object>();
      for (int offset = 0; offset < 4; offset++) {
        try (var page = text.features(Query.ALL.withLimit(1), offset)) {
          page.forEach(f -> ids.add(f.get(0)));
        }
      }
      try (var all = text.features(Query.ALL.withLimit(4))) {
        assertEquals(all.map(f -> f.get(0)).toList(), ids);
      }

      Layer uuid = ds.requireLayer("jdal_it_uuid");
      assertEquals(Optional.of("id"), uuid.idField());
      String id = "0000009f-3c5a-426b-b280-08bff5220b02";
      assertTrue(uuid.featureByValue("id", id).isPresent());
      assertTrue(uuid.featureByValue("id", id.toUpperCase()).isEmpty());
      assertTrue(uuid.featureByValue("id", "1").isEmpty());
      assertTrue(uuid.featureByValue("id", "nonsense").isEmpty());
    } finally {
      try (Dataset ds = Jdal.open(conn, true, Map.of())) {
        ds.executeSql("DROP TABLE IF EXISTS jdal_it_text, jdal_it_uuid", "PostgreSQL");
      }
    }
  }

  @Test
  void anIntegerKeyIsAFieldOnlyOnRequest() {
    try (Dataset ds = Jdal.open(conn, true, Map.of())) {
      ds.executeSql("DROP TABLE IF EXISTS jdal_it_int", "PostgreSQL");
      ds.executeSql("CREATE TABLE jdal_it_int (bronnnr int PRIMARY KEY, n int)", "PostgreSQL");
      ds.executeSql("INSERT INTO jdal_it_int VALUES (7, 1), (9, 2)", "PostgreSQL");
    }
    try {
      try (Dataset ds = Jdal.open(conn)) {
        Layer l = ds.requireLayer("jdal_it_int");
        assertEquals(List.of("n"), l.type().fields().stream().map(FieldDefn::name).toList());
        assertEquals(9, l.feature(9).orElseThrow().fid());
      }
      try (Dataset ds = Jdal.open(conn, false, Map.of("FID_AS_FIELD", "YES"))) {
        Layer l = ds.requireLayer("jdal_it_int");
        assertEquals(
            List.of("bronnnr", "n"), l.type().fields().stream().map(FieldDefn::name).toList());
        var f = l.feature(9).orElseThrow();
        assertEquals(9, f.fid());
        assertEquals(9, ((Number) f.get("bronnnr")).intValue());
        assertEquals(2, ((Number) f.get("n")).intValue());
      }
    } finally {
      try (Dataset ds = Jdal.open(conn, true, Map.of())) {
        ds.executeSql("DROP TABLE IF EXISTS jdal_it_int", "PostgreSQL");
      }
    }
  }

  @Test
  void valuesAreMatchedExactly() {
    try (Dataset ds = Jdal.open(conn, true, Map.of())) {
      ds.executeSql("DROP TABLE IF EXISTS jdal_it_values", "PostgreSQL");
      ds.executeSql(
          "CREATE TABLE jdal_it_values (lokalid text PRIMARY KEY, fk text, u uuid, n int)",
          "PostgreSQL");
      ds.executeSql(
          "INSERT INTO jdal_it_values VALUES"
              + " ('d', 'A', '0000009f-3c5a-426b-b280-08bff5220b02', 1), ('b', 'A', NULL, 2),"
              + " ('c', 'a', NULL, 3), ('a', 'A', NULL, 4), ('e', 'it''s \\', NULL, 5)",
          "PostgreSQL");
    }
    try (Dataset ds = Jdal.open(conn)) {
      Layer l = ds.requireLayer("jdal_it_values");
      Query a = Query.ALL.withValues(Map.of("fk", "A"));
      assertEquals(List.of("a", "b", "d"), keys(l.features(a.withLimit(10))));
      assertEquals(List.of("b"), keys(l.features(a.withLimit(1), 1)));
      assertEquals(3, l.count(a));
      assertEquals(1, l.count(Query.ALL.withValues(Map.of("fk", "a"))));
      assertEquals(1, l.count(Query.ALL.withValues(Map.of("fk", "it's \\"))));
      String u = "0000009f-3c5a-426b-b280-08bff5220b02";
      assertEquals(1, l.count(Query.ALL.withValues(Map.of("u", u))));
      assertEquals(0, l.count(Query.ALL.withValues(Map.of("u", u.toUpperCase()))));
      assertEquals(0, l.count(Query.ALL.withValues(Map.of("u", "nonsense"))));
      // any of several values
      assertEquals(1, l.count(Query.ALL.withAnyOf(Map.of("u", List.of(u, "nonsense")))));
      assertEquals(
          1, l.count(Query.ALL.withAnyOf(Map.of("u", List.of(u, java.util.UUID.randomUUID() + "")))));
      assertEquals(0, l.count(Query.ALL.withAnyOf(Map.of("u", List.<String>of()))));
      assertEquals(0, l.count(Query.ALL.withAnyOf(Map.of("fk", List.<String>of()))));
      var many = new ArrayList<String>(List.of("A", "a"));
      for (int i = 0; i < 5000; i++) many.add("none " + i);
      assertEquals(
          l.count(Query.ALL.withValues(Map.of("fk", "A")))
              + l.count(Query.ALL.withValues(Map.of("fk", "a"))),
          l.count(Query.ALL.withAnyOf(Map.of("fk", many))));
      // together with other conditions, which the database only preselects with
      assertEquals(2, l.count(a.withWhere("n > 1")));
      assertEquals(
          List.of("b"), keys(l.features(a.withFilter(a.filter().and(f -> ((Number) f.get(3)).intValue() == 2)))));
      assertEquals(3, l.count(Query.sql("fk = 'a' AND n < 4")));
    } finally {
      try (Dataset ds = Jdal.open(conn, true, Map.of())) {
        ds.executeSql("DROP TABLE IF EXISTS jdal_it_values", "PostgreSQL");
      }
    }
  }

  private static List<Object> keys(java.util.stream.Stream<Feature> features) {
    try (features) {
      return features.map(f -> f.get(0)).toList();
    }
  }

  @Test
  void boxesAndShapesAreCountedAndSkippedByTheDatabase() {
    String name = "jdal_it_boxes";
    try (Dataset ds = Jdal.open(conn, true, Map.of())) {
      ds.executeSql("DROP TABLE IF EXISTS " + name, "PostgreSQL");
      ds.executeSql(
          "CREATE TABLE " + name + " (lokalid text PRIMARY KEY, kind text,"
              + " geom geometry(Geometry, 25833))",
          "PostgreSQL");
      // points at x = 1..5, a triangle whose envelope reaches a box that it misses, no geometry
      ds.executeSql(
          "INSERT INTO " + name + " SELECT 'p' || i, 'point', ST_SetSRID(ST_MakePoint(i, 0), 25833)"
              + " FROM generate_series(1, 5) i",
          "PostgreSQL");
      ds.executeSql(
          "INSERT INTO " + name + " VALUES ('t', 'area',"
              + " ST_GeomFromText('POLYGON ((0 10, 10 10, 10 20, 0 10))', 25833)),"
              + " ('x', 'point', NULL)",
          "PostgreSQL");
    }
    try (Dataset ds = Jdal.open(conn)) {
      Layer l = ds.requireLayer(name);
      Query box = Query.bbox(new Envelope(2, -1, 4, 1));
      assertEquals(3, l.count(box));
      assertEquals(List.of("p3", "p4"), keys(l.features(box.withLimit(2), 1)));
      assertEquals(2, l.count(Query.bbox(new Envelope(4, 0, 100, 0))), "edges count");
      // a point just outside, closer than the rounding of the index
      assertEquals(0, l.count(Query.bbox(new Envelope(5.0000001, -1, 6, 1))));
      assertEquals(1, l.count(Query.bbox(new Envelope(0, 15, 2, 20))), "by its envelope");
      Query shape =
          Query.spatial(
              SpatialOp.INTERSECTS, Wkt.read("POLYGON ((0 15, 2 15, 2 20, 0 20, 0 15))"));
      assertEquals(0, l.count(shape), "by its shape");
      assertEquals(3, l.count(box.withValues(Map.of("kind", "point"))));
      assertEquals(0, l.count(box.withValues(Map.of("kind", "area"))));
      assertEquals(2, l.count(box.withWhere("lokalid <> 'p3'")));
    } finally {
      try (Dataset ds = Jdal.open(conn, true, Map.of())) {
        ds.executeSql("DROP TABLE IF EXISTS " + name, "PostgreSQL");
      }
    }
  }

  @Test
  void aGeometryColumnCanBeChosen() {
    String name = "jdal_it_two";
    try (Dataset ds = Jdal.open(conn, true, Map.of())) {
      ds.executeSql("DROP TABLE IF EXISTS " + name, "PostgreSQL");
      ds.executeSql(
          "CREATE TABLE " + name + " (lokalid text PRIMARY KEY, forlop geometry(LineString, 25833),"
              + " posisjon geometry(Point, 25833))",
          "PostgreSQL");
      ds.executeSql(
          "INSERT INTO " + name + " VALUES ('a', ST_GeomFromText('LINESTRING (0 0, 1 1)', 25833),"
              + " ST_SetSRID(ST_MakePoint(5, 5), 25833))",
          "PostgreSQL");
    }
    try (Dataset ds = Jdal.open(conn)) {
      Layer first = ds.requireLayer(name);
      assertEquals("forlop", first.type().geomFields().getFirst().name());
      Layer chosen = first.withGeometry("POSISJON");
      assertEquals(GeometryType.POINT, chosen.type().geomFields().getFirst().type());
      assertEquals(Optional.of("lokalid"), chosen.idField());
      assertEquals(1, chosen.count(Query.bbox(new Envelope(4, 4, 6, 6))));
      assertEquals(0, first.count(Query.bbox(new Envelope(4, 4, 6, 6))));
      assertEquals(
          "POINT (5 5)",
          chosen.featureByValue("lokalid", "a").orElseThrow().geometry().toWkt());
      assertThrows(JdalException.class, () -> first.withGeometry("nope"));
    } finally {
      try (Dataset ds = Jdal.open(conn, true, Map.of())) {
        ds.executeSql("DROP TABLE IF EXISTS " + name, "PostgreSQL");
      }
    }
  }

  @Test
  void preselectionDoesNotChangeTheResult() {
    String name = "jdal_it_filter";
    FeatureType t =
        FeatureType.of(
            name,
            GeometryType.NONE,
            null,
            List.of(
                FieldDefn.of("s", FieldType.STRING),
                FieldDefn.of("i", FieldType.INTEGER),
                FieldDefn.of("r", FieldType.REAL),
                FieldDefn.of("d", FieldType.DATE),
                FieldDefn.of("ts", FieldType.DATETIME),
                FieldDefn.of("u", FieldType.STRING, FieldSubType.UUID)));
    List<String> texts =
        java.util.Arrays.asList(
            "Oslo", "oslo", "Ørsta", "ØRSTA", "a_b", "axb", "50%", "it's", "10:00:00+00", "x:12",
            "x:12+00", "b", "a\\b", null);
    try (Dataset ds = Jdal.open(conn, true, Map.of())) {
      Layer l = ds.createLayer(t, Map.of("OVERWRITE", "YES"));
      for (int k = 0; k < texts.size(); k++) {
        var f = Feature.builder(l.type()).set("s", texts.get(k));
        if (k % 5 != 4) {
          f.set("i", k % 5).set("r", k / 2.0).set("d", "2020-01-0" + (1 + k % 5));
          f.set("ts", "2020-01-0" + (1 + k % 5) + "T23:30:00Z");
          f.set("u", "123e4567-e89b-12d3-a456-42661417400" + k % 5);
        }
        l.insert(f.build());
      }
    }
    try (Dataset ds = Jdal.open(conn)) {
      Layer l = ds.requireLayer(name);
      for (String where :
          List.of(
              "s = 'oslo'", "s = 'ørsta'", "s IN ('OSLO', 'Ørsta', NULL)", "s <> 'oslo'",
              "s LIKE 'Os%'", "s LIKE 'a_b'", "s LIKE 'a\\b'", "s ILIKE 'os%'",
              "s = '10:00:00+00'", "s = 'x:12'", "s = 'it''s'", "s IS NOT NULL",
              "NOT (s = 'oslo')", "i = 2", "i <> 2", "i BETWEEN 1 AND 3", "i IN (1, 3)",
              "r >= 1.5", "r = 2", "FID IN (1, 4)", "i = 1 OR s = 'oslo'", "d = '2020-01-02'",
              "d > '2020-01-02'", "ts >= '2020-01-02 23:30:00'", "ts < '2020-01-03'",
              "ts BETWEEN '2020-01-02' AND '2020-01-03'",
              "u = '123E4567-E89B-12D3-A456-426614174001'", "u = 'not a uuid'",
              "u IN ('123e4567-e89b-12d3-a456-426614174002')")) {
        var exact = SqlEngine.require().compileFilter(l.type(), where);
        List<Long> expected;
        try (var all = l.features()) {
          expected = all.filter(exact).map(Feature::fid).toList();
        }
        // a filter the database refused would give the same result, but also a warning
        List<String> warnings =
            Diagnostics.capture(
                () -> {
                  try (var some = l.features(Query.sql(where))) {
                    assertEquals(expected, some.map(Feature::fid).toList(), where);
                  }
                });
        assertEquals(List.of(), warnings, where);
      }
    } finally {
      try (Dataset ds = Jdal.open(conn, true, Map.of())) {
        ds.deleteLayer(name);
      }
    }
  }

  @Test
  void roundTrip() {
    FeatureType t =
        new FeatureType(
            "jdal_it_things",
            List.of(
                FieldDefn.of("i", FieldType.INTEGER),
                FieldDefn.of("l", FieldType.INTEGER64),
                FieldDefn.of("r", FieldType.REAL),
                FieldDefn.of("s", FieldType.STRING),
                FieldDefn.of("flag", FieldType.INTEGER, FieldSubType.BOOLEAN),
                FieldDefn.of("d", FieldType.DATE),
                FieldDefn.of("ts", FieldType.DATETIME),
                FieldDefn.of("il", FieldType.INTEGER_LIST),
                FieldDefn.of("j", FieldType.STRING, FieldSubType.JSON)),
            List.of(
                new GeomFieldDefn(
                    "geom", GeometryType.UNKNOWN, Dimension.XYZ, SpatialReference.WGS84, true)));
    try (Dataset ds = Jdal.open(conn, true, Map.of())) {
      Layer l = ds.createLayer(t, Map.of("OVERWRITE", "YES"));
      l.insert(
          Feature.builder(l.type())
              .set("i", 1)
              .set("l", 1L << 40)
              .set("r", 0.1)
              .set("s", "ærlig")
              .set("flag", 1)
              .set("d", "2024-02-29")
              .set("ts", "2024-02-29T12:30:45Z")
              .set("il", List.of(1, 2, 3))
              .set("j", "{\"a\": 1}")
              .geometry(Wkt.read("POINT Z (1 2 3)"))
              .build());
      l.insert(
          Feature.builder(l.type()).geometry(Wkt.read("LINESTRING Z (10 10 0,20 20 0)")).build());
    }
    try (Dataset ds = Jdal.open(conn)) {
      Layer l = ds.requireLayer("jdal_it_things");
      assertEquals(2, l.count());
      assertEquals(4326, l.type().srs().epsg());
      Feature f = l.features().findFirst().orElseThrow();
      assertEquals(1, f.get("i"));
      assertEquals(1L << 40, f.get("l"));
      assertEquals("ærlig", f.get("s"));
      assertEquals(1, f.get("flag"));
      assertEquals(List.of(1, 2, 3), f.get("il"));
      assertEquals(Wkt.read("POINT Z (1 2 3)"), f.geometry());
      assertEquals(1, l.count(Query.bbox(new Envelope(0, 0, 5, 5))));
      // exact tests in the database: the line's envelope overlaps this triangle's, the line does
      // not
      Geometry above = Wkt.read("POLYGON ((10 20, 14 20, 10 16, 10 20))");
      assertEquals(0, l.count(Query.spatial(SpatialOp.INTERSECTS, above)));
      assertEquals(2, l.count(Query.spatial(SpatialOp.DISJOINT, above)));
      assertEquals(
          1,
          l.count(
              Query.spatial(SpatialOp.WITHIN, Wkt.read("POLYGON ((0 0, 5 0, 5 5, 0 5, 0 0))"))));
      assertEquals(
          1,
          l.count(
              Query.spatial(
                      SpatialOp.INTERSECTS,
                      Wkt.read("POLYGON ((15 15, 25 15, 25 25, 15 25, 15 15))"))
                  .withLimit(5)));
      assertEquals(new Envelope(1, 2, 20, 20), l.extent().orElseThrow());
      Layer r = ds.executeSql("SELECT i, geom FROM jdal_it_things WHERE i = 1");
      assertEquals(Wkt.read("POINT Z (1 2 3)"), r.features().findFirst().orElseThrow().geometry());
      ds.deleteLayer("jdal_it_things");
    }
  }
}
