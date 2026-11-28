package dev.jdal.driver.xlsx;

import dev.jdal.core.Diagnostics;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldSubType;
import dev.jdal.feature.FieldType;
import dev.jdal.feature.FieldValues;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.regex.Pattern;
import javax.xml.stream.XMLStreamReader;

/**
 * Reads one sheet row by row, finding the header, the fields and their types as GDAL does: a type
 * is taken from the first row of data and widened by later rows.
 */
final class SheetReader implements Xml.Handler {

  /** What a cell holds. */
  private enum Kind {
    NONE, // a cell that the file leaves out
    STRING,
    NUMBER,
    BOOL,
    DATE,
    TIME,
    DATETIME
  }

  private record Cell(String value, Kind kind) {
    private static final Cell EMPTY = new Cell("", Kind.NONE);
  }

  private static final int MAX_COLUMNS = 2000;
  private static final int MAX_ROW_GAP = 10_000;

  /** Limits cells that are made up to fill gaps, which a tiny file could ask billions of. */
  private static final int MAX_FILLED = 100_000;

  private static final int DAYS_FROM_1900_TO_1970 = 25_569;
  private static final long SECONDS_PER_DAY = 86_400;

  private static final Pattern INTEGER = Pattern.compile("\\s*[+-]?\\d+\\s*");
  private static final Pattern REAL =
      Pattern.compile("\\s*[+-]?(\\d+(\\.\\d*)?|\\.\\d+)([eEdD][+-]?\\d+)?\\s*");

  private final Workbook workbook;
  private final String sheet;
  private final String path;

  private final List<FieldDefn> fields = new ArrayList<>();
  private final BitSet unknownType = new BitSet(); // headed columns without a value so far
  private final List<List<Object>> rows = new ArrayList<>();
  private boolean header;
  private boolean laidOut;
  private boolean untouched;

  private List<Cell> firstRow = List.of();
  private List<Cell> row = new ArrayList<>();
  private int line; // rows handled so far

  // where the parser is
  private boolean inColumns;
  private boolean inData;
  private boolean inRow;
  private int cellDepth; // 0 outside a cell, 1 in it, more inside its elements
  private int textDepth; // within the element whose text is the value
  private Kind kind;
  private boolean shared;
  private final StringBuilder value = new StringBuilder();

  SheetReader(Workbook workbook, String sheet, String path) {
    this.workbook = workbook;
    this.sheet = sheet;
    this.path = path;
  }

  void read() {
    if (!Xml.parse(path, this)) {
      Diagnostics.warn("Cannot open " + path + " for sheet " + sheet);
    }
  }

  boolean laidOut() {
    return laidOut;
  }

  FeatureType type() {
    return FeatureType.of(sheet, fields);
  }

  List<Feature> features() {
    FeatureType type = type();
    List<Feature> out = new ArrayList<>(rows.size());
    long fid = header ? 2 : 1;
    for (List<Object> values : rows) {
      while (values.size() < fields.size()) values.add(null);
      out.add(new Feature(type, fid++, values, List.of()));
    }
    return out;
  }

  // ------------------------------------------------------------------ parsing

  @Override
  public void start(String name, XMLStreamReader r) {
    if (cellDepth > 0) {
      cellDepth++;
      if (textDepth > 0) textDepth++;
      else if (value.isEmpty() && (name.equals("v") || name.equals("t"))) textDepth = 1;
    } else if (inRow) {
      if (name.equals("c")) startCell(r);
    } else if (inData) {
      if (name.equals("row")) startRow(r);
    } else if (name.equals("sheetData")) {
      inData = true;
      line = 0;
      firstRow = List.of();
    } else if (name.equals("cols")) {
      inColumns = true;
    } else if (inColumns && name.equals("col")) {
      // one entry for all 1025 columns is what an untouched sheet has
      if (Xml.number(r, "max", 0) == 1025 && Xml.number(r, "min", 0) == 1) untouched = true;
    }
  }

  @Override
  public void end(String name) {
    if (cellDepth > 0) {
      if (textDepth > 0) textDepth--;
      if (--cellDepth == 0) endCell();
    } else if (inRow && name.equals("row")) {
      inRow = false;
      endRow();
    } else if (inData && !inRow && name.equals("sheetData")) {
      inData = false;
      endData();
    } else if (name.equals("cols")) {
      inColumns = false;
      laidOut = !untouched;
    }
  }

  @Override
  public void text(String text) {
    if (textDepth > 0) value.append(text);
  }

  private void startRow(XMLStreamReader r) {
    inRow = true;
    row = new ArrayList<>();
    int number = line;
    if (Xml.attribute(r, "r", null) != null) {
      number = Xml.number(r, "r", 0);
      if (number <= 0) {
        Diagnostics.warn("Invalid row: " + number);
        return;
      }
      number--;
    }
    int width = Math.max(firstRow.size(), fields.size());
    if (number > line
        && (number - line > MAX_ROW_GAP || width > 0 && number - line > MAX_FILLED / width)) {
      Diagnostics.warn("Invalid row: " + number + ". Too big gap with previous valid row");
      return;
    }
    while (line < number) endRow(); // rows that the file leaves out are empty features
    row = new ArrayList<>();
  }

  private void startCell(XMLStreamReader r) {
    cellDepth = 1;
    textDepth = 0;
    value.setLength(0);
    String reference = Xml.attribute(r, "r", null);
    if (reference != null && !reference.isEmpty() && letter(reference.charAt(0))) {
      int column = reference.charAt(0) - 'A';
      for (int i = 1;
          i < reference.length() && letter(reference.charAt(i)) && column <= MAX_COLUMNS;
          i++) {
        column = (column + 1) * 26 + reference.charAt(i) - 'A';
      }
      if (column > MAX_COLUMNS) {
        Diagnostics.warn("Limiting number of columns to " + MAX_COLUMNS);
        column = MAX_COLUMNS;
      }
      while (row.size() < column) row.add(Cell.EMPTY);
    }
    kind = Kind.NUMBER;
    shared = false;
    int style = Xml.number(r, "s", -1);
    if (style >= 0 && style < workbook.styles.size()) {
      kind =
          switch (workbook.styles.get(style)) {
            case DATE -> Kind.DATE;
            case TIME -> Kind.TIME;
            case DATETIME, DATETIME_MS -> Kind.DATETIME;
            case NUMBER -> Kind.NUMBER;
          };
    }
    String t = Xml.attribute(r, "t", "");
    if (t.equalsIgnoreCase("s")) shared = true;
    else if (t.equalsIgnoreCase("inlineStr")) kind = Kind.STRING;
    else if (t.equalsIgnoreCase("b")) kind = Kind.BOOL;
  }

  private static boolean letter(char c) {
    return c >= 'A' && c <= 'Z';
  }

  private void endCell() {
    String text = value.toString();
    if (shared) {
      try {
        int i = Integer.parseInt(text.strip());
        if (i >= 0 && i < workbook.strings.size()) text = workbook.strings.get(i);
      } catch (NumberFormatException e) {
        // as it stands
      }
      kind = Kind.STRING;
    }
    row.add(new Cell(text, kind));
    value.setLength(0);
  }

  // ------------------------------------------------------------------ rows and fields

  private void endRow() {
    if (line == 0) firstRow = row;
    if (line == 1) {
      detectHeader();
      if (header) {
        for (int i = 0; i < firstRow.size(); i++) {
          String name = firstRow.get(i).value();
          if (name.isEmpty()) name = "Field" + (i + 1);
          if (i < row.size() && !row.get(i).value().isEmpty()) {
            fields.add(field(name, row.get(i)));
          } else {
            unknownType.set(fields.size());
            fields.add(FieldDefn.of(name, FieldType.STRING));
          }
        }
      } else {
        for (int i = 0; i < firstRow.size(); i++) {
          fields.add(field("Field" + (i + 1), firstRow.get(i)));
        }
        add(firstRow);
      }
    }
    if (line >= 1) {
      if (row.size() > fields.size()) {
        if (!rows.isEmpty() && row.size() - fields.size() > MAX_FILLED / rows.size()) {
          Diagnostics.warn("Adding too many columns to too many existing features");
          row = new ArrayList<>(row.subList(0, fields.size()));
        }
        for (int i = fields.size(); i < row.size(); i++) {
          fields.add(field("Field" + (i + 1), row.get(i)));
        }
      }
      if (workbook.autodetectTypes()) widen();
      add(row);
    }
    row = new ArrayList<>();
    line++;
  }

  private void endData() {
    // a sheet with a single row has no header: it is data
    if (line == 1 && !firstRow.isEmpty()) {
      for (int i = 0; i < firstRow.size(); i++) {
        fields.add(field("Field" + (i + 1), firstRow.get(i)));
      }
      add(firstRow);
    }
  }

  /** A first row of text only, above a row that is not only text, is a header. */
  private void detectHeader() {
    boolean candidate = firstRow.stream().allMatch(c -> c.kind() == Kind.STRING);
    long texts = row.stream().filter(c -> c.kind() == Kind.STRING).count();
    long others =
        row.stream().filter(c -> c.kind() != Kind.STRING && c.kind() != Kind.NONE).count();
    String headers = workbook.headers();
    if (headers.equalsIgnoreCase("FORCE")) header = true;
    else if (headers.equalsIgnoreCase("DISABLE")) header = false;
    else {
      header =
          candidate
              && !firstRow.isEmpty()
              && firstRow.size() >= row.size()
              && texts != firstRow.size()
              && others != 0;
    }
  }

  private FieldDefn field(String name, Cell cell) {
    FieldType type = type(cell);
    return FieldDefn.of(
        name,
        type,
        type == FieldType.INTEGER && cell.kind() == Kind.BOOL
            ? FieldSubType.BOOLEAN
            : FieldSubType.NONE);
  }

  private FieldType type(Cell cell) {
    if (!workbook.autodetectTypes()) return FieldType.STRING;
    return switch (cell.kind()) {
      case NONE, STRING -> FieldType.STRING;
      case NUMBER -> {
        if (INTEGER.matcher(cell.value()).matches()) {
          try {
            long v = Long.parseLong(cell.value().strip().replace("+", ""));
            yield v == (int) v ? FieldType.INTEGER : FieldType.INTEGER64;
          } catch (NumberFormatException e) {
            yield FieldType.REAL; // too large for 64 bits
          }
        }
        yield REAL.matcher(cell.value()).matches() || cell.value().isEmpty()
            ? FieldType.REAL
            : FieldType.STRING;
      }
      case BOOL -> FieldType.INTEGER;
      case DATE -> FieldType.DATE;
      case TIME -> FieldType.TIME;
      case DATETIME -> FieldType.DATETIME;
    };
  }

  /** Changes field types that the current row does not fit. */
  private void widen() {
    for (int i = 0; i < row.size(); i++) {
      Cell cell = row.get(i);
      if (cell.value().isEmpty()) continue;
      FieldDefn field = fields.get(i);
      FieldDefn wanted = field(field.name(), cell);
      FieldType have = field.type(), got = wanted.type();
      if (unknownType.get(i)) {
        unknownType.clear(i);
        fields.set(i, wanted);
      } else if (have == FieldType.DATETIME && (got == FieldType.DATE || got == FieldType.TIME)
          || have == FieldType.REAL && (got == FieldType.INTEGER || got == FieldType.INTEGER64)
          || have == FieldType.INTEGER64 && got == FieldType.INTEGER) {
        // fits
      } else if (have != FieldType.STRING && got != have) {
        FieldType to = FieldType.STRING;
        if ((have == FieldType.DATE || have == FieldType.TIME) && got == FieldType.DATETIME) {
          to = FieldType.DATETIME;
        } else if ((have == FieldType.INTEGER || have == FieldType.INTEGER64)
            && got == FieldType.REAL) {
          to = FieldType.REAL;
        } else if (have == FieldType.INTEGER && got == FieldType.INTEGER64) {
          to = FieldType.INTEGER64;
        }
        convert(i, FieldDefn.of(field.name(), to));
      } else if (have == FieldType.INTEGER
          && field.subType() == FieldSubType.BOOLEAN
          && got == FieldType.INTEGER
          && wanted.subType() != FieldSubType.BOOLEAN) {
        fields.set(i, FieldDefn.of(field.name(), FieldType.INTEGER));
      }
    }
  }

  /** Gives a column a wider type, with the values read so far. */
  private void convert(int column, FieldDefn to) {
    FieldDefn from = fields.set(column, to);
    for (List<Object> values : rows) {
      if (column >= values.size() || values.get(column) == null) continue;
      Object v = values.get(column);
      values.set(
          column,
          to.type() == FieldType.STRING
              ? FieldValues.format(from, v)
              : FieldValues.coerce(to, v));
    }
  }

  private void add(List<Cell> cells) {
    List<Object> values = new ArrayList<>(fields.size());
    for (int i = 0; i < fields.size(); i++) {
      values.add(i < cells.size() ? value(fields.get(i), cells.get(i)) : null);
    }
    rows.add(values);
  }

  /** The cell as a value of the field; null if empty or not one. */
  private static Object value(FieldDefn field, Cell cell) {
    if (cell.value().isEmpty()) return null;
    try {
      Object v = cell.value();
      if (cell.kind() == Kind.DATE || cell.kind() == Kind.TIME || cell.kind() == Kind.DATETIME) {
        v = dateTime(field, cell);
      }
      if (v instanceof String s && field.type().isNumeric()) v = s.strip();
      return v == null ? null : FieldValues.coerce(field, v);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  /** A date cell holds the number of days since the end of 1899. */
  private static Object dateTime(FieldDefn field, Cell cell) {
    double days = Double.parseDouble(cell.value().strip());
    if (!(Math.abs(days) < 365.0 * 10000)) return null;
    double seconds = days * SECONDS_PER_DAY;
    if (Math.abs(seconds - Math.round(seconds)) < 1e-3) seconds = Math.round(seconds);
    LocalDateTime t =
        LocalDateTime.ofEpochSecond(
            (long) seconds - DAYS_FROM_1900_TO_1970 * SECONDS_PER_DAY, 0, ZoneOffset.UTC);
    double fraction = seconds % 1;
    long millis = Math.round(fraction * 1000);
    LocalDateTime exact = t.plusNanos(millis * 1_000_000);
    return switch (field.type()) {
      case DATE -> exact.toLocalDate();
      case TIME -> exact.toLocalTime();
      case DATETIME -> exact;
      default ->
          switch (cell.kind()) {
            case TIME -> t.toLocalTime().toString().length() == 5
                ? t.toLocalTime() + ":00"
                : t.toLocalTime().toString();
            case DATE -> FieldValues.format(FieldDefn.of("", FieldType.DATE), t.toLocalDate());
            default -> FieldValues.format(FieldDefn.of("", FieldType.DATETIME), exact);
          };
    };
  }
}
