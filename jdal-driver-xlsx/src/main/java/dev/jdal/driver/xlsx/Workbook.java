package dev.jdal.driver.xlsx;

import dev.jdal.core.Dataset;
import dev.jdal.core.Diagnostics;
import dev.jdal.core.Driver;
import dev.jdal.core.Layer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import javax.xml.stream.XMLStreamReader;

/** The dataset: the sheets, and what they share (strings and cell styles). */
final class Workbook implements Dataset {

  /** What a cell style says about the number in a cell. */
  enum Format {
    NUMBER,
    DATE,
    TIME,
    DATETIME,
    DATETIME_MS
  }

  private final Driver driver;
  private final String name;
  private final boolean autodetectTypes;
  private final String headers;
  private final GeometryColumns geometry;
  final List<String> strings = new ArrayList<>();
  final List<Format> styles = new ArrayList<>();
  private final List<SheetLayer> sheets = new ArrayList<>();

  private Workbook(
      Driver driver,
      String name,
      String headers,
      boolean autodetectTypes,
      GeometryColumns geometry) {
    this.geometry = geometry;
    this.driver = driver;
    this.name = name;
    this.headers = headers;
    this.autodetectTypes = autodetectTypes;
  }

  static Workbook open(
      Driver driver,
      String name,
      String archive,
      String headers,
      boolean autodetectTypes,
      GeometryColumns geometry) {
    Workbook w = new Workbook(driver, name, headers, autodetectTypes, geometry);
    w.readSheetList(archive);
    w.readStrings(archive + "/xl/sharedStrings.xml");
    w.readStyles(archive + "/xl/styles.xml");
    // empty sheets at the end tend to be there without anyone having meant them
    while (w.sheets.size() > 1 && w.sheets.getLast().isUnused()) w.sheets.removeLast();
    return w;
  }

  GeometryColumns geometry() {
    return geometry;
  }

  boolean autodetectTypes() {
    return autodetectTypes;
  }

  String headers() {
    return headers;
  }

  private void readSheetList(String archive) {
    Map<String, String> targets = new HashMap<>();
    Xml.parse(
        archive + "/xl/_rels/workbook.xml.rels",
        new Xml.Handler() {
          @Override
          public void start(String element, XMLStreamReader r) {
            if (!element.equals("Relationship")) return;
            String id = Xml.attribute(r, "Id", null);
            String type = Xml.attribute(r, "Type", null);
            String target = Xml.attribute(r, "Target", null);
            if (id != null && type != null && target != null && type.contains("/worksheet")) {
              targets.put(id, target);
            }
          }
        });
    var seen = new HashSet<String>();
    Xml.parse(
        archive + "/xl/workbook.xml",
        new Xml.Handler() {
          @Override
          public void start(String element, XMLStreamReader r) {
            if (element.equals("workbookPr")) {
              String since1904 = Xml.attribute(r, "date1904", "false");
              if (since1904.equals("1") || since1904.equalsIgnoreCase("true")) {
                Diagnostics.warn(
                    name
                        + " counts dates from 1904, which is not handled (nor by GDAL): they come"
                        + " out four years early");
              }
            }
            if (!element.equals("sheet")) return;
            String sheet = Xml.attribute(r, "name", null);
            String id = Xml.qualifiedAttribute(r, "id");
            if (sheet == null || id == null || !targets.containsKey(id) || !seen.add(id)) return;
            String target = targets.get(id);
            if (target.isEmpty()) return;
            // absolute within the archive, or relative to xl/
            String path =
                target.startsWith("/")
                    ? archive + "/" + target.replaceAll("^/+", "")
                    : archive + "/xl/" + target;
            sheets.add(new SheetLayer(Workbook.this, sheet, path));
          }
        });
  }

  private void readStrings(String path) {
    Xml.parse(
        path,
        new Xml.Handler() {
          private StringBuilder current; // inside <si>
          private int inText; // depth within <t>

          @Override
          public void start(String element, XMLStreamReader r) {
            if (element.equals("si")) current = new StringBuilder();
            else if (current != null && (inText > 0 || element.equals("t"))) inText++;
          }

          @Override
          public void end(String element) {
            if (inText > 0) {
              inText--;
            } else if (element.equals("si") && current != null) {
              strings.add(current.toString());
              current = null;
            }
          }

          @Override
          public void text(String text) {
            if (inText > 0) current.append(text);
          }
        });
  }

  private void readStyles(String path) {
    Map<Integer, Format> custom = new HashMap<>();
    Xml.parse(
        path,
        new Xml.Handler() {
          private boolean cellFormats;

          @Override
          public void start(String element, XMLStreamReader r) {
            if (element.equals("numFmt")) {
              String code = Xml.attribute(r, "formatCode", null);
              int id = Xml.number(r, "numFmtId", -1);
              if (code != null && id >= 164) custom.put(id, format(code));
            } else if (element.equals("cellXfs")) {
              cellFormats = true;
            } else if (cellFormats && element.equals("xf")) {
              int id = Xml.number(r, "numFmtId", -1);
              Format f = Format.NUMBER;
              if (id >= 14 && id <= 17) f = Format.DATE;
              else if (id >= 18 && id <= 21) f = Format.TIME;
              else if (id == 22) f = Format.DATETIME;
              else if (id >= 164) f = custom.getOrDefault(id, Format.NUMBER);
              styles.add(f);
            }
          }

          @Override
          public void end(String element) {
            if (element.equals("cellXfs")) cellFormats = false;
          }
        });
  }

  /** What a number format of one's own shows. */
  private static Format format(String code) {
    boolean date =
        code.contains("DD") || code.contains("dd") || code.contains("YY") || code.contains("yy");
    boolean time = code.contains("HH") || code.contains("hh");
    if (date && time) {
      return code.contains("SS.000") || code.contains("ss.000")
          ? Format.DATETIME_MS
          : Format.DATETIME;
    }
    return date ? Format.DATE : time ? Format.TIME : Format.NUMBER;
  }

  @Override
  public String name() {
    return name;
  }

  @Override
  public Driver driver() {
    return driver;
  }

  @Override
  public List<Layer> layers() {
    return List.copyOf(sheets);
  }
}
