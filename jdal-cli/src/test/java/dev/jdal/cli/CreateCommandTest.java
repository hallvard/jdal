package dev.jdal.cli;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.Dataset;
import dev.jdal.core.Diagnostics;
import dev.jdal.core.Jdal;
import dev.jdal.core.Layer;
import dev.jdal.core.Query;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldType;
import dev.jdal.geom.GeometryType;
import dev.jdal.geom.Point;
import dev.jdal.srs.SpatialReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.aesh.command.CommandResult;
import org.aesh.AeshRuntimeRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@code jdal create} makes layers from a schema, {@code convert --append} fills them. */
class CreateCommandTest {

  @TempDir Path dir;

  private static final String SCHEMA =
      """
      {"codelists": {"Medium": {"M": "Mineral soil", "O": "Organic soil"}},
       "layers": {"samples": {
         "description": "Soil samples", "id": "sample_id",
         "geometry": {"type": "Point", "crs": "EPSG:4326"},
         "fields": {
           "name": {"type": "String", "required": true, "description": "Name of the sample"},
           "pop": "Integer",
           "medium": {"type": "String", "codelist": "Medium", "title": "Medium"},
           "extra": "Real"}},
         "notes": {"fields": {"text": "String"}}}}
      """;

  private static int run(String... args) {
    CommandResult r = AeshRuntimeRunner.builder().command(JdalCommand.class).args(args).execute();
    return r.getExitCode();
  }

  private String schema(String text) throws Exception {
    return Files.writeString(dir.resolve("schema.json"), text).toString();
  }

  private String create() throws Exception {
    String out = dir.resolve("out.gpkg").toString();
    assertEquals(0, run("create", schema(SCHEMA), out));
    return out;
  }

  @Test
  void createsTypedLayersWithWhatTheSchemaSays() throws Exception {
    String out = create();
    try (Dataset ds = Jdal.open(out)) {
      Layer samples = ds.requireLayer("samples");
      assertEquals(GeometryType.POINT, samples.type().geometryType());
      assertEquals(4326, samples.type().srs().epsg());
      assertEquals(
          List.of("name", "pop", "medium", "extra"),
          samples.type().fields().stream().map(FieldDefn::name).toList());
      assertFalse(samples.type().fields().get(0).nullable());
      assertTrue(samples.type().fields().get(1).nullable());
      assertEquals(FieldType.REAL, samples.type().fields().get(3).type());
      assertEquals(Map.of("M", "Mineral soil", "O", "Organic soil"),
          samples.type().fields().get(2).domain().codes());
      assertEquals(0, samples.count());
      // a layer with no geometry is a table of values
      assertTrue(ds.requireLayer("notes").type().geomFields().isEmpty());
    }
    try (var c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + out);
        var st = c.createStatement()) {
      var rs = st.executeQuery("SELECT description FROM gpkg_contents WHERE table_name = 'samples'");
      assertTrue(rs.next());
      assertEquals("Soil samples", rs.getString(1));
      rs = st.executeQuery(
          "SELECT title, description FROM gpkg_data_columns WHERE table_name = 'samples'"
              + " AND column_name = 'name'");
      assertTrue(rs.next());
      assertEquals("Name of the sample", rs.getString(2));
      rs = st.executeQuery("SELECT name FROM pragma_table_info('samples') WHERE pk = 1");
      assertTrue(rs.next());
      assertEquals("sample_id", rs.getString(1));
      rs = st.executeQuery("SELECT count(*) FROM sqlite_master WHERE name = 'rtree_samples_geom'");
      assertTrue(rs.next());
      assertEquals(1, rs.getInt(1));
    }
  }

  private String cities() {
    String path = dir.resolve("cities.gpkg").toString();
    FeatureType type =
        FeatureType.of(
            "cities",
            GeometryType.POINT,
            SpatialReference.fromEpsg(4326),
            List.of(
                FieldDefn.of("pop", FieldType.INTEGER),
                FieldDefn.of("name", FieldType.STRING),
                FieldDefn.of("country", FieldType.STRING)));
    try (Dataset ds = Jdal.create("GPKG", path, Map.of())) {
      Layer layer = ds.createLayer(type, Map.of());
      for (var c : List.of("Bergen", "Oslo")) {
        layer.insert(
            Feature.builder(layer.type())
                .set("name", c)
                .set("pop", c.length())
                .set("country", "NO")
                .geometry(Point.xy(5, 60))
                .build());
      }
    }
    return path;
  }

  @Test
  void appendFillsAnExistingLayerByFieldName() throws Exception {
    String out = create();
    String source = cities();
    var warnings =
        Diagnostics.capture(
            () -> {
              assertEquals(0, run("convert", "--append", "--nln", "samples", source, out));
              assertEquals(0, run("convert", "--append", "--nln", "samples", source, out));
            });
    try (Dataset ds = Jdal.open(out)) {
      Layer samples = ds.requireLayer("samples");
      assertEquals(4, samples.count());
      Feature f = samples.features(Query.ALL).findFirst().orElseThrow();
      // the fields by name, not by position; those the source lacks are empty
      assertEquals("Bergen", f.get("name"));
      assertEquals(6, f.get("pop"));
      assertNull(f.get("extra"));
      assertNotNull(f.geometry());
      // the keys are the layer's own, not the source's
      assertEquals(List.of(1L, 2L, 3L, 4L),
          samples.features(Query.ALL).map(Feature::fid).toList());
    }
    assertTrue(warnings.stream().anyMatch(w -> w.contains("Field 'country'")), warnings.toString());
  }

  @Test
  void aRequiredFieldIsEnforced() throws Exception {
    String out = create();
    var layer = Jdal.open(out, true, Map.of());
    try (layer) {
      var samples = layer.requireLayer("samples");
      assertThrows(
          RuntimeException.class,
          () -> samples.insert(Feature.builder(samples.type()).set("pop", 1).geometry(Point.xy(1, 1)).build()));
    }
  }

  @Test
  void wrongSchemasAreErrors() throws Exception {
    String out = dir.resolve("bad.gpkg").toString();
    String[][] bad = {
      {"{\"layers\": {\"a\": {\"fields\": {\"x\": \"Number\"}}}}", "unknown type 'Number'"},
      {"{\"layers\": {\"a\": {\"fields\": {\"x\": {\"type\": \"String\", \"codelist\": \"L\"}}}}}", "no codelist 'L'"},
      {"{\"layers\": {\"a\": {\"geometry\": {\"type\": \"Blob\"}, \"fields\": {}}}}", "Unknown geometry type"},
      {"{\"layers\": {\"a\": {\"fields\": {\"x\": \"String\", \"X\": \"String\"}}}}", "has the field 'X' twice"},
      {"{\"layers\": {}}", "no layers"},
      {"{\"layers\": {\"a\": {\"fields\": {\"x\": {\"type\": \"String\", \"required\": 1}}}}}", "must be true or false"},
    };
    for (String[] b : bad) {
      var e = assertThrows(RuntimeException.class, () -> dev.jdal.mapping.Schema.parse(b[0]), b[0]);
      assertTrue(e.getMessage().contains(b[1]), b[0] + ": " + e.getMessage());
    }
    assertNotEquals(0, run("create", schema("{\"layers\": {}}"), out));
    assertFalse(Files.exists(Path.of(out)));
  }
}
