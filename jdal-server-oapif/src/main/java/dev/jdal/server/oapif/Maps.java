package dev.jdal.server.oapif;

import dev.jdal.core.Diagnostics;
import dev.jdal.core.JdalException;
import dev.jdal.core.Query;
import dev.jdal.expr.EvalSettings;
import dev.jdal.expr.Expression;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.geom.Envelope;
import dev.jdal.geom.Geometry;
import dev.jdal.geom.GeometryType;
import dev.jdal.srs.CoordinateTransformation;
import dev.jdal.srs.SpatialReference;
import dev.jdal.srs.TransformException;
import dev.jdal.styling.Converted;
import dev.jdal.styling.Graphic;
import dev.jdal.styling.LayerStyle;
import dev.jdal.styling.Paint;
import dev.jdal.styling.Rule;
import dev.jdal.styling.ScaleRange;
import dev.jdal.styling.Stroke;
import dev.jdal.styling.StyleSheet;
import dev.jdal.styling.Styles;
import dev.jdal.styling.Symbolizer;
import dev.jdal.styling.Unit;
import dev.jdal.styling.svg.Legend;
import dev.jdal.styling.svg.LegendOptions;
import dev.jdal.styling.svg.MapImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Features as SVG pictures in Web Mercator, and legends. Shared by those who read the same data, as
 * the styles are read once.
 */
final class Maps {

  static final String DEFAULT_STYLE = "default";

  static final int DEFAULT_WIDTH = 800;
  static final int ITEM_WIDTH = 400;
  static final int MAX_SIZE = 4096;

  private static final double EQUATOR = 40075016.686;
  private static final double RADIUS = 6378137;

  /** The latitude where Web Mercator ends. */
  private static final double MAX_LATITUDE = 85.0511;

  /** How far outside the picture a symbol can be and still reach into it, in pixels. */
  private static final int MARGIN = 32;

  private static final SpatialReference MERCATOR = SpatialReference.fromEpsg(3857);
  static final Crs MERCATOR_CRS = Crs.epsg(MERCATOR);

  /** The styles of a collection, by name, the default first. */
  private record Named(StyleSheet style, List<LayerStyle> layers) {}

  private final MapOptions options;
  private final Map<String, Map<String, Named>> loaded = new ConcurrentHashMap<>();

  Maps(MapOptions options) {
    this.options = options;
  }

  MapOptions options() {
    return options;
  }

  /**
   * How low a collection belongs in a map of several, higher being lower: 2 if its default style
   * fills areas, 1 if it draws lines, else 0. Judged by the style, since the geometry type of a
   * table often says nothing.
   */
  int depth(Collection c) {
    int depth = 0;
    for (LayerStyle layer : styles(c).values().iterator().next().layers()) {
      for (Rule rule : layer.rules()) {
        for (Symbolizer symbolizer : rule.symbolizers()) {
          if (symbolizer instanceof Symbolizer.Fill) return 2;
          if (symbolizer instanceof Symbolizer.Line) depth = 1;
        }
      }
    }
    return depth;
  }

  /**
   * Reads the styles of a collection, once.
   *
   * @throws JdalException if one cannot be read or is not about the collection
   */
  Map<String, Named> styles(Collection c) {
    return loaded.computeIfAbsent(c.id(), id -> load(c));
  }

  private Map<String, Named> load(Collection c) {
    Map<String, Named> styles = new LinkedHashMap<>();
    Map<String, String> files = options.styles().getOrDefault(c.id(), Map.of());
    files.forEach(
        (name, file) -> {
          // zoom levels become scales of the projection, as View.scaleDenominator measures them
          Converted<StyleSheet> read = Styles.read(file, 0);
          read.notes().stream()
              // exact here, as said above
              .filter(n -> !n.startsWith("zoom levels are turned into scales"))
              .forEach(n -> Diagnostics.warn("Style " + file + ": " + n));
          styles.put(name, new Named(read.value(), layers(read.value(), c, file)));
        });
    if (styles.isEmpty()) {
      StyleSheet plain = plain(c);
      styles.put(DEFAULT_STYLE, new Named(plain, plain.layers()));
    }
    return styles;
  }

  /** The layer styles named after the collection, or all of a style about one layer only. */
  private static List<LayerStyle> layers(StyleSheet style, Collection c, String file) {
    List<LayerStyle> own =
        style.layers().stream().filter(l -> c.id().equalsIgnoreCase(l.layer())).toList();
    if (!own.isEmpty()) return own;
    Set<String> names = new LinkedHashSet<>();
    style.layers().forEach(l -> names.add(String.valueOf(l.layer())));
    if (names.size() == 1) return style.layers();
    throw new JdalException(
        "Style " + file + " has no layer " + c.id() + ", but " + String.join(", ", names));
  }

  /** What is used without a configured style. */
  private static StyleSheet plain(Collection c) {
    Stroke white = Stroke.of("#ffffff", 1);
    Symbolizer point =
        new Symbolizer.Marker(
            Graphic.of(new Graphic.Mark("circle", Paint.of("#1f5fbf"), white), 7), Unit.PIXEL);
    Symbolizer line = new Symbolizer.Line(Stroke.of("#1f5fbf", 1.5), null, Unit.PIXEL);
    Symbolizer area =
        new Symbolizer.Fill(
            new Paint(Expression.literal("#1f5fbf"), Expression.literal(0.2), null),
            null,
            Unit.PIXEL);
    GeometryType type =
        c.hasGeometry() ? c.layer().type().geomFields().getFirst().type() : GeometryType.UNKNOWN;
    List<Symbolizer> symbolizers =
        switch (type) {
          case POINT, MULTIPOINT -> List.of(point);
          case LINESTRING, MULTILINESTRING -> List.of(line);
          case POLYGON, MULTIPOLYGON -> List.of(area, line);
          // a point symbol would be drawn on the lines and areas too
          default -> List.of(area, line, point);
        };
    Rule rule = new Rule(null, c.title(), null, ScaleRange.ALL, false, symbolizers);
    LayerStyle layer =
        new LayerStyle(c.id(), c.title(), LayerStyle.Matching.ALL, List.of(rule));
    return new StyleSheet(DEFAULT_STYLE, null, EvalSettings.OGR_SQL, List.of(layer));
  }

  private Named style(Collection c, String name) {
    Map<String, Named> styles = styles(c);
    if (name == null) return styles.values().iterator().next();
    Named style = styles.get(name);
    if (style == null) {
      throw ApiException.badParameter(
          "No style " + name + "; there is " + String.join(", ", styles.keySet()));
    }
    return style;
  }

  String legend(Collection c, String name, double scale) {
    Named named = style(c, name);
    StyleSheet own =
        new StyleSheet(
            named.style().name(), named.style().title(), named.style().settings(), named.layers());
    return Legend.write(own, LegendOptions.DEFAULT.atScale(scale)).value();
  }

  // ------------------------------------------------------------------ the picture

  /** What a picture shows: a box in Web Mercator, and its size in pixels. */
  record View(Envelope box, int width, int height) {

    /** Metres of the projection in a pixel. */
    double resolution() {
      return box.width() / width;
    }

    /**
     * The scale that picks rules: that of the projection, not of the ground, as GeoServer has it
     * and as zoom levels count. Very slightly less, so that a limit at exactly a zoom level of a web
     * map, which rounding would put on either side, behaves as in MapLibre.
     */
    double scaleDenominator() {
      return resolution() / Unit.OGC_PIXEL * 0.998;
    }

    double groundScaleDenominator() {
      double latitude = Math.atan(Math.sinh((box.minY() + box.maxY()) / 2 / RADIUS));
      return resolution() * Math.cos(latitude) / Unit.OGC_PIXEL;
    }

    double zoom() {
      return Math.log(EQUATOR / 512 / resolution()) / Math.log(2);
    }

    /** The box and what is near enough to reach into it. */
    Envelope reach() {
      double m = MARGIN * resolution();
      return new Envelope(box.minX() - m, box.minY() - m, box.maxX() + m, box.maxY() + m);
    }

    static View of(Envelope box, int width) {
      if (!(box.width() > 0 && box.height() > 0)) {
        throw ApiException.badParameter("The box of a picture needs a width and a height");
      }
      long height = Math.max(1, Math.round(width * box.height() / box.width()));
      if (height > MAX_SIZE) {
        throw ApiException.badParameter(
            "The picture would be " + height + " pixels high; the most is " + MAX_SIZE);
      }
      return new View(box, width, (int) height);
    }
  }

  /** A box in {@code from}, in Web Mercator; what is nearer the poles than it reaches is cut. */
  static Envelope mercator(Envelope box, SpatialReference from) {
    if (from.isSame(MERCATOR)) return box;
    if (from.isGeographic()) {
      box =
          new Envelope(
              box.minX(),
              Math.clamp(box.minY(), -MAX_LATITUDE, MAX_LATITUDE),
              box.maxX(),
              Math.clamp(box.maxY(), -MAX_LATITUDE, MAX_LATITUDE));
    }
    try {
      return Collection.project(box, from, MERCATOR);
    } catch (TransformException e) {
      throw ApiException.badParameter("The box cannot be shown in Web Mercator");
    }
  }

  /** The view of one feature: its box with room around it. */
  static View around(Collection c, Feature f, int width) {
    Geometry g = projected(c, f);
    if (g == null || g.isEmpty()) {
      throw ApiException.badParameter("The feature has no geometry to draw");
    }
    Envelope e = g.envelope();
    double size = Math.max(Math.max(e.width(), e.height()) * 1.2, 200);
    // at least half as high as wide, and no higher than wide
    double w = Math.max(e.width() * 1.2, size / 2);
    double h = Math.clamp(e.height() * 1.2, w / 2, w * 2);
    double x = (e.minX() + e.maxX()) / 2, y = (e.minY() + e.maxY()) / 2;
    return View.of(new Envelope(x - w / 2, y - h / 2, x + w / 2, y + h / 2), width);
  }

  private static Geometry projected(Collection c, Feature f) {
    try {
      Geometry g = c.geometry(f, MERCATOR_CRS);
      if (g == null || g.isEmpty()) return g;
      Envelope e = g.envelope();
      return Double.isFinite(e.minX() + e.minY() + e.maxX() + e.maxY()) ? g : null;
    } catch (TransformException e) {
      return null;
    }
  }

  /** The first {@code limit} features of {@code query}, drawn as seen in the view. */
  String draw(Collection c, Query query, View view, int limit, String styleName, String prefix) {
    Named named = style(c, styleName);
    double scale = view.scaleDenominator();
    // where no rule applies there is nothing to read
    boolean hidden = !shows(named, scale);
    List<Feature> features = List.of();
    if (!hidden) {
      try (Stream<Feature> s = c.layer().features(query.withLimit(limit + 1L), 0)) {
        features = s.toList();
      }
    }
    return draw(c, named, features, view, scale, limit, prefix, hidden);
  }

  /** One feature, which is drawn even where the style would hide it. */
  String draw(Collection c, Feature feature, View view, String styleName, String prefix) {
    Named named = style(c, styleName);
    double scale = view.scaleDenominator();
    if (!shows(named, scale)) scale = Double.NaN;
    return draw(c, named, List.of(feature), view, scale, 1, prefix, false);
  }

  private static boolean shows(Named named, double scale) {
    return named.layers().stream()
        .flatMap(l -> l.rules().stream())
        .anyMatch(r -> r.scales().contains(scale));
  }

  private String draw(
      Collection c,
      Named named,
      List<Feature> features,
      View view,
      double scale,
      int limit,
      String prefix,
      boolean hidden) {
    FeatureType type = c.layer().type();
    MapImage image =
        new MapImage(
            named.style(),
            named.layers(),
            type,
            new MapImage.Frame(
                view.box(),
                view.width(),
                view.height(),
                scale,
                view.groundScaleDenominator(),
                view.zoom(),
                prefix),
            note -> {});
    boolean truncated = features.size() > limit;
    int count = truncated ? limit : features.size();
    var field = c.layer().idField();
    for (Feature f : features.subList(0, count)) {
      Geometry g = projected(c, f);
      if (g == null) continue;
      // the id that items/{id} finds the feature by
      Object id =
          field.isPresent()
              ? f.get(type.requireFieldIndex(field.get()))
              : f.hasFid() ? f.fid() : null;
      image.add(f.withGeometry(g), id == null ? null : id.toString());
    }
    Map<String, Object> attributes = new LinkedHashMap<>();
    attributes.put("data-count", count);
    attributes.put("data-truncated", truncated);
    attributes.put("data-hidden", hidden);
    attributes.put("data-scale", Math.round(view.scaleDenominator()));
    return image.write(attributes);
  }
}
