package dev.jdal.driver.xlsx;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.GeometryType;
import dev.jdal.geom.Point;
import dev.jdal.geom.Wkt;
import dev.jdal.testkit.Autotest;
import dev.jdal.testkit.Port;
import dev.jdal.vsi.Vsi;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

/** Ports of the reading tests of autotest/ogr/ogr_xlsx.py. */
class XlsxTest {

  private static Dataset data(String file, String... options) {
    Map<String, String> o = new java.util.LinkedHashMap<>();
    for (int i = 0; i < options.length; i += 2) o.put(options[i], options[i + 1]);
    return Jdal.open(Autotest.data("ogr/data/xlsx/" + file).toString(), false, o);
  }

  private static List<Feature> all(Layer l) {
    try (Stream<Feature> s = l.features()) {
      return s.toList();
    }
  }

  private static String text(Feature f, int i) {
    return FieldValues.format(f.type().fields().get(i), f.get(i));
  }

  private static List<FieldType> types(Layer l) {
    return l.type().fields().stream().map(FieldDefn::type).toList();
  }

  @Port("autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_1")
  @Test
  void basicReading() {
    try (Dataset ds = data("test.xlsx")) {
      assertEquals("XLSX", ds.driver().name());
      assertEquals(8, ds.layers().size());
      Layer first = ds.layers().getFirst();
      assertEquals("Feuille1", first.name());
      assertEquals(GeometryType.NONE, first.type().geometryType());
      assertNull(first.type().srs());
      assertEquals(26, first.count());

      Layer seventh = ds.layers().get(6);
      assertEquals("Feuille7", seventh.name());
      assertEquals(
          List.of(
              FieldType.STRING,
              FieldType.INTEGER,
              FieldType.REAL,
              FieldType.REAL,
              FieldType.DATE,
              FieldType.DATETIME,
              FieldType.REAL,
              FieldType.TIME,
              FieldType.REAL,
              FieldType.INTEGER,
              FieldType.REAL,
              FieldType.DATETIME),
          types(seventh));
      List<Feature> f = all(seventh);
      assertEquals("val", f.get(0).get(0));
      assertEquals(23, f.get(0).get(1));
      assertEquals(3.45, f.get(0).get(2));
      assertEquals(0.52, f.get(0).get(3));
      assertEquals("2012/01/22", text(f.get(0), 4));
      assertEquals("2012/01/22 18:49:00", text(f.get(0), 5));
      assertNull(f.get(1).get(2));
      assertEquals(2, f.get(0).fid()); // the row in the sheet
      assertEquals(f.get(1), seventh.feature(3).orElseThrow());
    }
  }

  @Port({
    "autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_2",
    "autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_headers_open_option"
  })
  @Test
  void headersCanBeDisabled() {
    try (Dataset ds = data("test.xlsx", "HEADERS", "DISABLE")) {
      assertEquals(3, ds.requireLayer("Feuille7").count());
    }
    System.setProperty("OGR_XLSX_HEADERS", "DISABLE");
    try (Dataset ds = data("test.xlsx")) {
      assertEquals(3, ds.requireLayer("Feuille7").count());
    } finally {
      System.clearProperty("OGR_XLSX_HEADERS");
    }
  }

  @Port({
    "autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_3",
    "autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_field_types_open_option"
  })
  @Test
  void fieldTypesCanBeStrings() {
    try (Dataset ds = data("test.xlsx", "FIELD_TYPES", "STRING")) {
      assertEquals(
          FieldType.STRING, ds.requireLayer("Feuille7").type().fields().get(1).type());
    }
    System.setProperty("OGR_XLSX_FIELD_TYPES", "STRING");
    try (Dataset ds = data("test.xlsx")) {
      assertEquals(
          FieldType.STRING, ds.requireLayer("Feuille7").type().fields().get(1).type());
    } finally {
      System.clearProperty("OGR_XLSX_FIELD_TYPES");
    }
  }

  @Port("autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_6")
  @Test
  void inlineStrings() {
    try (Dataset ds = data("inlineStr.xlsx", "HEADERS", "FORCE")) {
      Layer l = ds.requireLayer("inlineStr");
      assertEquals(1, l.count());
      Feature f = all(l).getFirst();
      assertEquals("text6", f.get("Bl_District_t"));
      assertEquals(23.6247122, Double.parseDouble(f.get("Lat").toString()), 1e-5);
    }
  }

  @Port("autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_11")
  @Test
  void columnsBeyondZWithHoles() {
    try (Dataset ds = data("not_all_columns_present.xlsx")) {
      Feature f = all(ds.layers().getFirst()).getFirst();
      for (int i : new int[] {0, 27, 28, 29}) {
        assertEquals("val" + (i + 1), f.get("Field" + (i + 1)));
      }
    }
  }

  @Port("autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_12")
  @Test
  void sheetWithAnAbsolutePath() {
    try (Dataset ds = data("absolute_sheet_filename.xlsx")) {
      assertFalse(all(ds.layers().getFirst()).isEmpty());
    }
  }

  @Port({
    "autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_13",
    "autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_14"
  })
  @Test
  void typesAreFoundWhenValuesAreMissing() {
    List<FieldType> expected =
        IntStream.range(0, 18)
            .mapToObj(
                i ->
                    i == 0 || i == 3
                        ? FieldType.INTEGER
                        : i == 5 || i == 11 ? FieldType.DATE : FieldType.STRING)
            .toList();
    for (String file : List.of("test_missing_row1_data.xlsx", "test_empty_last_field.xlsx")) {
      try (Dataset ds = data(file)) {
        Layer l = ds.layers().getFirst();
        assertEquals("Sheet1", l.name());
        assertEquals("Asset Reference", l.type().fields().getFirst().name());
        assertEquals(expected, types(l), file);
      }
    }
  }

  @Port("autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_read_datetime")
  @Test
  void dateTimesDespiteRounding() {
    try (Dataset ds = data("datetime.xlsx")) {
      assertEquals(
          List.of(
              "2020/04/07 09:58:00",
              "2020/04/07 09:58:01",
              "2020/04/07 09:58:02",
              "2020/04/07 09:58:03",
              "2020/04/07 09:58:04",
              "2020/04/07 09:58:05",
              "2020/04/07 10:03:00",
              "2020/04/07 10:10:00",
              "2020/04/07 10:29:00",
              "2020/04/07 10:42:00"),
          all(ds.layers().getFirst()).stream().map(f -> text(f, 0)).toList());
    }
  }

  @Port("autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_read_cells_with_inline_formatting")
  @Test
  void formattingInsideCells() {
    try (Dataset ds = data("cells_with_inline_formatting.xlsx")) {
      assertEquals(
          List.of(List.of(1, "text 2", "text 3"), List.of(2, "text 4", "text5")),
          all(ds.layers().getFirst()).stream().map(Feature::values).toList());
    }
  }

  @Port({
    "autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_read_no_xlsx_extension",
    "autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_read_xlsx_prefix"
  })
  @Test
  void recognisedWithoutTheExtensionAndWithThePrefix() throws IOException {
    String path = Autotest.vsimem() + "/temp";
    Vsi.global()
        .writeBytes(
            path,
            java.nio.file.Files.readAllBytes(
                Autotest.data("ogr/data/xlsx/cells_with_inline_formatting.xlsx")));
    for (String location : List.of(path, "XLSX:" + path)) {
      try (Dataset ds = Jdal.open(location)) {
        assertEquals("XLSX", ds.driver().name(), location);
      }
    }
  }

  @Port("autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_read_xml_prefix")
  @Test
  void prefixedElements() {
    try (Dataset ds = data("with_xml_prefix.xlsx")) {
      Layer l = ds.layers().getFirst();
      assertEquals(
          List.of("Col1", "Col2"), l.type().fields().stream().map(FieldDefn::name).toList());
      assertEquals(List.of("foo", "bar"), all(l).getFirst().values());
    }
  }

  @Port("autotest/ogr/ogr_xlsx.py::test_ogr_xlsx_read_row_without_r_attribute")
  @Test
  void rowsWithoutNumbers() {
    try (Dataset ds = data("row_without_r_attribute.xlsx")) {
      Feature f = all(ds.layers().getFirst()).getFirst();
      assertEquals(1, f.get("ID"));
      assertEquals("TEST123", f.get("NAME"));
    }
  }

  // ------------------------------------------------------------------ made-up workbooks

  private static final String MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
  private static final String REL =
      "http://schemas.openxmlformats.org/officeDocument/2006/relationships";

  /** A workbook with one sheet of the given rows, and the styles 0 plain, 1 date time with ms. */
  private static String workbook(String rows, String properties) throws IOException {
    Map<String, String> parts =
        new java.util.LinkedHashMap<>(
            Map.of(
                "xl/workbook.xml",
                "<workbook xmlns=\"" + MAIN + "\" xmlns:r=\"" + REL + "\">" + properties
                    + "<sheets><sheet name=\"s\" r:id=\"r1\"/></sheets></workbook>",
                "xl/_rels/workbook.xml.rels",
                "<Relationships><Relationship Id=\"r1\" Type=\"" + REL
                    + "/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>",
                "xl/styles.xml",
                "<styleSheet xmlns=\"" + MAIN + "\"><numFmts><numFmt numFmtId=\"164\""
                    + " formatCode=\"yyyy-mm-dd hh:mm:ss.000\"/></numFmts><cellXfs><xf"
                    + " numFmtId=\"0\"/><xf numFmtId=\"164\"/></cellXfs></styleSheet>",
                "xl/worksheets/sheet1.xml",
                "<worksheet xmlns=\"" + MAIN + "\"><sheetData>" + rows
                    + "</sheetData></worksheet>"));
    var bytes = new ByteArrayOutputStream();
    try (var zip = new ZipOutputStream(bytes)) {
      zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
      zip.write(
          ("<Types><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/"
                  + "vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>")
              .getBytes(StandardCharsets.UTF_8));
      for (var part : parts.entrySet()) {
        zip.putNextEntry(new ZipEntry(part.getKey()));
        zip.write(part.getValue().getBytes(StandardCharsets.UTF_8));
      }
    }
    String path = Autotest.vsimem() + "/made.xlsx";
    Vsi.global().writeBytes(path, bytes.toByteArray());
    return path;
  }

  private static String text(String column, String value) {
    return "<c r=\"" + column + "\" t=\"inlineStr\"><is><t>" + value + "</t></is></c>";
  }

  @Test
  void largeIntegersBooleansAndMilliseconds() throws IOException {
    String rows =
        "<row r=\"1\">" + text("A1", "n") + text("B1", "flag") + text("C1", "at") + "</row>"
            + "<row r=\"2\"><c r=\"A2\"><v>1</v></c><c r=\"B2\" t=\"b\"><v>1</v></c>"
            + "<c r=\"C2\" s=\"1\"><v>42361.5242683912</v></c></row>"
            + "<row r=\"3\"><c r=\"A3\"><v>12345678901234</v></c><c r=\"B3\" t=\"b\"><v>0</v></c>"
            + "</row>"
            // row 4 is left out of the file: an empty feature
            + "<row r=\"5\"><c r=\"A5\"><v>2.5</v></c></row>";
    try (Dataset ds = Jdal.open(workbook(rows, ""))) {
      Layer l = ds.layers().getFirst();
      assertEquals(List.of(FieldType.REAL, FieldType.INTEGER, FieldType.DATETIME), types(l));
      assertEquals(FieldSubType.BOOLEAN, l.type().fields().get(1).subType());
      List<Feature> f = all(l);
      assertEquals(4, f.size());
      assertEquals(1.2345678901234E13, f.get(1).get(0));
      assertEquals(LocalDateTime.parse("2015-12-23T12:34:56.789"), f.get(0).get(2));
      assertEquals(java.util.Arrays.asList(null, null, null), f.get(2).values());
      assertEquals(5, f.get(3).fid());
    }
  }

  @Test
  void columnsWidenToText() throws IOException {
    String rows =
        "<row r=\"1\">" + text("A1", "v") + "</row>"
            + "<row r=\"2\"><c r=\"A2\"><v>7</v></c></row>"
            + "<row r=\"3\">" + text("A3", "seven") + "</row>";
    try (Dataset ds = Jdal.open(workbook(rows, ""))) {
      Layer l = ds.layers().getFirst();
      assertEquals(List.of(FieldType.STRING), types(l));
      assertEquals(List.of("7", "seven"), all(l).stream().map(f -> f.get(0)).toList());
    }
  }

  @Test
  void datesFrom1904AreWarnedAbout() throws IOException {
    String path = workbook("", "<workbookPr date1904=\"1\"/>");
    List<String> warnings = Diagnostics.capture(() -> Jdal.open(path).close());
    assertTrue(warnings.stream().anyMatch(w -> w.contains("1904")), warnings.toString());
  }

  @Test
  void hostileFilesDoNotRunWild() throws IOException {
    String far = "<row r=\"2000000000\"><c><v>1</v></c></row>";
    try (Dataset ds = Jdal.open(workbook(far, ""))) {
      Diagnostics.capture(() -> assertTrue(ds.layers().getFirst().count() <= 1));
    }
    String entity =
        "<!DOCTYPE x [<!ENTITY secret SYSTEM \"file:///etc/passwd\">]><row r=\"1\">&secret;</row>";
    assertThrows(
        JdalException.class, () -> Jdal.open(workbook(entity, "")).layers().getFirst().count());
  }

  private static String number(String cell, String value) {
    return "<c r=\"" + cell + "\"><v>" + value + "</v></c>";
  }

  private static String stations() throws IOException {
    String header =
        "<row r=\"1\">" + text("A1", "name") + text("B1", "Easting UTM33") + text("C1", "Northing")
            + text("D1", "h") + text("E1", "shape") + "</row>";
    return workbook(
        header
            + "<row r=\"2\">" + text("A2", "a") + number("B2", "262000") + number("C2", "6650000")
            + number("D2", "12.5") + text("E2", "LINESTRING (0 0, 1 1)") + "</row>"
            // text with a decimal comma, and no height
            + "<row r=\"3\">" + text("A3", "b") + text("B3", "263000,5") + text("C3", "6651000")
            + "</row>"
            // not a number, and a missing coordinate
            + "<row r=\"4\">" + text("A4", "c") + text("B4", "ca. 264000") + number("C4", "6652000")
            + text("E4", "no shape") + "</row>"
            + "<row r=\"5\">" + text("A5", "d") + number("B5", "264000") + "</row>",
        "");
  }

  private static Map<String, String> utm(String... more) {
    var o = new java.util.LinkedHashMap<String, String>();
    o.put("X_POSSIBLE_NAMES", "x,easting*");
    o.put("Y_POSSIBLE_NAMES", "y,northing*");
    for (int i = 0; i < more.length; i += 2) o.put(more[i], more[i + 1]);
    return o;
  }

  @Test
  void pointsFromCoordinateColumns() throws IOException {
    String path = stations();
    List<String> warnings =
        Diagnostics.capture(
            () -> {
              try (Dataset ds = Jdal.open(path, false, utm("SRS", "EPSG:25833"))) {
                Layer l = ds.layers().getFirst();
                assertEquals(GeometryType.POINT, l.type().geometryType());
                assertEquals(25833, l.type().srs().epsg());
                assertEquals(5, l.type().fields().size()); // the columns are kept
                List<Feature> f = all(l);
                assertEquals(Point.xy(262000, 6650000), f.get(0).geometry());
                assertEquals(Point.xy(263000.5, 6651000), f.get(1).geometry());
                assertNull(f.get(2).geometry());
                assertNull(f.get(3).geometry());
                assertEquals("ca. 264000", f.get(2).get(1)); // the value stays as written
              }
            });
    assertEquals(1, warnings.size(), warnings.toString());
    assertTrue(warnings.getFirst().contains("1 row(s)"), warnings.getFirst());
    assertTrue(warnings.getFirst().contains("first row 4"), warnings.getFirst());
  }

  @Test
  void heightsWktAndLeavingColumnsOut() throws IOException {
    String path = stations();
    Diagnostics.capture(
        () -> {
          try (Dataset ds =
              Jdal.open(path, false, utm("Z_POSSIBLE_NAMES", "h", "KEEP_GEOM_COLUMNS", "NO"))) {
            Layer l = ds.layers().getFirst();
            assertEquals(
                List.of("name", "shape"),
                l.type().fields().stream().map(FieldDefn::name).toList());
            assertNull(l.type().srs());
            assertEquals(Point.xyz(262000, 6650000, 12.5), all(l).get(0).geometry());
            assertEquals(Point.xy(263000.5, 6651000), all(l).get(1).geometry());
          }
          try (Dataset ds = Jdal.open(path, false, Map.of("GEOM_POSSIBLE_NAMES", "shape"))) {
            Layer l = ds.layers().getFirst();
            assertEquals(GeometryType.UNKNOWN, l.type().geometryType());
            assertEquals(Wkt.read("LINESTRING (0 0, 1 1)"), all(l).get(0).geometry());
            assertNull(all(l).get(2).geometry());
            assertEquals(5, l.type().fields().size());
          }
        });
  }

  @Test
  void sheetsWithoutTheColumnsAndMistakesInOptions() throws IOException {
    String path = stations();
    List<String> warnings =
        Diagnostics.capture(
            () -> {
              try (Dataset ds =
                  Jdal.open(
                      path, false, Map.of("X_POSSIBLE_NAMES", "lon", "Y_POSSIBLE_NAMES", "lat"))) {
                assertEquals(GeometryType.NONE, ds.layers().getFirst().type().geometryType());
              }
            });
    assertTrue(warnings.getFirst().contains("Easting UTM33"), warnings.toString());
    for (var options :
        List.of(
            Map.of("X_POSSIBLE_NAMES", "x"),
            Map.of("SRS", "EPSG:4326"),
            utm("SRS", "nonsense"),
            utm("GEOM_POSSIBLE_NAMES", "shape"))) {
      assertThrows(JdalException.class, () -> Jdal.open(path, false, options), options.toString());
    }
  }

  @Test
  void isReadOnly() {
    var e =
        assertThrows(
            JdalException.class,
            () ->
                Jdal.open(
                    Autotest.data("ogr/data/xlsx/test.xlsx").toString(), true, Map.of()));
    assertTrue(e.getMessage().contains("cannot update"), e.getMessage());
  }
}
