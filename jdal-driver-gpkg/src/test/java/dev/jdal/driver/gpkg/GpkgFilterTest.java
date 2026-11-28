package dev.jdal.driver.gpkg;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.*;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** SQLite preselects rows for attribute filters; the result must be that of OGR SQL alone. */
class GpkgFilterTest {

  static final List<String> FILTERS =
      List.of(
          "s = 'oslo'",
          "'OSLO' = s",
          "s = 'ørsta'",
          "s <> 'oslo'",
          "s IN ('OSLO', 'Ørsta', NULL)",
          "s NOT IN ('oslo')",
          "s LIKE 'Os%'",
          "s LIKE 'a_b'",
          "s LIKE '50\\%'",
          "s LIKE 'a!_b' ESCAPE '!'",
          "s ILIKE 'os%'",
          "s = '10:00:00+00'",
          "s = 'x:12'",
          "s = 'it''s'",
          "s > 'b'",
          "s IS NULL",
          "s IS NOT NULL",
          "NOT (s = 'oslo')",
          "NOT (i > 1 AND s = 'oslo')",
          "i = 2",
          "i = 2.0",
          "i = '2'",
          "i <> 2",
          "i > -1",
          "2 < i",
          "i BETWEEN 1 AND 3",
          "i IN (1, 3)",
          "r >= 1.5",
          "r = 2",
          "FID = 2",
          "fid IN (1, 4)",
          "i = 1 OR s = 'oslo'",
          "i = 1 OR i + 1 = 3",
          "i >= 1 AND i + 1 = 3",
          "d = '2020-01-02'",
          "ts >= '2020-01-02 12:00:00'",
          "ts < '2020-01-03'");

  @TempDir Path dir;

  private String create() {
    String path = dir.resolve("f.gpkg").toString();
    FeatureType type =
        FeatureType.of(
            "t",
            GeometryType.POINT,
            null,
            List.of(
                FieldDefn.of("s", FieldType.STRING),
                FieldDefn.of("i", FieldType.INTEGER),
                FieldDefn.of("r", FieldType.REAL),
                FieldDefn.of("d", FieldType.DATE),
                FieldDefn.of("ts", FieldType.DATETIME)));
    List<String> texts =
        Arrays.asList(
            "Oslo", "oslo", "Ørsta", "ØRSTA", "a_b", "axb", "50%", "it's", "10:00:00+00", "x:12",
            "x:12+00", "b", null);
    try (Dataset ds = Jdal.create("GPKG", path, Map.of())) {
      Layer l = ds.createLayer(type, Map.of());
      for (int k = 0; k < texts.size(); k++) {
        var f = Feature.builder(l.type()).set("s", texts.get(k)).geometry(Point.xy(k, k));
        if (k % 5 != 4) {
          f.set("i", k % 5).set("r", k / 2.0).set("d", "2020-01-0" + (1 + k % 5));
          f.set("ts", "2020-01-0" + (1 + k % 5) + "T12:00:00Z");
        }
        l.insert(f.build());
      }
    }
    return path;
  }

  private static List<Long> ids(Stream<Feature> features) {
    try (features) {
      return features.map(Feature::fid).toList();
    }
  }

  @Test
  void preselectionDoesNotChangeTheResult() {
    try (Dataset ds = Jdal.open(create())) {
      Layer l = ds.requireLayer("t");
      int selective = 0;
      for (String where : FILTERS) {
        Predicate<Feature> exact = SqlEngine.require().compileFilter(l.type(), where);
        List<Long> expected = ids(l.features().filter(exact));
        assertEquals(expected, ids(l.features(Query.sql(where))), where);
        if (!expected.isEmpty() && expected.size() < l.count()) selective++;
      }
      assertTrue(selective > 25, "the filters should tell the rows apart: " + selective);
    }
  }

  @Test
  void rowsThatTheDatabaseRejectsAreNotRead() throws Exception {
    String path = create();
    try (var c = DriverManager.getConnection("jdbc:sqlite:" + path);
        var s = c.createStatement()) {
      GpkgSpatialIndex.register(c); // for the triggers of the spatial index
      // a geometry that cannot be decoded, so reading this row fails
      s.execute("UPDATE t SET geom = x'00' WHERE s = 'b'");
    }
    try (Dataset ds = Jdal.open(path)) {
      Layer l = ds.requireLayer("t");
      assertThrows(JdalException.class, () -> ids(l.features()));
      assertEquals(2, l.count(Query.sql("s = 'oslo'")));
      assertEquals(1, l.count(Query.sql("FID = 1")));
      assertEquals(List.of(1L, 2L), ids(l.features(Query.sql("s LIKE 'Os%' OR s = 'OSLO'"))));
    }
  }
}
