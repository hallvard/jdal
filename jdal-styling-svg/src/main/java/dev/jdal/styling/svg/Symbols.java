package dev.jdal.styling.svg;

import dev.jdal.styling.Graphic;
import dev.jdal.styling.Paint;
import dev.jdal.styling.Stroke;
import dev.jdal.styling.Unit;
import dev.jdal.vsi.Vsi;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** Strokes, fills and point symbols as SVG. */
final class Symbols {

  private final Svg svg;
  private final double scale;
  private final Consumer<String> notes;
  /** The ids of the patterns written, by what they look like. */
  private final Map<String, String> patterns = new HashMap<>();

  private String prefix = "";

  Symbols(Svg svg, double scale, Consumer<String> notes) {
    this.svg = svg;
    this.scale = scale;
    this.notes = notes;
  }

  /** What the ids of definitions start with, to tell documents in the same page apart. */
  Symbols prefixed(String value) {
    prefix = value;
    return this;
  }

  double pixels(double value, Unit unit) {
    double px = unit.toPixels(value, scale);
    if (Double.isNaN(px)) {
      notes.accept("sizes in ground units need a scale; shown as pixels");
      return value;
    }
    return px;
  }

  /** The attributes of a stroke, for the element about to be written. */
  List<Object> stroke(Stroke s, Values v, Unit unit) {
    List<Object> a = new ArrayList<>();
    if (s == null) return a;
    add(a, "stroke", v.text(s.color(), "#000000"));
    double opacity = v.number(s.opacity(), 1);
    if (opacity != 1) add(a, "stroke-opacity", opacity);
    add(a, "stroke-width", pixels(v.number(s.width(), 1), unit));
    if (!s.dashes().isEmpty()) {
      add(
          a,
          "stroke-dasharray",
          String.join(
              " ", s.dashes().stream().map(d -> Svg.number(pixels(d, unit))).toList()));
    }
    if (s.dashOffset() != 0) add(a, "stroke-dashoffset", pixels(s.dashOffset(), unit));
    if (s.cap() != null) add(a, "stroke-linecap", s.cap());
    if (s.join() != null) add(a, "stroke-linejoin", s.join());
    if (s.pattern() != null) notes.accept("a graphic along a line is not shown");
    return a;
  }

  private static void add(List<Object> attributes, String name, Object value) {
    attributes.add(name);
    attributes.add(value);
  }

  static Object[] join(List<Object> first, Object... then) {
    List<Object> all = new ArrayList<>(first);
    all.addAll(java.util.Arrays.asList(then));
    return all.toArray();
  }

  /** The attributes of a fill; a pattern is written first and referred to. */
  List<Object> fill(Paint p, Values v, Unit unit) {
    List<Object> a = new ArrayList<>();
    if (p == null) {
      add(a, "fill", "none");
      return a;
    }
    if (p.pattern() != null) {
      add(a, "fill", "url(#" + pattern(p.pattern(), v, unit) + ")");
    } else {
      add(a, "fill", v.text(p.color(), "#808080"));
    }
    double opacity = v.number(p.opacity(), 1);
    if (opacity != 1) add(a, "fill-opacity", opacity);
    return a;
  }

  private String pattern(Graphic g, Values v, Unit unit) {
    double size = pixels(v.number(g.size(), 8), unit);
    String look = size + drawn(g, v, unit);
    String known = patterns.get(look);
    if (known != null) return known;
    String id = prefix + "p" + (patterns.size() + 1);
    patterns.put(look, id);
    svg.start("defs");
    svg.start(
        "pattern", "id", id, "patternUnits", "userSpaceOnUse", "width", size, "height", size);
    tiled(g, v, unit, size);
    svg.end();
    svg.end();
    return id;
  }

  /** The graphic at the origin, as it would be written. */
  String drawn(Graphic g, Values v, Unit unit) {
    Svg alone = new Svg();
    new Symbols(alone, scale, notes).graphic(g, v, unit, 0, 0);
    return alone.toString();
  }

  /** The graphic with its neighbours, whose lines cross into the corners of the tile. */
  void tiled(Graphic g, Values v, Unit unit, double side) {
    for (int i = -1; i <= 1; i++) {
      for (int j = -1; j <= 1; j++) {
        graphic(g, v, unit, side / 2 + i * side, side / 2 + j * side);
      }
    }
  }

  void graphic(Graphic g, Values v, Unit unit, double x, double y) {
    double size = pixels(v.number(g.size(), 16), unit);
    double rotation = v.number(g.rotation(), 0);
    double opacity = v.number(g.opacity(), 1);
    x += pixels(g.displacementX(), unit);
    y -= pixels(g.displacementY(), unit);
    String transform = "translate(" + Svg.number(x) + " " + Svg.number(y) + ")";
    if (rotation != 0) transform += " rotate(" + Svg.number(rotation) + ")";
    svg.start("g", "transform", transform, "opacity", opacity == 1 ? null : opacity);
    switch (g.source()) {
      case Graphic.Mark mark -> mark(mark, v, unit, size);
      case Graphic.External image -> image(image, size);
    }
    svg.end();
  }

  private static String points(double... xy) {
    StringBuilder s = new StringBuilder();
    for (int i = 0; i < xy.length; i += 2) {
      if (i > 0) s.append(' ');
      s.append(Svg.number(xy[i])).append(',').append(Svg.number(xy[i + 1]));
    }
    return s.toString();
  }

  private void mark(Graphic.Mark mark, Values v, Unit unit, double size) {
    String shape = mark.shape().toLowerCase(Locale.ROOT).replace("shape://", "");
    double r = size / 2;
    switch (shape) {
      case "vertline" -> lines(mark, v, unit, 0, -r, 0, r);
      case "horline" -> lines(mark, v, unit, -r, 0, r, 0);
      case "slash" -> lines(mark, v, unit, -r, r, r, -r);
      case "backslash" -> lines(mark, v, unit, -r, -r, r, r);
      case "plus" -> lines(mark, v, unit, 0, -r, 0, r, -r, 0, r, 0);
      case "times" -> lines(mark, v, unit, -r, -r, r, r, -r, r, r, -r);
      default -> {
        List<Object> paint = new ArrayList<>(fill(mark.fill(), v, unit));
        paint.addAll(stroke(mark.stroke(), v, unit));
        area(shape, r, paint);
      }
    }
  }

  private void lines(Graphic.Mark mark, Values v, Unit unit, double... ends) {
    Stroke stroke = mark.stroke() != null ? mark.stroke() : Stroke.of("#000000", 1);
    List<Object> paint = stroke(stroke, v, unit);
    for (int i = 0; i < ends.length; i += 4) {
      svg.empty(
          "line",
          join(paint, "x1", ends[i], "y1", ends[i + 1], "x2", ends[i + 2], "y2", ends[i + 3]));
    }
  }

  private void area(String shape, double r, List<Object> paint) {
    double a = r / 5;
    switch (shape) {
      case "square" ->
          svg.empty("rect", join(paint, "x", -r, "y", -r, "width", 2 * r, "height", 2 * r));
      case "triangle" ->
          svg.empty("polygon", join(paint, "points", points(0, -r, r, r, -r, r)));
      case "star" -> {
        double[] xy = new double[20];
        for (int i = 0; i < 10; i++) {
          double radius = i % 2 == 0 ? r : r * 0.4;
          double angle = Math.PI * i / 5;
          xy[2 * i] = radius * Math.sin(angle);
          xy[2 * i + 1] = -radius * Math.cos(angle);
        }
        svg.empty("polygon", join(paint, "points", points(xy)));
      }
      case "cross", "x" ->
          svg.empty(
              "polygon",
              join(
                  paint,
                  "points",
                  points(
                      -a, -r, a, -r, a, -a, r, -a, r, a, a, a, a, r, -a, r, -a, a, -r, a, -r, -a,
                      -a, -a),
                  "transform",
                  shape.equals("x") ? "rotate(45)" : null));
      default -> {
        if (!shape.equals("circle") && !shape.equals("dot")) {
          notes.accept("the mark " + shape + " is shown as a circle");
        }
        svg.empty("circle", join(paint, "r", r));
      }
    }
  }

  private void image(Graphic.External image, double size) {
    svg.empty(
        "image",
        "href",
        address(image, notes),
        "x",
        -size / 2,
        "y",
        -size / 2,
        "width",
        size,
        "height",
        size);
  }

  /** Images in files are put into the output; others are referred to. */
  static String address(Graphic.External image, Consumer<String> notes) {
    String href = image.href();
    String type = mediaType(href);
    if (href.startsWith("data:")) return href;
    if (href.matches("(?i)https?:.*") || type == null) {
      notes.accept("the image " + href + " is referred to, not embedded");
    } else {
      try {
        byte[] data = Vsi.global().readAllBytes(href);
        href = "data:" + type + ";base64," + Base64.getEncoder().encodeToString(data);
      } catch (IOException e) {
        notes.accept("cannot read the image " + href);
      }
    }
    return href;
  }

  /** Null for what is not an image by its name: nothing else is read into a legend. */
  private static String mediaType(String path) {
    String p = path.toLowerCase(Locale.ROOT);
    if (p.endsWith(".png")) return "image/png";
    if (p.endsWith(".svg")) return "image/svg+xml";
    if (p.endsWith(".jpg") || p.endsWith(".jpeg")) return "image/jpeg";
    if (p.endsWith(".gif")) return "image/gif";
    return null;
  }
}
