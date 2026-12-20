package dev.jdal.driver.xlsx;

import dev.jdal.core.Capability;
import dev.jdal.core.Diagnostics;
import dev.jdal.core.JdalException;
import dev.jdal.core.Layer;
import dev.jdal.core.Options;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldSubType;
import dev.jdal.feature.FieldType;
import dev.jdal.feature.FieldValues;
import dev.jdal.geom.Geometry;
import dev.jdal.geom.Point;
import dev.jdal.geom.Wkt;
import dev.jdal.vsi.Vsi;
import dev.jdal.vsi.VsiMode;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * A sheet being written: the XML of its rows goes to a file of its own as features arrive. The
 * columns are the geometry (as the {@code GEOMETRY} layer creation option says, none by default,
 * as in the CSV driver) and then the fields; the first row names them.
 */
final class XlsxWriteLayer implements Layer {

  private static final Vsi VSI = Vsi.global();
  /** Excel's limits: rows and columns of a sheet, characters of a cell. */
  private static final int MAX_ROWS = 1_048_576, MAX_COLUMNS = 16_384, MAX_TEXT = 32_767;
  /** Days from 1899-12-30, which Excel counts from, to 1970-01-01. */
  private static final long EXCEL_EPOCH_TO_1970 = 25_569;

  private enum Geom { NONE, AS_WKT, AS_XY, AS_XYZ, AS_YX }

  private record Column(String name, Function<Feature, Cell> cell) {}

  /** One cell: its text or number, how it is stored, and its style. */
  private record Cell(String value, String kind, int style) {
    static final Cell EMPTY = new Cell(null, null, XlsxXml.PLAIN);

    static Cell text(String s) {
      return s == null ? EMPTY : new Cell(s, "s", XlsxXml.PLAIN);
    }

    static Cell number(String s, int style) {
      return new Cell(s, "n", style);
    }
  }

  private final FeatureType type;
  private final String file;
  private final List<Column> columns = new ArrayList<>();
  private BufferedWriter out;
  private long rows; // written, the header included
  private boolean headerWritten;
  private boolean truncatedText;
  private boolean finished;

  XlsxWriteLayer(FeatureType type, String file, Options options) {
    this.type = type;
    this.file = file;
    Geom geom = geometry(options);
    if (geom == Geom.NONE && !type.geomFields().isEmpty()) {
      Diagnostics.warn(
          "Geometry of layer " + type.name() + " is not written; use the GEOMETRY layer creation option");
    }
    addGeometryColumns(geom);
    for (int i = 0; i < type.fields().size(); i++) columns.add(fieldColumn(type.fields().get(i), i));
    if (columns.size() > MAX_COLUMNS) {
      throw new JdalException("A sheet has at most " + MAX_COLUMNS + " columns, layer " + type.name() + " has " + columns.size());
    }
    try {
      VSI.mkdirs(dev.jdal.vsi.VsiPath.parent(file));
      out = VSI.newWriter(file, VsiMode.WRITE, StandardCharsets.UTF_8);
      out.write(XlsxXml.DECLARATION);
      out.write("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
      // the header row stays in view while the sheet is scrolled
      out.write("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>");
      out.write(columnWidths());
      out.write("<sheetData>");
    } catch (IOException e) {
      throw new JdalException("Cannot write " + file + ": " + e.getMessage(), e);
    }
  }

  String file() {
    return file;
  }

  /** Wide enough for the name, as far as is sensible: the data is not known yet. */
  private String columnWidths() {
    StringBuilder b = new StringBuilder("<cols>");
    for (int i = 0; i < columns.size(); i++) {
      int width = Math.max(10, Math.min(40, columns.get(i).name().length() + 3));
      b.append("<col min=\"").append(i + 1).append("\" max=\"").append(i + 1)
          .append("\" width=\"").append(width).append("\" customWidth=\"1\"/>");
    }
    return columns.isEmpty() ? "" : b.append("</cols>").toString();
  }

  private static Geom geometry(Options o) {
    String g = o.get("GEOMETRY", "NONE").toUpperCase(Locale.ROOT);
    try {
      return Geom.valueOf(g);
    } catch (IllegalArgumentException e) {
      throw new JdalException("GEOMETRY must be NONE, AS_WKT, AS_XY, AS_XYZ or AS_YX, not " + g);
    }
  }

  private void addGeometryColumns(Geom geom) {
    switch (geom) {
      case AS_WKT -> columns.add(new Column("WKT", f -> Cell.text(f.geometry() == null ? null : f.geometry().toWkt())));
      case AS_XY -> {
        columns.add(new Column("X", f -> coordinate(f.geometry(), 0)));
        columns.add(new Column("Y", f -> coordinate(f.geometry(), 1)));
      }
      case AS_YX -> {
        columns.add(new Column("Y", f -> coordinate(f.geometry(), 1)));
        columns.add(new Column("X", f -> coordinate(f.geometry(), 0)));
      }
      case AS_XYZ -> {
        columns.add(new Column("X", f -> coordinate(f.geometry(), 0)));
        columns.add(new Column("Y", f -> coordinate(f.geometry(), 1)));
        columns.add(new Column("Z", f -> coordinate(f.geometry(), 2)));
      }
      case NONE -> {}
    }
  }

  private static Cell coordinate(Geometry g, int axis) {
    if (!(g instanceof Point p)) {
      if (g != null) {
        throw new JdalException("GEOMETRY=AS_XY/AS_XYZ/AS_YX needs point geometries, got " + g.type().displayName());
      }
      return Cell.EMPTY;
    }
    if (p.isEmpty()) return Cell.EMPTY;
    double v = axis == 0 ? p.x() : axis == 1 ? p.y() : p.dimension().hasZ() ? p.z() : 0.0;
    return Cell.number(Wkt.number(v), XlsxXml.PLAIN);
  }

  private static Column fieldColumn(FieldDefn d, int index) {
    return new Column(d.name(), f -> valueCell(d, f.get(index)));
  }

  private static Cell valueCell(FieldDefn d, Object v) {
    if (v == null) return Cell.EMPTY;
    if (d.subType() == FieldSubType.BOOLEAN && v instanceof Number n) {
      return new Cell(n.intValue() != 0 ? "1" : "0", "b", XlsxXml.PLAIN);
    }
    return switch (d.type()) {
      case INTEGER, INTEGER64 -> v instanceof Number n ? Cell.number(Long.toString(n.longValue()), XlsxXml.PLAIN) : Cell.text(v.toString());
      case REAL -> v instanceof Number n ? real(n.doubleValue()) : Cell.text(v.toString());
      case DATE -> v instanceof LocalDate date ? Cell.number(serial(date.toEpochDay(), 0), XlsxXml.DATE) : Cell.text(v.toString());
      case TIME -> v instanceof LocalTime t ? Cell.number(serial(0, t.toNanoOfDay()), XlsxXml.TIME) : Cell.text(v.toString());
      case DATETIME -> {
        // Excel knows no time zones: the time is written as it reads where it is given
        LocalDateTime t = v instanceof OffsetDateTime o ? o.toLocalDateTime() : v instanceof LocalDateTime l ? l : null;
        yield t == null ? Cell.text(v.toString()) : Cell.number(serial(t.toLocalDate().toEpochDay(), t.toLocalTime().toNanoOfDay()), XlsxXml.DATETIME);
      }
      default -> Cell.text(FieldValues.format(d, v));
    };
  }

  private static Cell real(double v) {
    return Double.isNaN(v) || Double.isInfinite(v) ? Cell.EMPTY : Cell.number(Wkt.number(v), XlsxXml.PLAIN);
  }

  /** Days since 1899-12-30 with the fraction of the day. */
  private static String serial(long epochDay, long nanoOfDay) {
    long days = epochDay + EXCEL_EPOCH_TO_1970;
    if (nanoOfDay == 0) return Long.toString(days);
    double day = (double) nanoOfDay / ChronoUnit.DAYS.getDuration().toNanos();
    return Wkt.number(days + day);
  }

  @Override
  public String name() {
    return type.name();
  }

  @Override
  public FeatureType type() {
    return type;
  }

  @Override
  public Set<Capability> capabilities() {
    return EnumSet.of(Capability.SEQUENTIAL_WRITE);
  }

  @Override
  public Stream<Feature> features() {
    return Stream.empty();
  }

  @Override
  public long count() {
    return Math.max(0, rows - 1);
  }

  /**
   * The names go in with the first feature: a sheet without features has no rows, as in GDAL's
   * (a lone row would be read as data).
   */
  private void writeHeader() throws IOException {
    if (headerWritten) return;
    headerWritten = true;
    List<Cell> cells = new ArrayList<>();
    for (Column c : columns) cells.add(new Cell(c.name(), "s", XlsxXml.HEADER));
    row(cells);
  }

  private void row(List<Cell> cells) throws IOException {
    if (rows >= MAX_ROWS) {
      throw new JdalException("A sheet has at most " + MAX_ROWS + " rows, layer " + name() + " has more");
    }
    rows++;
    StringBuilder b = new StringBuilder(64 + cells.size() * 24);
    b.append("<row r=\"").append(rows).append("\">");
    for (int i = 0; i < cells.size(); i++) {
      Cell c = cells.get(i);
      if (c.value() == null) continue;
      String ref = XlsxXml.column(i) + rows;
      String style = c.style() == XlsxXml.PLAIN ? "" : " s=\"" + c.style() + "\"";
      switch (c.kind()) {
        case "n" -> b.append("<c r=\"").append(ref).append('"').append(style).append("><v>").append(c.value()).append("</v></c>");
        case "b" -> b.append("<c r=\"").append(ref).append("\" t=\"b\"><v>").append(c.value()).append("</v></c>");
        default -> {
          String text = c.value();
          if (text.length() > MAX_TEXT) {
            text = text.substring(0, MAX_TEXT);
            truncatedText = true;
          }
          b.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"").append(style)
              .append("><is><t xml:space=\"preserve\">").append(XlsxXml.escape(text)).append("</t></is></c>");
        }
      }
    }
    out.write(b.append("</row>").toString());
  }

  @Override
  public synchronized Feature insert(Feature f) {
    if (finished) throw new JdalException("Layer " + name() + " is closed");
    if (f.values().size() != type.fields().size()) throw new JdalException("Feature does not fit layer " + name());
    try {
      List<Cell> cells = new ArrayList<>(columns.size());
      for (Column c : columns) cells.add(c.cell().apply(f));
      writeHeader();
      row(cells);
      return f.hasFid() ? f : f.withFid(rows - 1);
    } catch (IOException e) {
      throw new JdalException("Cannot write " + file + ": " + e.getMessage(), e);
    }
  }

  @Override
  public synchronized void sync() {
    try {
      if (!finished) out.flush();
    } catch (IOException e) {
      throw new JdalException("Cannot write " + file + ": " + e.getMessage(), e);
    }
  }

  @Override
  public synchronized void close() {
    if (finished) return;
    finished = true;
    try {
      out.write("</sheetData></worksheet>");
      out.close();
    } catch (IOException e) {
      throw new JdalException("Cannot write " + file + ": " + e.getMessage(), e);
    }
    if (truncatedText) {
      Diagnostics.warn("Text longer than " + MAX_TEXT + " characters was cut in layer " + name());
    }
  }
}
