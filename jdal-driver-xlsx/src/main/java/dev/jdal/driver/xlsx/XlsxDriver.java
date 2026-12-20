package dev.jdal.driver.xlsx;

import dev.jdal.config.Config;
import dev.jdal.core.*;
import dev.jdal.vsi.Vsi;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Excel workbooks ({@code .xlsx}, {@code .xlsm}), as GDAL's XLSX driver reads them: one layer per
 * sheet. New workbooks can be written ({@link XlsxWriteDataset}); existing ones cannot be updated. {@code XLSX:path} forces the driver. Unlike GDAL's, it can make a geometry of
 * columns (see {@link GeometryColumns}).
 */
public final class XlsxDriver implements Driver {

  private static final Vsi VSI = Vsi.global();
  private static final String PREFIX = "XLSX:";
  private static final String WORKSHEET_TYPE =
      "application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml";

  @Override
  public String name() {
    return "XLSX";
  }

  @Override
  public String description() {
    return "MS Office Open XML spreadsheet";
  }

  @Override
  public List<String> extensions() {
    return List.of("xlsx", "xlsm");
  }

  private static boolean prefixed(String location) {
    return location.regionMatches(true, 0, PREFIX, 0, PREFIX.length());
  }

  @Override
  public boolean identify(OpenInfo info) {
    String location = info.location();
    if (prefixed(location)) return true;
    String extension = info.extension().replace("}", "");
    boolean named = extension.equals("xlsx") || extension.equals("xlsm");
    // a workbook that is already addressed as an archive
    if (location.startsWith("/vsizip/") || location.startsWith("/vsitar/")) return named;
    byte[] header = info.header();
    if (header.length <= 30 || !info.headerStartsWith("PK\u0003\u0004")) return false;
    int length = (header[26] & 0xFF) | (header[27] & 0xFF) << 8;
    if (30 + length > header.length) return false;
    String first = new String(header, 30, length, StandardCharsets.UTF_8);
    return first.startsWith("xl/")
        || first.startsWith("_rels/")
        || first.startsWith("docProps/")
        || first.equals("[Content_Types].xml")
        || named;
  }

  @Override
  public Dataset open(String location, boolean update, Map<String, String> options) {
    String path = Vsi.expandHome(prefixed(location) ? location.substring(5) : location);
    if (update) throw new JdalException("The XLSX driver cannot update files");
    String archive =
        path.startsWith("/vsizip/") || path.startsWith("/vsitar/")
            ? path
            : "/vsizip/{" + path + "}";
    try (InputStream in = VSI.newInputStream(archive + "/[Content_Types].xml")) {
      String types = new String(in.readNBytes(10 * 1024), StandardCharsets.UTF_8);
      if (!types.contains(WORKSHEET_TYPE)) {
        throw new JdalException(path + " is not an Excel workbook");
      }
    } catch (IOException e) {
      throw new JdalException("Cannot open " + path + ": " + e.getMessage(), e);
    }
    Options o = Options.of(options);
    String headers = o.get("HEADERS", Config.global().get("OGR_XLSX_HEADERS", ""));
    String types = o.get("FIELD_TYPES", Config.global().get("OGR_XLSX_FIELD_TYPES", ""));
    return Workbook.open(
        this,
        location,
        archive,
        headers,
        !types.equalsIgnoreCase("STRING"),
        GeometryColumns.of(o));
  }

  @Override
  public boolean canCreate() {
    return true;
  }

  @Override
  public Dataset create(String location, Map<String, String> options) {
    String path = Vsi.expandHome(prefixed(location) ? location.substring(5) : location);
    return new XlsxWriteDataset(this, location, path);
  }

  @Override
  public List<OptionDef> layerCreationOptions() {
    return List.of(
        OptionDef.choice(
            "GEOMETRY",
            "NONE",
            "How to write geometries",
            "NONE",
            "AS_WKT",
            "AS_XY",
            "AS_XYZ",
            "AS_YX"));
  }

  @Override
  public List<OptionDef> openOptions() {
    return List.of(
        OptionDef.choice(
            "HEADERS", "AUTO", "Whether the first row names the fields", "FORCE", "DISABLE", "AUTO"),
        OptionDef.choice(
            "FIELD_TYPES", "AUTO", "STRING reads every column as text", "STRING", "AUTO"),
        OptionDef.string("X_POSSIBLE_NAMES", "Columns holding the X coordinate (or longitude)"),
        OptionDef.string("Y_POSSIBLE_NAMES", "Columns holding the Y coordinate (or latitude)"),
        OptionDef.string("Z_POSSIBLE_NAMES", "Columns holding the Z coordinate"),
        OptionDef.string("GEOM_POSSIBLE_NAMES", "Columns holding WKT geometry"),
        OptionDef.bool("KEEP_GEOM_COLUMNS", true, "Keep the columns used to build the geometry"),
        OptionDef.string("SRS", "CRS of the coordinates, e.g. EPSG:25833"));
  }
}
