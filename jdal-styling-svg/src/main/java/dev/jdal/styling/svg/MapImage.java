package dev.jdal.styling.svg;

import dev.jdal.expr.EvalContext;
import dev.jdal.expr.EvalSettings;
import dev.jdal.expr.EvalSettings.FieldRule;
import dev.jdal.expr.EvalSettings.TypeRule;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.geom.CoordinateSequence;
import dev.jdal.geom.Envelope;
import dev.jdal.geom.Geometry;
import dev.jdal.geom.GeometryCollection;
import dev.jdal.geom.LineString;
import dev.jdal.geom.MultiLineString;
import dev.jdal.geom.MultiPoint;
import dev.jdal.geom.MultiPolygon;
import dev.jdal.geom.Point;
import dev.jdal.geom.Polygon;
import dev.jdal.styling.LayerMatcher;
import dev.jdal.styling.LayerStyle;
import dev.jdal.styling.Placement;
import dev.jdal.styling.Rule;
import dev.jdal.styling.StyleSheet;
import dev.jdal.styling.Symbolizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Features drawn with a style as one SVG document, for instance to lay over a background map. Each
 * layer style is a pass of its own over the features; within it a feature is drawn by its rules in
 * order, in a group carrying its id. Labels come on top, and may overlap. A point symbol of a line
 * or an area is drawn at a point of it; an offset of a line is not drawn.
 *
 * <p>Not safe for use by several threads.
 */
public final class MapImage {

  /**
   * What is drawn.
   *
   * @param bounds the area shown, in the projected coordinates of the features, x to the east
   * @param width in pixels, as {@code height}
   * @param scaleDenominator picks the rules that apply; NaN for all of them
   * @param groundScaleDenominator the scale on the ground, for sizes given in ground units; it
   *     differs from the former where the projection stretches
   * @param zoom for values that depend on the zoom level, as MapLibre counts it
   * @param idPrefix what ids in the document start with; several documents in one page need
   *     different ones
   */
  public record Frame(
      Envelope bounds,
      int width,
      int height,
      double scaleDenominator,
      double groundScaleDenominator,
      double zoom,
      String idPrefix) {}

  /** What is written in one go, over what came before it. */
  private record Sheet(Svg body, Symbols symbols) {}

  /** A layer style, with a sheet for each symbolizer or one for all, in drawing order. */
  private record Pass(LayerStyle style, LayerMatcher matcher, Map<Long, Sheet> sheets) {}

  private final Frame frame;
  private final Consumer<String> notes;
  private final Values values;
  private final List<Pass> passes = new ArrayList<>();
  private final Svg definitions = new Svg();
  private final Svg labels = new Svg();
  private final Symbols labelSymbols;
  /** The ids of the point symbols defined, by what they look like. */
  private final Map<String, String> symbols = new HashMap<>();

  private int paths;

  /**
   * @param layers the layer styles of {@code style} that are about these features, in drawing order
   * @param type of the features
   * @param notes told of what is not drawn as the style says
   */
  public MapImage(
      StyleSheet style,
      List<LayerStyle> layers,
      FeatureType type,
      Frame frame,
      Consumer<String> notes) {
    this.frame = frame;
    this.notes = notes;
    // a picture is better than an error: what the features lack is missing, what cannot be compared
    // does not match
    EvalSettings settings = style.settings().withMissingField(FieldRule.AS_NULL);
    if (settings.mismatch() == TypeRule.ERROR) settings = settings.withMismatch(TypeRule.NO_MATCH);
    this.values =
        Values.drawing(
            settings, new EvalContext(frame.scaleDenominator(), frame.zoom()), notes);
    for (LayerStyle layer : layers) {
      passes.add(
          new Pass(layer, LayerMatcher.of(layer, type, settings, notes), new TreeMap<>()));
    }
    this.labelSymbols = new Symbols(labels, frame.groundScaleDenominator(), notes);
  }

  /**
   * Draws a feature.
   *
   * @param id written with what is drawn of it, or null
   */
  public void add(Feature feature, String id) {
    Geometry geometry = feature.geometry();
    if (geometry == null || geometry.isEmpty()) return;
    Parts parts = new Parts();
    parts.add(geometry);
    Values v = values.of(feature);
    for (int p = 0; p < passes.size(); p++) {
      Pass pass = passes.get(p);
      List<Rule> rules = pass.matcher().rules(feature, frame.scaleDenominator());
      if (rules.isEmpty()) continue;
      if (pass.style().order() == LayerStyle.Order.BY_FEATURE) {
        Sheet sheet = sheet(pass, p, 0);
        sheet.body().start("g", "data-id", id);
        for (Rule rule : rules) {
          for (Symbolizer s : rule.symbolizers()) draw(sheet, s, parts, v, id);
        }
        sheet.body().end();
      } else {
        for (Rule rule : rules) {
          long number = position(pass.style().rules(), rule);
          for (int i = 0; i < rule.symbolizers().size(); i++) {
            Sheet sheet = sheet(pass, p, number << 32 | i);
            sheet.body().start("g", "data-id", id);
            draw(sheet, rule.symbolizers().get(i), parts, v, id);
            sheet.body().end();
          }
        }
      }
    }
  }

  private static int position(List<Rule> rules, Rule rule) {
    for (int i = 0; i < rules.size(); i++) {
      if (rules.get(i) == rule) return i;
    }
    throw new IllegalStateException("A rule of another layer style");
  }

  private Sheet sheet(Pass pass, int number, long key) {
    return pass.sheets()
        .computeIfAbsent(
            key,
            k -> {
              Svg body = new Svg();
              String prefix = frame.idPrefix() + number + "-" + pass.sheets().size() + "-";
              return new Sheet(
                  body,
                  new Symbols(body, frame.groundScaleDenominator(), notes).prefixed(prefix));
            });
  }

  /**
   * The document.
   *
   * @param attributes more attributes of the root element
   */
  public String write(Map<String, ?> attributes) {
    Svg svg = new Svg();
    List<Object> root =
        new ArrayList<>(
            List.of(
                "xmlns",
                "http://www.w3.org/2000/svg",
                "width",
                frame.width(),
                "height",
                frame.height(),
                "viewBox",
                "0 0 " + frame.width() + " " + frame.height(),
                "font-family",
                "sans-serif"));
    attributes.forEach(
        (name, value) -> {
          root.add(name);
          root.add(value);
        });
    svg.start("svg", root.toArray());
    String defined = definitions.toString();
    if (!defined.isEmpty()) {
      svg.start("defs");
      svg.raw(defined);
      svg.end();
    }
    for (Pass pass : passes) {
      for (Sheet sheet : pass.sheets().values()) svg.raw(sheet.body().toString());
    }
    svg.raw(labels.toString());
    svg.end();
    return svg.toString();
  }

  // ------------------------------------------------------------------ geometry

  /** A geometry as points, lines and areas, in pixels: x and y one after the other. */
  private final class Parts {
    final List<double[]> points = new ArrayList<>();
    final List<double[]> lines = new ArrayList<>();
    final List<List<double[]>> areas = new ArrayList<>();

    void add(Geometry g) {
      switch (g) {
        case Point p -> {
          if (!p.isEmpty()) points.add(new double[] {x(p.x()), y(p.y())});
        }
        case LineString l -> {
          if (!l.isEmpty()) lines.add(pixels(l.coordinates()));
        }
        case Polygon p -> {
          if (!p.isEmpty()) areas.add(p.rings().stream().map(this::pixels).toList());
        }
        case MultiPoint m -> m.parts().forEach(this::add);
        case MultiLineString m -> m.parts().forEach(this::add);
        case MultiPolygon m -> m.parts().forEach(this::add);
        case GeometryCollection c -> c.parts().forEach(this::add);
      }
    }

    private double x(double east) {
      return (east - frame.bounds().minX()) * frame.width() / frame.bounds().width();
    }

    private double y(double north) {
      return (frame.bounds().maxY() - north) * frame.height() / frame.bounds().height();
    }

    private double[] pixels(CoordinateSequence c) {
      double[] xy = new double[c.size() * 2];
      for (int i = 0; i < c.size(); i++) {
        xy[2 * i] = x(c.x(i));
        xy[2 * i + 1] = y(c.y(i));
      }
      return xy;
    }

    /** Where a point symbol or a label of each part goes. */
    List<double[]> anchors() {
      List<double[]> at = new ArrayList<>(points);
      for (double[] line : lines) at.add(middle(line));
      for (List<double[]> area : areas) at.add(centre(area.getFirst()));
      return at;
    }
  }

  /** Halfway along a line. */
  private static double[] middle(double[] line) {
    double length = 0;
    for (int i = 2; i < line.length; i += 2) {
      length += Math.hypot(line[i] - line[i - 2], line[i + 1] - line[i - 1]);
    }
    double left = length / 2;
    for (int i = 2; i < line.length; i += 2) {
      double part = Math.hypot(line[i] - line[i - 2], line[i + 1] - line[i - 1]);
      if (part >= left && part > 0) {
        double t = left / part;
        return new double[] {
          line[i - 2] + t * (line[i] - line[i - 2]), line[i - 1] + t * (line[i + 1] - line[i - 1])
        };
      }
      left -= part;
    }
    return new double[] {line[0], line[1]};
  }

  /** The centre of what a ring encloses. */
  private static double[] centre(double[] ring) {
    double area = 0, x = 0, y = 0;
    // from the first point, to keep precision
    for (int i = 2; i < ring.length; i += 2) {
      double ax = ring[i - 2] - ring[0], ay = ring[i - 1] - ring[1];
      double bx = ring[i] - ring[0], by = ring[i + 1] - ring[1];
      double cross = ax * by - bx * ay;
      area += cross;
      x += (ax + bx) * cross;
      y += (ay + by) * cross;
    }
    if (Math.abs(area) < 1e-9) return middle(ring);
    return new double[] {ring[0] + x / (3 * area), ring[1] + y / (3 * area)};
  }

  /** Path data, to a tenth of a pixel; points that fall together are written once. */
  private static void trace(StringBuilder d, double[] xy, boolean close) {
    long lastX = Long.MIN_VALUE, lastY = Long.MIN_VALUE;
    int end = close ? xy.length - 2 : xy.length;
    for (int i = 0; i < end; i += 2) {
      long x = Math.round(xy[i] * 10), y = Math.round(xy[i + 1] * 10);
      if (x == lastX && y == lastY) continue;
      d.append(i == 0 ? 'M' : 'L').append(tenths(x)).append(' ').append(tenths(y));
      lastX = x;
      lastY = y;
    }
    if (close) d.append('Z');
  }

  private static String tenths(long n) {
    return n % 10 == 0 ? Long.toString(n / 10) : Double.toString(n / 10.0);
  }

  // ------------------------------------------------------------------ symbolizers

  private void draw(Sheet sheet, Symbolizer symbolizer, Parts parts, Values v, String id) {
    Svg svg = sheet.body();
    Symbols paint = sheet.symbols();
    switch (symbolizer) {
      case Symbolizer.Fill f -> {
        for (List<double[]> area : parts.areas) {
          List<Object> attributes = new ArrayList<>(paint.fill(f.fill(), v, f.unit()));
          attributes.addAll(paint.stroke(f.outline(), v, f.unit()));
          StringBuilder d = new StringBuilder();
          for (double[] ring : area) trace(d, ring, true);
          svg.empty("path", Symbols.join(attributes, "fill-rule", "evenodd", "d", d.toString()));
        }
      }
      case Symbolizer.Line l -> {
        if (l.offset() != null && v.number(l.offset(), 0) != 0) {
          notes.accept("the offset of a line is not drawn");
        }
        StringBuilder d = new StringBuilder();
        for (double[] line : parts.lines) trace(d, line, false);
        for (List<double[]> area : parts.areas) {
          for (double[] ring : area) trace(d, ring, true);
        }
        if (!d.isEmpty()) {
          List<Object> attributes = paint.stroke(l.stroke(), v, l.unit());
          svg.empty("path", Symbols.join(attributes, "fill", "none", "d", d.toString()));
        }
      }
      case Symbolizer.Marker m -> {
        String look = paint.drawn(m.graphic(), v, m.unit());
        String name = symbols.get(look);
        if (name == null) {
          name = frame.idPrefix() + "s" + (symbols.size() + 1);
          symbols.put(look, name);
          definitions.start("g", "id", name);
          definitions.raw(look);
          definitions.end();
        }
        for (double[] at : parts.anchors()) {
          svg.empty("use", "href", "#" + name, "x", round(at[0]), "y", round(at[1]));
        }
      }
      case Symbolizer.Text t -> label(t, parts, v, id);
    }
  }

  private static double round(double d) {
    return Math.round(d * 10) / 10.0;
  }

  private void label(Symbolizer.Text t, Parts parts, Values v, String id) {
    Object value = v.get(t.label(), "");
    // a number stored as real that is whole reads better without its fraction
    String text =
        value instanceof Double d && d == Math.rint(d)
            ? Svg.number(d)
            : String.valueOf(value).strip();
    if (text.isEmpty()) return;
    List<Object> look = new ArrayList<>();
    look.addAll(
        List.of(
            "font-size",
            labelSymbols.pixels(v.number(t.font().size(), 10), t.unit()),
            "fill",
            Values.color(t.fill(), v, "#000000")));
    if (!t.font().families().isEmpty()) {
      look.addAll(List.of("font-family", String.join(", ", t.font().families())));
    }
    if (!t.font().style().equals("normal")) look.addAll(List.of("font-style", t.font().style()));
    if (!t.font().weight().equals("normal")) {
      look.addAll(List.of("font-weight", t.font().weight()));
    }
    if (t.halo() != null) {
      look.addAll(
          List.of(
              "stroke",
              v.text(t.halo().fill().color(), "#ffffff"),
              "stroke-width",
              2 * labelSymbols.pixels(v.number(t.halo().radius(), 1), t.unit()),
              "paint-order",
              "stroke"));
    }
    labels.start("g", "data-id", id);
    switch (t.placement()) {
      case Placement.AtPoint p -> {
        for (double[] at : parts.anchors()) {
          double x = round(at[0] + p.displacementX()), y = round(at[1] - p.displacementY());
          labels.start(
              "text",
              Symbols.join(
                  look,
                  "x",
                  x,
                  "y",
                  y,
                  "text-anchor",
                  p.anchorX() < 0.25 ? "start" : p.anchorX() > 0.75 ? "end" : "middle",
                  "dominant-baseline",
                  p.anchorY() < 0.25
                      ? "alphabetic"
                      : p.anchorY() > 0.75 ? "hanging" : "central",
                  "transform",
                  p.rotation() == 0
                      ? null
                      : "rotate(" + Svg.number(p.rotation()) + " " + x + " " + y + ")"));
          labels.text(text);
          labels.end();
        }
      }
      case Placement.AlongLine along -> {
        for (double[] line : parts.lines) {
          String name = frame.idPrefix() + "t" + ++paths;
          StringBuilder d = new StringBuilder();
          // from left to right, to be read the right way up
          trace(d, line[0] <= line[line.length - 2] ? line : reversed(line), false);
          definitions.empty("path", "id", name, "d", d.toString());
          labels.start("text", Symbols.join(look, "text-anchor", "middle"));
          labels.start(
              "textPath", "href", "#" + name, "startOffset", "50%");
          labels.start("tspan", "dy", -along.offset());
          labels.text(text);
          labels.end();
          labels.end();
          labels.end();
        }
      }
    }
    labels.end();
  }

  private static double[] reversed(double[] xy) {
    double[] back = new double[xy.length];
    for (int i = 0; i < xy.length; i += 2) {
      back[i] = xy[xy.length - 2 - i];
      back[i + 1] = xy[xy.length - 1 - i];
    }
    return back;
  }
}
