package dev.jdal.driver.xlsx;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.Geometry;
import dev.jdal.geom.GeometryType;
import dev.jdal.geom.Wkt;
import dev.jdal.testkit.Autotest;
import dev.jdal.testkit.Port;
import dev.jdal.vsi.Vsi;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Writing workbooks: ports of the writing tests of autotest/ogr/ogr_xlsx.py, and what is ours. */
class XlsxWriteTest {

  private static String file() {
    return Autotest.vsimem() + ".xlsx";
  }

  private static FeatureType type(String name, FieldDefn... fields) {
    return FeatureType.of(name, List.of(fields));
  }

  /**
   * As GDAL does with a sheet that holds only text, {@code HEADERS=AUTO} cannot tell a header row
   * from data, so such sheets are read with {@code HEADERS=FORCE}.
   */
  private static Dataset openWithHeaders(String file) {
    return Jdal.open(file, false, Map.of("HEADERS", "FORCE"));
  }

  private static List<Feature> read(Layer l) {
    try (var s = l.features()) {
      return s.toList();
    }
  }

  private static String part(String file, String name) throws IOException {
    try (InputStream in = Vsi.global().newInputStream("/vsizip/{" + file + "}/" + name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  @Port("autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_8")
  @Test
  void moreThan26Columns() throws Exception {
    String f = file();
    FieldDefn[] fields = new FieldDefn[30];
    for (int i = 0; i < 30; i++) fields[i] = FieldDefn.of("Field" + (i + 1), FieldType.STRING);
    try (Dataset ds = Jdal.create("XLSX", f, Map.of())) {
      Layer l = ds.createLayer(type("foo", fields), Map.of());
      Feature.Builder b = Feature.builder(l.type());
      for (int i = 0; i < 30; i++) b.set("Field" + (i + 1), "val" + (i + 1));
      l.insert(b.build());
    }
    // GDAL keeps text in a table of shared strings (t="s"); ours is in the cell (t="inlineStr")
    assertTrue(part(f, "xl/worksheets/sheet1.xml").contains("<c r=\"AA1\" t=\"inlineStr\""));
    try (Dataset ds = openWithHeaders(f)) {
      Feature first = read(ds.layers().getFirst()).getFirst();
      assertEquals("val30", first.getString("Field30"));
      assertEquals("val27", first.getString("Field27"));
    }
  }

  @Port("autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_9")
  @Test
  void integer64() {
    String f = file();
    try (Dataset ds = Jdal.create("XLSX", f, Map.of())) {
      Layer l = ds.createLayer(type("foo", FieldDefn.of("Field1", FieldType.INTEGER64)), Map.of());
      for (long v : new long[] {1, 12345678901234L, 1}) {
        l.insert(Feature.builder(l.type()).set("Field1", v).build());
      }
    }
    try (Dataset ds = Jdal.open(f)) {
      Layer l = ds.layers().getFirst();
      assertEquals(FieldType.INTEGER64, l.type().fields().getFirst().type());
      assertEquals(12345678901234L, read(l).get(1).get("Field1"));
    }
  }

  @Port("autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_boolean")
  @Test
  void booleans() {
    String f = file();
    FieldDefn bool = FieldDefn.of("Field1", FieldType.INTEGER, FieldSubType.BOOLEAN);
    try (Dataset ds = Jdal.create("XLSX", f, Map.of())) {
      Layer l = ds.createLayer(type("foo", bool), Map.of());
      l.insert(Feature.builder(l.type()).set("Field1", 1).build());
    }
    try (Dataset ds = Jdal.open(f)) {
      Layer l = ds.layers().getFirst();
      assertEquals(FieldType.INTEGER, l.type().fields().getFirst().type());
      assertEquals(FieldSubType.BOOLEAN, l.type().fields().getFirst().subType());
      assertEquals(1, read(l).getFirst().get("Field1"));
    }
  }

  /** The creating half of ogr_xlsx.py::test_ogr_xlsx_write_sheet_without_row; the update half is not done. */
  @Port("autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_write_sheet_without_row")
  @Test
  void sheetsWithoutRows() {
    String f = file();
    try (Dataset ds = Jdal.create("XLSX", f, Map.of())) {
      ds.createLayer(type("L1", FieldDefn.of("foo", FieldType.STRING)), Map.of());
      ds.createLayer(type("L2", FieldDefn.of("bar", FieldType.STRING)), Map.of());
    }
    try (Dataset ds = openWithHeaders(f)) {
      assertEquals(2, ds.layers().size());
      assertEquals(0, ds.layers().get(0).count());
      assertEquals(0, ds.layers().get(1).count());
    }
  }

  @Test
  void everyFieldTypeComesBackAsItWentIn() {
    String f = file();
    FeatureType t =
        type(
            "all",
            FieldDefn.of("s", FieldType.STRING),
            FieldDefn.of("i", FieldType.INTEGER),
            FieldDefn.of("r", FieldType.REAL),
            FieldDefn.of("d", FieldType.DATE),
            FieldDefn.of("t", FieldType.TIME),
            FieldDefn.of("dt", FieldType.DATETIME));
    try (Dataset ds = Jdal.create("XLSX", f, Map.of())) {
      Layer l = ds.createLayer(t, Map.of());
      l.insert(
          Feature.builder(l.type())
              .set("s", "tekst med <tegn> & \"sitat\"\nog linjeskift æøå")
              .set("i", -7)
              .set("r", 0.1 + 0.2)
              .set("d", LocalDate.of(2026, 12, 20))
              .set("t", LocalTime.of(13, 45, 30))
              .set("dt", LocalDateTime.of(2026, 12, 20, 13, 45, 30))
              .build());
      l.insert(Feature.builder(l.type()).build()); // a row of nothing
    }
    try (Dataset ds = Jdal.open(f)) {
      Layer l = ds.layers().getFirst();
      assertEquals(
          List.of(
              FieldType.STRING, FieldType.INTEGER, FieldType.REAL, FieldType.DATE, FieldType.TIME, FieldType.DATETIME),
          l.type().fields().stream().map(FieldDefn::type).toList());
      List<Feature> fs = read(l);
      Feature a = fs.getFirst();
      assertEquals("tekst med <tegn> & \"sitat\"\nog linjeskift æøå", a.get("s"));
      assertEquals(-7, a.get("i"));
      assertEquals(0.1 + 0.2, (Double) a.get("r"), 1e-12);
      assertEquals(LocalDate.of(2026, 12, 20), a.get("d"));
      assertEquals(LocalTime.of(13, 45, 30), a.get("t"));
      assertEquals(LocalDateTime.of(2026, 12, 20, 13, 45, 30), a.get("dt"));
      assertEquals(2, fs.size());
      assertNull(fs.get(1).get("s"));
      assertNull(fs.get(1).get("i"));
    }
  }

  @Test
  void pointsAsColumnsOrWkt() {
    String f = file();
    FeatureType t =
        FeatureType.of("p", GeometryType.POINT, dev.jdal.srs.SpatialReference.WGS84, List.of(FieldDefn.of("n", FieldType.STRING)));
    Geometry g = Wkt.read("POINT (10.5 63.25)");
    try (Dataset ds = Jdal.create("XLSX", f, Map.of())) {
      Layer l = ds.createLayer(t, Map.of("GEOMETRY", "AS_XY"));
      l.insert(Feature.builder(l.type()).set("n", "a").geometry(g).build());
      Layer w = ds.createLayer(t.withName("w"), Map.of("GEOMETRY", "AS_WKT"));
      w.insert(Feature.builder(w.type()).set("n", "a").geometry(g).build());
    }
    try (Dataset ds = openWithHeaders(f)) {
      Feature xy = read(ds.requireLayer("p")).getFirst();
      assertEquals(10.5, (Double) xy.get("X"), 0);
      assertEquals(63.25, (Double) xy.get("Y"), 0);
      assertEquals("POINT (10.5 63.25)", read(ds.requireLayer("w")).getFirst().get("WKT"));
    }
  }

  @Test
  void aGeometryThatIsNotWrittenIsSaid() {
    FeatureType t = FeatureType.of("p", GeometryType.POINT, null, List.of(FieldDefn.of("n", FieldType.STRING)));
    List<String> warnings =
        Diagnostics.capture(
            () -> {
              try (Dataset ds = Jdal.create("XLSX", file(), Map.of())) {
                ds.createLayer(t, Map.of());
              }
            });
    assertTrue(warnings.stream().anyMatch(w -> w.contains("GEOMETRY layer creation option")), warnings.toString());
  }

  @Test
  void sheetNamesExcelAcceptsAndFeaturesInOrder() {
    String f = file();
    String longName = "a".repeat(40);
    List<String> warnings =
        Diagnostics.capture(
            () -> {
              try (Dataset ds = Jdal.create("XLSX", f, Map.of())) {
                FieldDefn one = FieldDefn.of("f", FieldType.STRING);
                ds.createLayer(type("a/b:c", one), Map.of());
                ds.createLayer(type(longName, one), Map.of());
                ds.createLayer(type(longName + "x", one), Map.of()); // the same once cut
              }
            });
    try (Dataset ds = openWithHeaders(f)) {
      assertEquals(List.of("a_b_c", "a".repeat(31), "a".repeat(29) + "_2"), ds.layers().stream().map(Layer::name).toList());
    }
    assertEquals(3, warnings.size(), warnings.toString());
  }

  @Test
  void longTextIsCutToWhatACellHoldsWithAWarning() {
    String f = file();
    List<String> warnings =
        Diagnostics.capture(
            () -> {
              try (Dataset ds = Jdal.create("XLSX", f, Map.of())) {
                Layer l = ds.createLayer(type("t", FieldDefn.of("s", FieldType.STRING)), Map.of());
                l.insert(Feature.builder(l.type()).set("s", "x".repeat(40_000)).build());
              }
            });
    assertTrue(warnings.stream().anyMatch(w -> w.contains("32767")), warnings.toString());
    try (Dataset ds = openWithHeaders(f)) {
      assertEquals(32_767, ((String) read(ds.layers().getFirst()).getFirst().get("s")).length());
    }
  }

  @Test
  void aWorkbookWithoutLayersStillOpens() {
    String f = file();
    Jdal.create("XLSX", f, Map.of()).close();
    try (Dataset ds = Jdal.open(f)) {
      assertEquals(1, ds.layers().size());
    }
  }

  @Test
  void leavesNoTemporaryFilesBehind() throws Exception {
    String f = "/vsimem/xlsxdir-" + java.util.UUID.randomUUID() + "/book.xlsx";
    try (Dataset ds = Jdal.create("XLSX", f, Map.of())) {
      ds.createLayer(type("t", FieldDefn.of("s", FieldType.STRING)), Map.of());
    }
    assertEquals(List.of("book.xlsx"), Vsi.global().list(f.substring(0, f.lastIndexOf('/'))));
  }
}
