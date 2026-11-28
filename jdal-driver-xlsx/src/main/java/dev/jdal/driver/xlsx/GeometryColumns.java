package dev.jdal.driver.xlsx;

import dev.jdal.core.Diagnostics;
import dev.jdal.core.JdalException;
import dev.jdal.core.Options;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.GeomFieldDefn;
import dev.jdal.geom.Dimension;
import dev.jdal.geom.Geometry;
import dev.jdal.geom.GeometryType;
import dev.jdal.geom.Point;
import dev.jdal.geom.Wkt;
import dev.jdal.srs.SpatialReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Makes a geometry of columns of a sheet, with the open options of the CSV driver: coordinates in
 * {@code X_POSSIBLE_NAMES}, {@code Y_POSSIBLE_NAMES} and {@code Z_POSSIBLE_NAMES}, or WKT in {@code
 * GEOM_POSSIBLE_NAMES}. A sheet without such columns has no geometry. GDAL's XLSX driver leaves
 * this to other tools.
 *
 * @param x patterns for the name of the x column, or null; likewise the others
 * @param keep whether the coordinate columns stay fields
 * @param srs the CRS of the coordinates, which a spreadsheet cannot say, or null
 */
record GeometryColumns(
    String x, String y, String z, String wkt, boolean keep, SpatialReference srs) {

  static GeometryColumns of(Options o) {
    String x = o.get("X_POSSIBLE_NAMES"), y = o.get("Y_POSSIBLE_NAMES");
    String z = o.get("Z_POSSIBLE_NAMES"), wkt = o.get("GEOM_POSSIBLE_NAMES");
    if ((x == null) != (y == null)) {
      throw new JdalException("X_POSSIBLE_NAMES and Y_POSSIBLE_NAMES go together");
    }
    if (z != null && x == null) {
      throw new JdalException("Z_POSSIBLE_NAMES needs X_POSSIBLE_NAMES and Y_POSSIBLE_NAMES");
    }
    if (x != null && wkt != null) {
      throw new JdalException("Give coordinate columns or GEOM_POSSIBLE_NAMES, not both");
    }
    SpatialReference srs = null;
    if (o.has("SRS")) {
      if (x == null && wkt == null) {
        throw new JdalException("SRS needs columns to make a geometry of");
      }
      try {
        srs = SpatialReference.fromUserInput(o.get("SRS"));
      } catch (IllegalArgumentException e) {
        throw new JdalException("Unknown SRS: " + o.get("SRS"), e);
      }
    }
    return new GeometryColumns(x, y, z, wkt, o.bool("KEEP_GEOM_COLUMNS", true), srs);
  }

  /** A sheet's schema and features. */
  record Table(FeatureType type, List<Feature> features) {}

  Table apply(Table sheet) {
    if (x == null && wkt == null) return sheet;
    FeatureType type = sheet.type();
    if (type.fields().isEmpty()) return sheet;
    int xi = find(type, x), yi = find(type, y), wi = find(type, wkt);
    if (wkt != null ? wi < 0 : xi < 0 || yi < 0 || xi == yi) {
      Diagnostics.warn(
          "Sheet "
              + type.name()
              + " has no columns called "
              + (wkt != null ? wkt : x + " and " + y)
              + " and gets no geometry; its columns are "
              + String.join(", ", type.fields().stream().map(FieldDefn::name).toList()));
      return sheet;
    }
    int zi = xi < 0 ? -1 : find(type, z);

    List<FieldDefn> fields = new ArrayList<>();
    List<Integer> kept = new ArrayList<>();
    for (int i = 0; i < type.fields().size(); i++) {
      // a WKT column stays a field, as in CSV
      if (keep || i != xi && i != yi && i != zi) {
        fields.add(type.fields().get(i));
        kept.add(i);
      }
    }
    GeomFieldDefn geometry =
        new GeomFieldDefn(
            "",
            wi >= 0 ? GeometryType.UNKNOWN : GeometryType.POINT,
            zi >= 0 ? Dimension.XYZ : Dimension.XY,
            srs,
            true);
    FeatureType out = new FeatureType(type.name(), fields, List.of(geometry));

    List<Feature> features = new ArrayList<>(sheet.features().size());
    List<Long> bad = new ArrayList<>(); // rows whose cells make no geometry
    for (Feature f : sheet.features()) {
      Geometry g = null;
      try {
        g = wi >= 0 ? parse(f.get(wi)) : point(f, xi, yi, zi);
      } catch (IllegalArgumentException e) {
        bad.add(f.fid());
      }
      List<Object> values = new ArrayList<>(kept.size());
      for (int i : kept) values.add(f.get(i));
      features.add(new Feature(out, f.fid(), values, java.util.Collections.singletonList(g)));
    }
    if (!bad.isEmpty()) {
      Diagnostics.warn(
          "Sheet "
              + type.name()
              + ": "
              + bad.size()
              + " row(s) have no geometry because their cells are not "
              + (wi >= 0 ? "WKT" : "numbers")
              + ", first row "
              + bad.getFirst());
    }
    return new Table(out, features);
  }

  /** The first column whose name matches one of the patterns, which may have {@code *}. */
  private static int find(FeatureType type, String patterns) {
    if (patterns == null) return -1;
    for (String glob : patterns.split(",")) {
      Pattern p =
          Pattern.compile(
              Pattern.quote(glob.strip().toLowerCase(Locale.ROOT)).replace("*", "\\E.*\\Q"));
      for (int i = 0; i < type.fields().size(); i++) {
        if (p.matcher(type.fields().get(i).name().strip().toLowerCase(Locale.ROOT)).matches()) {
          return i;
        }
      }
    }
    return -1;
  }

  /** Null if a coordinate is missing. */
  private static Geometry point(Feature f, int xi, int yi, int zi) {
    Double x = number(f.get(xi)), y = number(f.get(yi));
    Double z = zi < 0 ? null : number(f.get(zi));
    if (x == null || y == null) return null;
    return z == null ? Point.xy(x, y) : Point.xyz(x, y, z);
  }

  /** The coordinate in a cell, also as text with a decimal comma; null if empty. */
  private static Double number(Object value) {
    if (value == null) return null;
    double d;
    if (value instanceof Number n) {
      d = n.doubleValue();
    } else if (value instanceof String s) {
      if (s.isBlank()) return null;
      d = Double.parseDouble(s.strip().replace(',', '.'));
    } else {
      throw new IllegalArgumentException("not a number: " + value);
    }
    if (!Double.isFinite(d)) throw new IllegalArgumentException("not a coordinate: " + value);
    return d;
  }

  private static Geometry parse(Object value) {
    if (value == null || value.toString().isBlank()) return null;
    return Wkt.read(value.toString().strip());
  }
}
