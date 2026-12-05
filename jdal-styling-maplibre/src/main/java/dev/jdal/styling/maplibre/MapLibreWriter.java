package dev.jdal.styling.maplibre;

import static dev.jdal.styling.maplibre.Expressions.list;

import dev.jdal.expr.Expression;
import dev.jdal.json.Json;
import dev.jdal.styling.Converted;
import dev.jdal.styling.Font;
import dev.jdal.styling.Graphic;
import dev.jdal.styling.LayerStyle;
import dev.jdal.styling.Paint;
import dev.jdal.styling.Placement;
import dev.jdal.styling.Rule;
import dev.jdal.styling.ScaleRange;
import dev.jdal.styling.Stroke;
import dev.jdal.styling.StyleSheet;
import dev.jdal.styling.Symbolizer;
import dev.jdal.styling.Unit;
import dev.jdal.styling.WriteOptions;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Each symbolizer of each rule becomes a MapLibre layer. */
final class MapLibreWriter {

  /** The length of the equator, in metres. */
  private static final double EQUATOR = 40075016.686;

  private static final String TRANSPARENT = "rgba(0,0,0,0)";

  private final StyleSheet style;
  private final WriteOptions options;
  private final Set<String> notes = new LinkedHashSet<>();
  private final List<Object> layers = new ArrayList<>();
  private final Set<String> ids = new LinkedHashSet<>();
  private String where = "";
  private boolean text;

  MapLibreWriter(StyleSheet style, WriteOptions options) {
    this.style = style;
    this.options = options;
  }

  Converted<byte[]> write() {
    Map<String, Object> sources = new LinkedHashMap<>();
    for (LayerStyle layer : style.layers()) {
      String name = layer.layer() == null ? "features" : layer.layer();
      String data = options.source() == null ? "{layer}.geojson" : options.source();
      sources.put(name, map("type", "geojson", "data", data.replace("{layer}", name)));
      layer(name, layer);
    }
    Map<String, Object> root = map("version", 8);
    if (style.name() != null) root.put("name", style.name());
    root.put("sources", sources);
    if (text) {
      root.put("glyphs", "glyphs/{fontstack}/{range}.pbf");
      notes.add("labels need glyphs: set \"glyphs\" to where they are served");
    }
    root.put("layers", layers);
    byte[] bytes = Json.write(Json.of(root)).getBytes(StandardCharsets.UTF_8);
    return new Converted<>(bytes, new ArrayList<>(notes));
  }

  private static Map<String, Object> map(Object... pairs) {
    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], pairs[i + 1]);
    return map;
  }

  private void note(String message) {
    notes.add(where + message);
  }

  private void layer(String source, LayerStyle layer) {
    Expressions expressions =
        new Expressions(style.settings(), options.types().get(source), this::note);
    for (int i = 0; i < layer.rules().size(); i++) {
      Rule rule = layer.rules().get(i);
      String name = rule.name() != null ? rule.name() : rule.title();
      where =
          "layer "
              + source
              + ", rule "
              + (name == null ? String.valueOf(i + 1) : "\"" + name + "\"")
              + ": ";
      try {
        Object filter = filter(layer, i, expressions);
        if (Boolean.FALSE.equals(filter)) {
          note("the filter can never hold; rule left out");
          continue;
        }
        for (Symbolizer s : rule.symbolizers()) {
          symbolizer(source, rule, i, filter, s, expressions);
        }
      } catch (Expressions.Unsupported u) {
        note("MapLibre cannot express " + u.getMessage() + "; rule left out");
      }
    }
    where = "";
  }

  /** The rule's own filter, and what the matching of the layer style adds to it. */
  private Object filter(LayerStyle layer, int index, Expressions expressions) {
    Rule rule = layer.rules().get(index);
    List<Object> parts = new ArrayList<>();
    if (rule.filter() != null) parts.add(expressions.condition(rule.filter(), true));
    boolean first = layer.matching() == LayerStyle.Matching.FIRST;
    for (int i = 0; i < layer.rules().size(); i++) {
      Rule other = layer.rules().get(i);
      boolean excluded = i != index && !other.isElse() && (rule.isElse() || first && i < index);
      if (!excluded) continue;
      if (!other.scales().equals(rule.scales()) && !other.scales().equals(ScaleRange.ALL)) {
        note("rules it excludes have other scale ranges, which is not accounted for");
      }
      if (other.filter() == null) return false;
      Object holds = expressions.condition(other.filter(), true);
      if (Boolean.TRUE.equals(holds)) return false;
      if (!Boolean.FALSE.equals(holds)) parts.add(list("!", holds));
    }
    parts.removeIf(Boolean.TRUE::equals);
    if (parts.contains(false)) return false;
    if (parts.isEmpty()) return null;
    if (parts.size() == 1) return parts.getFirst();
    List<Object> all = list((Object) "all");
    all.addAll(parts);
    return all;
  }

  private double zoom(double scaleDenominator) {
    double metresPerPixel = scaleDenominator * Unit.OGC_PIXEL;
    double z =
        Math.log(Math.cos(Math.toRadians(options.latitude())) * EQUATOR / 512 / metresPerPixel)
            / Math.log(2);
    return Math.round(Math.clamp(z, 0, 24) * 100) / 100.0;
  }

  private void add(
      String source,
      Rule rule,
      int index,
      Object filter,
      String type,
      Map<String, Object> layout,
      Map<String, Object> paint) {
    String id = source + "-" + (index + 1) + "-" + type;
    for (int n = 2; !ids.add(id); n++) id = source + "-" + (index + 1) + "-" + type + "-" + n;
    Map<String, Object> layer = map("id", id, "type", type, "source", source);
    String title = rule.title() != null ? rule.title() : rule.name();
    if (title != null) layer.put("metadata", map("title", title));
    ScaleRange scales = rule.scales();
    if (scales.max() != Double.POSITIVE_INFINITY) layer.put("minzoom", zoom(scales.max()));
    if (scales.min() > 0) layer.put("maxzoom", zoom(scales.min()));
    if (filter != null) layer.put("filter", filter);
    if (!layout.isEmpty()) layer.put("layout", layout);
    if (!paint.isEmpty()) layer.put("paint", paint);
    layers.add(layer);
  }

  /** A size or width in pixels. */
  private Object length(Expression e, Unit unit, double factor, Expressions expressions) {
    Object value = expressions.value(e, 1);
    boolean ground = unit == Unit.METRE || unit == Unit.FOOT;
    Double constant = null;
    if (value instanceof Number n) constant = n.doubleValue();
    if (value instanceof String s) {
      try {
        constant = Double.valueOf(s);
      } catch (NumberFormatException x) {
        note("not a number: " + s);
        return 1;
      }
    }
    if (ground) {
      if (constant == null) {
        note("sizes in ground units that depend on the feature are written as pixels");
      } else {
        double metres = constant * factor * (unit == Unit.FOOT ? 0.3048 : 1);
        double atZero =
            metres / (Math.cos(Math.toRadians(options.latitude())) * EQUATOR / 512);
        return list(
            "interpolate",
            list("exponential", 2),
            list("zoom"),
            0,
            atZero,
            24,
            atZero * (1 << 24));
      }
    }
    double scale = factor * (ground ? 1 : unit.toPixels(1, Double.NaN));
    if (constant != null) return constant * scale;
    Object number = list("to-number", value);
    return scale == 1 ? number : list("*", scale, number);
  }

  private static Object times(Object a, Object b) {
    if (Double.valueOf(1).equals(a)) return b;
    if (Double.valueOf(1).equals(b)) return a;
    if (a instanceof Number x && b instanceof Number y) return x.doubleValue() * y.doubleValue();
    return list("*", a, b);
  }

  private Object number(Expression e, Expressions expressions) {
    Object value = e == null ? 1.0 : expressions.value(e, 1);
    if (!(value instanceof String s)) return value;
    try {
      return Double.valueOf(s.strip());
    } catch (NumberFormatException x) {
      note("not a number: " + s);
      return 1.0;
    }
  }

  private void symbolizer(
      String source,
      Rule rule,
      int index,
      Object filter,
      Symbolizer symbolizer,
      Expressions x) {
    switch (symbolizer) {
      case Symbolizer.Marker m -> marker(source, rule, index, filter, m, x);
      case Symbolizer.Line l -> {
        Map<String, Object> layout = map();
        Map<String, Object> paint = line(l.stroke(), l.unit(), layout, x);
        if (l.offset() != null) {
          // to the right in MapLibre; negated within, as zoom must stay at the top
          paint.put("line-offset", length(l.offset(), l.unit(), -1, x));
        }
        add(source, rule, index, filter, "line", layout, paint);
      }
      case Symbolizer.Fill f -> {
        if (f.fill() != null) {
          Paint fill = f.fill();
          Map<String, Object> paint = map();
          paint.put("fill-color", x.value(fill.color(), "#808080"));
          paint.put("fill-opacity", number(fill.opacity(), x));
          if (fill.pattern() != null) {
            note("a fill pattern needs a sprite image; drawn as a faint plain colour");
            if (fill.pattern().source() instanceof Graphic.Mark mark) {
              Paint ink =
                  mark.stroke() != null
                      ? new Paint(mark.stroke().color(), mark.stroke().opacity(), null)
                      : mark.fill();
              if (ink != null) paint.put("fill-color", x.value(ink.color(), "#808080"));
            }
            paint.put("fill-opacity", times(0.3, number(fill.opacity(), x)));
          }
          add(source, rule, index, filter, "fill", map(), paint);
        }
        if (f.outline() != null) {
          Map<String, Object> layout = map();
          Map<String, Object> paint = line(f.outline(), f.unit(), layout, x);
          add(source, rule, index, filter, "line", layout, paint);
        }
      }
      case Symbolizer.Text t -> label(source, rule, index, filter, t, x);
    }
  }

  private Map<String, Object> line(
      Stroke stroke, Unit unit, Map<String, Object> layout, Expressions x) {
    Map<String, Object> paint = map();
    paint.put("line-color", x.value(stroke.color(), "#000000"));
    paint.put("line-opacity", number(stroke.opacity(), x));
    Object width = length(stroke.width(), unit, 1, x);
    paint.put("line-width", width);
    if (!stroke.dashes().isEmpty()) {
      // MapLibre measures dashes in line widths
      if (width instanceof Number w && w.doubleValue() > 0) {
        double pixels = unit.toPixels(1, Double.NaN);
        paint.put(
            "line-dasharray",
            list(
                "literal",
                stroke.dashes().stream().map(d -> d * pixels / w.doubleValue()).toList()));
      } else {
        note("dashes of a line of varying width are left out");
      }
    }
    if (stroke.dashOffset() != 0) note("the dash offset is left out");
    if (stroke.pattern() != null) note("a graphic along a line is left out");
    if (stroke.cap() != null) layout.put("line-cap", stroke.cap());
    if (stroke.join() != null) layout.put("line-join", stroke.join());
    return paint;
  }

  private void marker(
      String source,
      Rule rule,
      int index,
      Object filter,
      Symbolizer.Marker marker,
      Expressions x) {
    Graphic g = marker.graphic();
    Map<String, Object> paint = map();
    Object translate =
        g.displacementX() == 0 && g.displacementY() == 0
            ? null
            : list("literal", list(g.displacementX(), -g.displacementY()));
    if (g.source() instanceof Graphic.External image) {
      String href = image.href();
      String icon = href.substring(href.lastIndexOf('/') + 1).replaceFirst("\\.[^.]*$", "");
      note("the image " + href + " must be in the sprite as \"" + icon + "\", in its size");
      Map<String, Object> layout = map("icon-image", icon, "icon-allow-overlap", true);
      if (g.rotation() != null) layout.put("icon-rotate", number(g.rotation(), x));
      paint.put("icon-opacity", number(g.opacity(), x));
      if (translate != null) paint.put("icon-translate", translate);
      add(source, rule, index, filter, "symbol", layout, paint);
      return;
    }
    Graphic.Mark mark = (Graphic.Mark) g.source();
    if (!mark.shape().equals("circle")) {
      note(
          "the mark "
              + mark.shape()
              + " is drawn as a circle: other shapes need a sprite image");
    }
    paint.put("circle-radius", length(g.size(), marker.unit(), 0.5, x));
    Object opacity = number(g.opacity(), x);
    if (mark.fill() != null) {
      paint.put("circle-color", x.value(mark.fill().color(), "#808080"));
      paint.put("circle-opacity", times(number(mark.fill().opacity(), x), opacity));
    } else {
      paint.put("circle-color", TRANSPARENT);
    }
    if (mark.stroke() != null) {
      paint.put("circle-stroke-color", x.value(mark.stroke().color(), "#000000"));
      paint.put("circle-stroke-opacity", times(number(mark.stroke().opacity(), x), opacity));
      paint.put("circle-stroke-width", length(mark.stroke().width(), marker.unit(), 1, x));
    }
    if (translate != null) paint.put("circle-translate", translate);
    add(source, rule, index, filter, "circle", map(), paint);
  }

  private static String anchor(Placement.AtPoint p) {
    // the part of the label that is at the point
    String vertical = p.anchorY() < 0.25 ? "bottom" : p.anchorY() > 0.75 ? "top" : "";
    String horizontal = p.anchorX() < 0.25 ? "left" : p.anchorX() > 0.75 ? "right" : "";
    if (vertical.isEmpty()) return horizontal.isEmpty() ? "center" : horizontal;
    return horizontal.isEmpty() ? vertical : vertical + "-" + horizontal;
  }

  private void label(
      String source,
      Rule rule,
      int index,
      Object filter,
      Symbolizer.Text label,
      Expressions x) {
    text = true;
    Map<String, Object> layout = map("text-field", x.value(label.label(), ""));
    Font font = label.font();
    Object size = length(font.size(), label.unit(), 1, x);
    layout.put("text-size", size);
    if (!font.families().isEmpty()) {
      String variant =
          (font.weight().equals("bold") ? " Bold" : "")
              + (font.style().equals("normal") ? "" : " Italic");
      List<Object> fonts = new ArrayList<>();
      for (String family : font.families()) {
        fonts.add(family + (variant.isEmpty() ? " Regular" : variant));
      }
      layout.put("text-font", list("literal", fonts));
    }
    double em = size instanceof Number n ? n.doubleValue() : 10;
    switch (label.placement()) {
      case Placement.AtPoint p -> {
        layout.put("text-anchor", anchor(p));
        if (p.displacementX() != 0 || p.displacementY() != 0) {
          layout.put(
              "text-offset",
              list("literal", list(p.displacementX() / em, -p.displacementY() / em)));
        }
        if (p.rotation() != 0) layout.put("text-rotate", p.rotation());
      }
      case Placement.AlongLine l -> {
        layout.put("symbol-placement", "line");
        if (l.offset() != 0) layout.put("text-offset", list("literal", list(0, -l.offset() / em)));
      }
    }
    Map<String, Object> paint = map();
    if (label.fill() != null) {
      paint.put("text-color", x.value(label.fill().color(), "#000000"));
      paint.put("text-opacity", number(label.fill().opacity(), x));
    }
    if (label.halo() != null) {
      paint.put("text-halo-color", x.value(label.halo().fill().color(), "#ffffff"));
      paint.put("text-halo-width", length(label.halo().radius(), label.unit(), 1, x));
    }
    add(source, rule, index, filter, "symbol", layout, paint);
  }
}
