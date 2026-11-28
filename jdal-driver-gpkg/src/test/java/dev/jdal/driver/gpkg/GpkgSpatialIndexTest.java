package dev.jdal.driver.gpkg;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.*;
import dev.jdal.testkit.Autotest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GpkgSpatialIndexTest {

  @TempDir Path dir;

  private static final FeatureType TYPE =
      FeatureType.of(
          "t", GeometryType.UNKNOWN, null, List.of(FieldDefn.of("n", FieldType.INTEGER)));

  /** Points on a grid, two lines, an empty and a missing geometry. */
  private String create(Map<String, String> options) {
    String path = dir.resolve("s" + options.size() + ".gpkg").toString();
    try (Dataset ds = Jdal.create("GPKG", path, Map.of())) {
      Layer l = ds.createLayer(TYPE, options);
      int n = 0;
      for (int x = 0; x < 5; x++) {
        for (int y = 0; y < 5; y++) add(l, n++, Point.xy(x, y));
      }
      add(l, n++, Wkt.read("LINESTRING (-10 2, 10 2)"));
      add(l, n++, Wkt.read("LINESTRING (0.1 0.1, 0.1 8)"));
      add(l, n++, Wkt.read("POINT EMPTY"));
      add(l, n, null);
    }
    return path;
  }

  private static void add(Layer l, int n, Geometry g) {
    l.insert(Feature.builder(l.type()).set("n", n).geometry(g).build());
  }

  private static List<Long> ids(Stream<Feature> features) {
    try (features) {
      return features.map(Feature::fid).toList();
    }
  }

  /** The ids in the index; also checks the index's own consistency. */
  private static List<Long> indexed(String path, String table) throws SQLException {
    try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + path);
        var s = c.createStatement()) {
      try (var rs = s.executeQuery("SELECT rtreecheck('rtree_" + table + "_geom')")) {
        assertEquals("ok", rs.getString(1));
      }
      List<Long> out = new ArrayList<>();
      try (var rs = s.executeQuery("SELECT id FROM rtree_" + table + "_geom ORDER BY id")) {
        while (rs.next()) out.add(rs.getLong(1));
      }
      return out;
    }
  }

  private static int count(String path, String sql) throws SQLException {
    try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + path);
        var s = c.createStatement();
        var rs = s.executeQuery(sql)) {
      return rs.getInt(1);
    }
  }

  @Test
  void newLayersAreIndexedAndTheIndexFollowsEdits() throws Exception {
    String path = create(Map.of());
    assertEquals(27, indexed(path, "t").size()); // not the empty and the missing geometry
    assertEquals(
        1, count(path, "SELECT COUNT(*) FROM gpkg_extensions WHERE table_name = 't'"));
    assertEquals(7, count(path, "SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger'"));

    try (Dataset ds = Jdal.open(path, true, Map.of())) {
      Layer l = ds.requireLayer("t");
      Feature first = l.feature(1).orElseThrow();
      l.update(first.withGeometry(Point.xy(100, 100)));
      l.update(l.feature(2).orElseThrow().withGeometry(null));
      l.update(l.feature(28).orElseThrow().withGeometry(Point.xy(101, 101))); // was empty
      l.delete(3);
      add(l, 99, Point.xy(102, 102));
      l.sync();
      assertEquals(List.of(1L, 28L, 30L), ids(l.features(Query.bbox(new Envelope(99, 99, 103, 103)))));
    }
    List<Long> index = indexed(path, "t");
    assertFalse(index.contains(2L));
    assertFalse(index.contains(3L));
    assertTrue(index.containsAll(List.of(1L, 28L, 30L)));

    try (Dataset ds = Jdal.open(path, true, Map.of())) {
      ds.deleteLayer("t");
    }
    assertEquals(0, count(path, "SELECT COUNT(*) FROM sqlite_master WHERE name LIKE 'rtree%'"));
    assertEquals(0, count(path, "SELECT COUNT(*) FROM gpkg_extensions"));
  }

  @Test
  void theIndexCanBeLeftOut() throws Exception {
    String path = create(Map.of("SPATIAL_INDEX", "NO"));
    assertEquals(0, count(path, "SELECT COUNT(*) FROM sqlite_master WHERE name LIKE 'rtree%'"));
  }

  @Test
  void queriesGiveTheSameWithAndWithoutTheIndex() {
    String with = create(Map.of()), without = create(Map.of("SPATIAL_INDEX", "NO"));
    Geometry triangle = Wkt.read("POLYGON ((3 0, 6 0, 6 3, 3 0))");
    List<Query> queries =
        List.of(
            Query.bbox(new Envelope(1, 1, 3, 3)),
            Query.bbox(new Envelope(4, 4, 4, 4)),
            Query.bbox(new Envelope(20, 20, 30, 30)),
            Query.spatial(SpatialOp.INTERSECTS, triangle),
            // line 26 reaches both boxes, but not the place where they would overlap
            Query.bbox(new Envelope(-9, 1, -8, 3))
                .withSpatial(Query.spatial(SpatialOp.INTERSECTS, triangle).spatial()),
            Query.bbox(new Envelope(0, 0, 2, 2)).withWhere("n > 3").withLimit(2));
    try (Dataset a = Jdal.open(with);
        Dataset b = Jdal.open(without)) {
      Layer indexed = a.requireLayer("t"), scanned = b.requireLayer("t");
      for (Query query : queries) {
        assertEquals(ids(scanned.features(query)), ids(indexed.features(query)), query.toString());
      }
    }
  }

  @Test
  void rowsOutsideTheBoxAreNotRead() throws Exception {
    String path = create(Map.of());
    try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + path);
        var s = c.createStatement()) {
      GpkgSpatialIndex.register(c);
      // not a geometry, so reading this row fails; the index keeps its old entry
      s.execute("UPDATE t SET geom = x'00' WHERE fid = 25");
    }
    try (Dataset ds = Jdal.open(path)) {
      Layer l = ds.requireLayer("t");
      assertThrows(JdalException.class, () -> ids(l.features()));
      assertEquals(3, l.count(Query.bbox(new Envelope(0, 0, 1, 0.5))));
    }
  }

  /** Files from GDAL have triggers that call functions which the writer must provide. */
  @Test
  void canWriteToAFileThatGdalIndexed() throws Exception {
    Path source = Autotest.data("ogr/data/gpkg/2d_envelope.gpkg");
    Assumptions.assumeTrue(Files.exists(source));
    Path copy = Files.copy(source, dir.resolve("gdal.gpkg"));
    String path = copy.toString();
    long added;
    try (Dataset ds = Jdal.open(path, true, Map.of())) {
      Layer l = ds.requireLayer("foo");
      Feature f = l.features().findFirst().orElseThrow();
      added = l.insert(new Feature(l.type(), Feature.NO_FID, f.values(), f.geometries())).fid();
      l.update(f.withGeometry(Wkt.read("LINESTRING (500 500, 600 600)")));
      l.sync();
      assertEquals(1, l.count(Query.bbox(new Envelope(550, 550, 560, 560))));
    }
    assertTrue(indexed(path, "foo").contains(added));
  }
}
