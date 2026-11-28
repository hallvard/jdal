package dev.jdal.driver.gpkg;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.*;
import dev.jdal.srs.SpatialReference;
import dev.jdal.testkit.Autotest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What jdal writes must satisfy GDAL's GeoPackage validator, a Python script in GDAL's sources (see
 * CONSTRAINTS.md). Skipped without Python or the sources.
 */
class GpkgValidatorTest {

  @TempDir Path dir;

  private static final FieldDomain LIST =
      new FieldDomain("Kind", "the kinds", codes("a", "first", "b", null));

  private static java.util.Map<String, String> codes(String... pairs) {
    var out = new java.util.LinkedHashMap<String, String>();
    for (int i = 0; i < pairs.length; i += 2) out.put(pairs[i], pairs[i + 1]);
    return out;
  }

  private static final List<FieldDefn> FIELDS =
      List.of(
          FieldDefn.of("i", FieldType.INTEGER),
          FieldDefn.of("l", FieldType.INTEGER64),
          FieldDefn.of("flag", FieldType.INTEGER, FieldSubType.BOOLEAN),
          FieldDefn.of("small", FieldType.INTEGER, FieldSubType.INT16),
          FieldDefn.of("r", FieldType.REAL),
          FieldDefn.of("f", FieldType.REAL, FieldSubType.FLOAT32),
          FieldDefn.of("s", FieldType.STRING),
          FieldDefn.of("w", FieldType.STRING).withWidth(10, 0),
          FieldDefn.of("u", FieldType.STRING, FieldSubType.UUID),
          FieldDefn.of("j", FieldType.STRING, FieldSubType.JSON),
          FieldDefn.of("bin", FieldType.BINARY),
          FieldDefn.of("d", FieldType.DATE),
          FieldDefn.of("t", FieldType.TIME),
          FieldDefn.of("ts", FieldType.DATETIME),
          FieldDefn.of("il", FieldType.INTEGER_LIST),
          FieldDefn.of("sl", FieldType.STRING_LIST),
          FieldDefn.of("code", FieldType.STRING).withDomain(LIST),
          FieldDefn.of("jcode", FieldType.STRING, FieldSubType.JSON).withDomain(LIST));

  private static final List<String> GEOMETRIES =
      List.of(
          "POINT (1 2)",
          "LINESTRING (0 0, 1 1)",
          "POLYGON ((0 0, 1 0, 1 1, 0 0))",
          "MULTIPOINT ((1 2), (3 4))",
          "MULTILINESTRING ((0 0, 1 1), (2 2, 3 3))",
          "MULTIPOLYGON (((0 0, 1 0, 1 1, 0 0)))",
          "GEOMETRYCOLLECTION (POINT (1 2), LINESTRING (0 0, 1 1))",
          "POINT Z (1 2 3)");

  private static void add(Layer l, Geometry g) {
    var f =
        Feature.builder(l.type())
            .set("i", 1)
            .set("l", 1L << 40)
            .set("flag", 1)
            .set("small", 2)
            .set("r", 0.5)
            .set("f", 1.5)
            .set("s", "ærlig")
            .set("w", "abc")
            .set("u", "123e4567-e89b-12d3-a456-426614174000")
            .set("j", "{\"a\": 1}")
            .set("bin", new byte[] {1, 2})
            .set("d", "2020-01-02")
            .set("t", "12:00:00")
            .set("ts", "2020-01-02T12:00:00Z")
            .set("il", List.of(1, 2))
            .set("sl", List.of("a", "b"));
    if (!l.type().geomFields().isEmpty()) f.geometry(g);
    l.insert(f.build());
  }

  private String write() {
    String path = dir.resolve("all.gpkg").toString();
    try (Dataset ds = Jdal.create("GPKG", path, Map.of())) {
      List<Layer> layers = new ArrayList<>();
      int n = 0;
      for (String wkt : GEOMETRIES) {
        Geometry g = Wkt.read(wkt);
        Dimension dimension = wkt.contains(" Z ") ? Dimension.XYZ : Dimension.XY;
        var type =
            new FeatureType(
                "g" + n++,
                FIELDS,
                List.of(
                    new GeomFieldDefn(
                        "geom", g.type(), dimension, SpatialReference.fromEpsg(25833), true)));
        Layer l = ds.createLayer(type, Map.of());
        add(l, g);
        add(l, null);
        layers.add(l);
      }
      Layer any =
          ds.createLayer(
              FeatureType.of("any", GeometryType.UNKNOWN, null, FIELDS),
              Map.of("SPATIAL_INDEX", "NO"));
      add(any, Wkt.read("POINT (1 2)"));
      add(any, Wkt.read("POINT EMPTY"));
      Layer table = ds.createLayer(FeatureType.of("plain", FIELDS), Map.of());
      add(table, null);
    }
    // edits go through the triggers of the spatial index
    try (Dataset ds = Jdal.open(path, true, Map.of())) {
      Layer l = ds.requireLayer("g0");
      l.update(l.feature(1).orElseThrow().withGeometry(Point.xy(5, 6)));
      l.delete(2);
      add(l, Point.xy(7, 8));
    }
    return path;
  }

  @Test
  void codelistsAreStoredAsGdalDoes() throws Exception {
    String file = write();
    // another list of the same name is kept apart
    var other = new FieldDomain("Kind", null, codes("x", null));
    try (Dataset ds = Jdal.open(file, true, Map.of())) {
      ds.requireLayer("g0")
          .addField(FieldDefn.of("later", FieldType.STRING).withDomain(other));
    }
    try (Dataset ds = Jdal.open(file)) {
      var fields = ds.requireLayer("g0").type().fields();
      assertEquals(LIST, fields.get(16).domain());
      assertEquals(LIST, fields.get(17).domain());
      assertEquals(FieldSubType.JSON, fields.get(17).subType());
      assertEquals("Kind_2", fields.getLast().domain().name());
      assertEquals(other.codes(), fields.getLast().domain().codes());
    }
  }

  @Test
  void fieldTypesSurviveTheStandardsColumnTypes() throws Exception {
    String file = write();
    try (Dataset ds = Jdal.open(file, true, Map.of())) {
      Layer l = ds.requireLayer("g0");
      assertEquals(FieldSubType.JSON, l.type().fields().get(9).subType());
      assertEquals("{\"a\": 1}", l.feature(1).orElseThrow().get("j"));
      l.addField(FieldDefn.of("more", FieldType.STRING, FieldSubType.JSON));
      ds.deleteLayer("g1");
    }
    try (Dataset ds = Jdal.open(file)) {
      assertEquals(GeometryType.NONE, ds.requireLayer("plain").type().geometryType());
      assertEquals(1, ds.requireLayer("plain").count());
      assertEquals(FieldSubType.JSON, ds.requireLayer("g0").type().fields().getLast().subType());
    }
    try (var c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + file);
        var s = c.createStatement()) {
      try (var rs =
          s.executeQuery("SELECT COUNT(*) FROM gpkg_data_columns WHERE table_name = 'g1'")) {
        assertEquals(0, rs.getInt(1));
      }
      // columns declared JSON, as jdal wrote them before, are still read as such
      s.execute("CREATE TABLE old (fid INTEGER PRIMARY KEY, j JSON)");
      s.execute("INSERT INTO gpkg_contents (table_name, data_type) VALUES ('old', 'features')");
    }
    try (Dataset ds = Jdal.open(file)) {
      assertEquals(
          FieldSubType.JSON, ds.requireLayer("old").type().fields().getFirst().subType());
    }
  }

  @Test
  void gdalsValidatorAcceptsWhatIsWritten() throws Exception {
    Path script =
        Autotest.root()
            .resolveSibling("swig/python/gdal-utils/osgeo_utils/samples/validate_gpkg.py");
    Assumptions.assumeTrue(Files.exists(script), "missing " + script);
    String file = write();
    Path log = dir.resolve("validator.log");
    Process process;
    try {
      process =
          new ProcessBuilder("python3", "-I", script.toString(), file)
              .redirectErrorStream(true)
              .redirectOutput(log.toFile())
              .start();
    } catch (IOException e) {
      Assumptions.abort("no python3: " + e.getMessage());
      return;
    }
    assertTrue(process.waitFor(2, TimeUnit.MINUTES), "the validator did not finish");
    assertEquals(0, process.exitValue(), Files.readString(log, StandardCharsets.UTF_8));
  }
}
