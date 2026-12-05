package dev.jdal.styling.maplibre;

import dev.jdal.core.JdalException;
import dev.jdal.expr.EvalSettings;
import dev.jdal.expr.EvalSettings.CaseRule;
import dev.jdal.expr.EvalSettings.FieldRule;
import dev.jdal.expr.EvalSettings.NullRule;
import dev.jdal.expr.EvalSettings.TypeRule;
import dev.jdal.expr.Expression;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonNumber;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import dev.jdal.json.JsonValue;
import dev.jdal.styling.Converted;
import dev.jdal.styling.Font;
import dev.jdal.styling.Graphic;
import dev.jdal.styling.Halo;
import dev.jdal.styling.LayerStyle;
import dev.jdal.styling.Paint;
import dev.jdal.styling.Placement;
import dev.jdal.styling.Rule;
import dev.jdal.styling.ScaleRange;
import dev.jdal.styling.Stroke;
import dev.jdal.styling.StyleSheet;
import dev.jdal.styling.Symbolizer;
import dev.jdal.styling.Unit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Each MapLibre layer that draws features becomes a rule of the layer named by its source layer,
 * or its source. Consecutive ones with the same filter, zoom levels and title are one rule.
 */
final class MapLibreReader {

  /** MapLibre knows nothing of SQL: texts keep their case and null is a value. */
  static final EvalSettings SETTINGS =
      new EvalSettings(CaseRule.MATCH, NullRule.VALUE, FieldRule.AS_NULL, TypeRule.NO_MATCH);

  /** The length of the equator, in metres. */
  private static final double EQUATOR = 40075016.686;

  private static final Set<String> BACKDROPS =
      Set.of("background", "raster", "hillshade", "sky", "color-relief");

  /** Properties without meaning for the model. */
  private static final Set<String> IGNORED =
      Set.of(
          "visibility",
          "icon-allow-overlap",
          "icon-ignore-placement",
          "text-allow-overlap",
          "text-ignore-placement",
          "fill-antialias");

  private static final Pattern TOKEN = Pattern.compile("\\{([^{}]+)}");

  private final double latitude;
  private final Set<String> notes = new LinkedHashSet<>();
  private String where = "";
  private final ExpressionReader expressions = new ExpressionReader(this::note);
  private Sprites sprites;

  /** The paint and layout of the layer being read, and which of them have been looked at. */
  private JsonValue paint;

  private JsonValue layout;
  private final Set<String> seen = new LinkedHashSet<>();

  private record Part(Expression filter, List<Symbolizer> symbolizers) {}

  MapLibreReader(double latitude) {
    this.latitude = latitude;
  }

  private void note(String message) {
    notes.add(where + message);
  }

  Converted<StyleSheet> read(JsonValue style, String path) {
    if (!(style.path("layers") instanceof JsonArray list)) {
      throw new JdalException("Not a MapLibre style: no layers");
    }
    sprites = new Sprites(style, path, this::note);
    List<LayerStyle> layers = new ArrayList<>();
    List<Rule> rules = new ArrayList<>();
    String current = null;
    List<String> backdrops = new ArrayList<>();
    for (JsonValue layer : list) {
      String id = layer.path("id").asString("?");
      String type = layer.path("type").asString("");
      if (BACKDROPS.contains(type)) {
        backdrops.add(id);
        continue;
      }
      where = "layer " + id + ": ";
      if ("none".equals(layer.path("layout").path("visibility").asString(null))) {
        note("hidden; left out");
        continue;
      }
      String data = layer.path("source-layer").asString(layer.path("source").asString(null));
      if (!Objects.equals(data, current) && !rules.isEmpty()) {
        layers.add(layerStyle(current, rules));
        rules = new ArrayList<>();
      }
      current = data;
      for (Rule rule : rules(layer, id, type)) merge(rules, rule);
    }
    where = "";
    if (!rules.isEmpty()) layers.add(layerStyle(current, rules));
    if (!backdrops.isEmpty()) {
      note("background layers left out: " + String.join(", ", backdrops));
    }
    return new Converted<>(
        new StyleSheet(style.path("name").asString(null), null, SETTINGS, layers),
        new ArrayList<>(notes));
  }

  /** MapLibre draws one of its layers for all features before the next. */
  private static LayerStyle layerStyle(String name, List<Rule> rules) {
    return new LayerStyle(
        name, null, LayerStyle.Matching.ALL, rules, LayerStyle.Order.BY_SYMBOLIZER);
  }

  private static void merge(List<Rule> rules, Rule rule) {
    if (!rules.isEmpty()) {
      Rule last = rules.getLast();
      if (Objects.equals(last.filter(), rule.filter())
          && last.scales().equals(rule.scales())
          && Objects.equals(last.title(), rule.title())) {
        List<Symbolizer> all = new ArrayList<>(last.symbolizers());
        all.addAll(rule.symbolizers());
        rules.set(
            rules.size() - 1,
            new Rule(last.name(), last.title(), last.filter(), last.scales(), false, all));
        return;
      }
    }
    rules.add(rule);
  }

  private double scale(double zoom) {
    return Math.cos(Math.toRadians(latitude)) * EQUATOR / 512 / Math.pow(2, zoom) / Unit.OGC_PIXEL;
  }

  private ScaleRange scales(JsonValue layer) {
    double min = 0, max = Double.POSITIVE_INFINITY;
    if (layer.path("maxzoom") instanceof JsonNumber z && z.doubleValue() < 24) {
      min = scale(z.doubleValue());
    }
    if (layer.path("minzoom") instanceof JsonNumber z && z.doubleValue() > 0) {
      max = scale(z.doubleValue());
    }
    if (min > 0 || max != Double.POSITIVE_INFINITY) {
      notes.add("zoom levels are turned into scales at latitude " + latitude);
    }
    return new ScaleRange(min, max);
  }

  private List<Rule> rules(JsonValue layer, String id, String type) {
    paint = layer.path("paint");
    layout = layer.path("layout");
    seen.clear();
    Expression filter;
    try {
      filter = expressions.filter(layer.path("filter"));
    } catch (ExpressionReader.Unsupported u) {
      note("the filter uses " + u.getMessage() + "; layer left out");
      return List.of();
    }
    List<Part> parts =
        switch (type) {
          case "fill" -> List.of(new Part(null, List.of(fill())));
          case "line" -> List.of(new Part(null, List.of(line())));
          case "circle" -> List.of(new Part(null, List.of(circle())));
          case "symbol" -> symbol();
          default -> {
            note("layers of type " + type + " are not supported; left out");
            yield null;
          }
        };
    if (parts == null) return List.of();
    for (JsonValue group : List.of(paint, layout)) {
      if (group instanceof JsonObject o) {
        for (String name : o.members().keySet()) {
          if (!seen.contains(name) && !IGNORED.contains(name)) note(name + " is not supported");
        }
      }
    }
    String title = layer.path("metadata").path("title").asString(null);
    ScaleRange scales = scales(layer);
    List<Rule> rules = new ArrayList<>();
    for (Part part : parts) {
      if (part.symbolizers().isEmpty()) continue;
      Expression both =
          part.filter() == null
              ? filter
              : filter == null ? part.filter() : Expression.and(filter, part.filter());
      rules.add(new Rule(id, title, both, scales, false, part.symbolizers()));
    }
    return rules;
  }

  // ------------------------------------------------------------------ properties

  private JsonValue property(String name) {
    seen.add(name);
    JsonValue v = paint.path(name);
    return v.isNull() ? layout.path(name) : v;
  }

  private boolean has(String name) {
    return !property(name).isNull();
  }

  private Expression value(String name, Object fallback) {
    JsonValue v = property(name);
    if (v.isNull()) return Expression.literal(fallback);
    try {
      return expressions.read(v);
    } catch (ExpressionReader.Unsupported u) {
      note(name + " uses " + u.getMessage() + "; the default is used");
      return Expression.literal(fallback);
    }
  }

  private double number(String name, double fallback) {
    Expression e = value(name, fallback);
    if (e instanceof Expression.Literal l && l.value() instanceof Number n) return n.doubleValue();
    note(name + " cannot depend on the feature or zoom; the default is used");
    return fallback;
  }

  private String word(String name) {
    JsonValue v = property(name);
    if (!v.isNull() && !(v instanceof JsonString)) {
      note(name + " cannot depend on the feature or zoom; the default is used");
    }
    return v.asString(null);
  }

  private double[] numbers(String name) {
    JsonValue v = property(name);
    if (v instanceof JsonArray a && "literal".equals(a.path(0).asString(null))) v = a.path(1);
    if (v.isNull()) return null;
    if (v instanceof JsonArray a && a.elements().stream().allMatch(x -> x instanceof JsonNumber)) {
      return a.elements().stream().mapToDouble(x -> ((JsonNumber) x).doubleValue()).toArray();
    }
    note(name + " is no list of numbers; left out");
    return null;
  }

  /** {@code change} applied to each of the values an expression may give. */
  private static Expression outputs(Expression e, UnaryOperator<Expression> change) {
    return switch (e) {
      case Expression.Match m ->
          new Expression.Match(
              m.input(),
              m.branches().stream()
                  .map(b -> new Expression.Branch(b.labels(), outputs(b.result(), change)))
                  .toList(),
              outputs(m.otherwise(), change));
      case Expression.Choose c ->
          new Expression.Choose(
              c.branches().stream()
                  .map(w -> new Expression.When(w.condition(), outputs(w.result(), change)))
                  .toList(),
              outputs(c.otherwise(), change));
      case Expression.Step s ->
          new Expression.Step(s.input(), outputs(s.below(), change), stops(s.stops(), change));
      case Expression.Interpolate i ->
          new Expression.Interpolate(i.input(), i.base(), stops(i.stops(), change));
      default -> change.apply(e);
    };
  }

  private static List<Expression.Stop> stops(
      List<Expression.Stop> stops, UnaryOperator<Expression> change) {
    return stops.stream()
        .map(s -> new Expression.Stop(s.at(), outputs(s.result(), change)))
        .toList();
  }

  private static Double constant(Expression e) {
    return e instanceof Expression.Literal l && l.value() instanceof Number n
        ? n.doubleValue()
        : null;
  }

  private static Expression times(Expression e, double factor) {
    if (factor == 1) return e;
    return outputs(
        e,
        x -> {
          Double n = constant(x);
          return n != null
              ? Expression.literal(n * factor)
              : new Expression.Arithmetic(
                  Expression.ArithmeticOp.MULTIPLY, x, Expression.literal(factor));
        });
  }

  private static Expression product(Expression a, Expression b) {
    if (constant(a) != null) return times(b, constant(a));
    if (constant(b) != null) return times(a, constant(b));
    return new Expression.Arithmetic(Expression.ArithmeticOp.MULTIPLY, a, b);
  }

  /** A colour property and its opacity property, with the alpha of the colour in the opacity. */
  private Paint colored(String color, String fallback, String opacity) {
    Expression value = value(color, fallback);
    Expression hex =
        outputs(
            value,
            x -> {
              if (!(x instanceof Expression.Literal l && l.value() instanceof String s)) return x;
              Colors.Color c = Colors.parse(s);
              if (c == null) note("the colour " + s + " is not understood");
              return Expression.literal(c == null ? fallback : c.hex());
            });
    Expression alpha =
        outputs(
            value,
            x -> {
              Colors.Color c =
                  x instanceof Expression.Literal l && l.value() instanceof String s
                      ? Colors.parse(s)
                      : null;
              return Expression.literal(c == null ? 1.0 : c.alpha());
            });
    Set<Expression> all = new LinkedHashSet<>();
    outputs(
        alpha,
        x -> {
          all.add(x);
          return x;
        });
    // one opacity for all colours need not depend on what picks the colour
    if (all.size() == 1) alpha = all.iterator().next();
    Expression own = opacity == null ? Expression.literal(1.0) : value(opacity, 1.0);
    return new Paint(hex, product(alpha, own), null);
  }

  // ------------------------------------------------------------------ symbolizers

  private Symbolizer fill() {
    Paint fill = colored("fill-color", "#000000", "fill-opacity");
    if (has("fill-pattern")) {
      Sprites.Image image = image(word("fill-pattern"));
      if (image != null) {
        fill = new Paint(fill.color(), fill.opacity(), graphic(image, Expression.literal(1.0)));
      }
    }
    Stroke outline = null;
    if (has("fill-outline-color")) {
      Paint line = colored("fill-outline-color", "#000000", "fill-opacity");
      outline =
          new Stroke(
              line.color(), line.opacity(), Expression.literal(1.0), List.of(), 0, null, null, null);
    }
    return new Symbolizer.Fill(fill, outline, Unit.PIXEL);
  }

  private Symbolizer line() {
    Paint color = colored("line-color", "#000000", "line-opacity");
    Expression width = value("line-width", 1.0);
    List<Double> dashes = new ArrayList<>();
    double[] pattern = numbers("line-dasharray");
    if (pattern != null) {
      // MapLibre measures dashes in line widths
      Double w = constant(width);
      if (w == null) {
        note("dashes of a line of varying width are left out");
      } else {
        for (double d : pattern) dashes.add(d * w);
      }
    }
    Expression offset = has("line-offset") ? times(value("line-offset", 0.0), -1) : null;
    Stroke stroke =
        new Stroke(
            color.color(),
            color.opacity(),
            width,
            dashes,
            0,
            word("line-cap"),
            word("line-join"),
            null);
    return new Symbolizer.Line(stroke, offset, Unit.PIXEL);
  }

  private Symbolizer circle() {
    Paint fill = colored("circle-color", "#000000", "circle-opacity");
    Stroke stroke = null;
    Expression width = value("circle-stroke-width", 0.0);
    if (!Double.valueOf(0).equals(constant(width))) {
      Paint line = colored("circle-stroke-color", "#000000", "circle-stroke-opacity");
      stroke =
          new Stroke(line.color(), line.opacity(), width, List.of(), 0, null, null, null);
    } else {
      seen.add("circle-stroke-color");
      seen.add("circle-stroke-opacity");
    }
    double[] move = numbers("circle-translate");
    Graphic graphic =
        new Graphic(
            new Graphic.Mark("circle", fill, stroke),
            times(value("circle-radius", 5.0), 2),
            Expression.literal(0.0),
            Expression.literal(1.0),
            move == null ? 0 : move[0],
            move == null ? 0 : -move[1]);
    return new Symbolizer.Marker(graphic, Unit.PIXEL);
  }

  private Sprites.Image image(String name) {
    if (name == null) return null;
    Sprites.Image image = sprites.get(name);
    if (image == null) note("the image " + name + " is not in the style or its sprite");
    return image;
  }

  private Graphic graphic(Sprites.Image image, Expression size) {
    double[] move = numbers("icon-translate");
    return new Graphic(
        new Graphic.External(image.address(), image.format()),
        times(size, image.height()),
        value("icon-rotate", 0.0),
        value("icon-opacity", 1.0),
        move == null ? 0 : move[0],
        move == null ? 0 : -move[1]);
  }

  /** The names of the image of a symbol layer, each with the condition it is used under. */
  private List<Part> icons() {
    JsonValue json = property("icon-image");
    if (json.isNull()) return List.of();
    // used for each image, if there is one
    seen.addAll(List.of("icon-size", "icon-rotate", "icon-opacity", "icon-translate"));
    List<Part> parts = new ArrayList<>();
    try {
      icons(expressions.read(json), null, parts);
    } catch (ExpressionReader.Unsupported u) {
      note("icon-image uses " + u.getMessage() + "; the icon is left out");
      return List.of();
    }
    return parts;
  }

  private static Expression both(Expression a, Expression b) {
    return a == null ? b : Expression.and(a, b);
  }

  private void icons(Expression name, Expression when, List<Part> parts) {
    switch (name) {
      case Expression.Literal l when l.value() instanceof String s -> {
        Sprites.Image image = s.isEmpty() ? null : image(s);
        if (image != null) {
          Graphic g = graphic(image, value("icon-size", 1.0));
          parts.add(new Part(when, List.of(new Symbolizer.Marker(g, Unit.PIXEL))));
        }
      }
      case Expression.Match m -> {
        Expression none = when;
        for (Expression.Branch b : m.branches()) {
          Expression is =
              new Expression.In(
                  m.input(), b.labels().stream().map(Expression::literal).toList(), null);
          icons(b.result(), both(when, is), parts);
          none = both(none, Expression.not(is));
        }
        icons(m.otherwise(), none, parts);
      }
      case Expression.Choose c -> {
        Expression none = when;
        for (Expression.When w : c.branches()) {
          icons(w.result(), both(none, w.condition()), parts);
          none = both(none, Expression.not(w.condition()));
        }
        icons(c.otherwise(), none, parts);
      }
      case Expression.Step s when !(s.input() == Expression.Variable.ZOOM) -> {
        List<Expression.Stop> stops = s.stops();
        for (int i = -1; i < stops.size(); i++) {
          Expression condition = null;
          if (i >= 0) {
            condition =
                Expression.compare(
                    dev.jdal.expr.WhereFilter.Cmp.GE,
                    s.input(),
                    Expression.literal(stops.get(i).at()));
          }
          if (i + 1 < stops.size()) {
            Expression under =
                Expression.compare(
                    dev.jdal.expr.WhereFilter.Cmp.LT,
                    s.input(),
                    Expression.literal(stops.get(i + 1).at()));
            condition = both(condition, under);
          }
          icons(
              i < 0 ? s.below() : stops.get(i).result(),
              condition == null ? when : both(when, condition),
              parts);
        }
      }
      default -> note("an icon-image computed from the data or zoom is left out");
    }
  }

  private List<Part> symbol() {
    List<Part> parts = new ArrayList<>(icons());
    if (!has("text-field")) return parts;
    Symbolizer text = text();
    if (parts.isEmpty()) return List.of(new Part(null, List.of(text)));
    parts.replaceAll(
        p -> {
          List<Symbolizer> all = new ArrayList<>(p.symbolizers());
          all.add(text);
          return new Part(p.filter(), all);
        });
    return parts;
  }

  /** A label; {@code {name}} in a text stands for a property. */
  private Expression label() {
    Expression e = value("text-field", "");
    if (!(e instanceof Expression.Literal l && l.value() instanceof String s)) return e;
    Matcher m = TOKEN.matcher(s);
    List<Expression> parts = new ArrayList<>();
    int end = 0;
    while (m.find()) {
      if (m.start() > end) parts.add(Expression.literal(s.substring(end, m.start())));
      parts.add(Expression.property(m.group(1)));
      end = m.end();
    }
    if (parts.isEmpty()) return e;
    if (end < s.length()) parts.add(Expression.literal(s.substring(end)));
    return parts.size() == 1 ? parts.getFirst() : new Expression.Concat(parts);
  }

  private Font font(Expression size) {
    List<String> families = new ArrayList<>();
    String style = "normal", weight = "normal";
    JsonValue v = property("text-font");
    if (v instanceof JsonArray a && "literal".equals(a.path(0).asString(null))) v = a.path(1);
    if (v instanceof JsonArray a && a.elements().stream().allMatch(x -> x instanceof JsonString)) {
      for (JsonValue name : a) {
        String family = name.asString("");
        if (family.endsWith(" Regular")) family = family.substring(0, family.length() - 8);
        if (family.endsWith(" Italic")) {
          style = "italic";
          family = family.substring(0, family.length() - 7);
        }
        if (family.endsWith(" Bold")) {
          weight = "bold";
          family = family.substring(0, family.length() - 5);
        }
        families.add(family);
      }
    } else if (!v.isNull()) {
      note("text-font cannot depend on the feature or zoom; the default is used");
    }
    return new Font(families, style, weight, size);
  }

  private static Placement.AtPoint at(String anchor, double[] offset, double size, double rotation) {
    String a = anchor == null ? "center" : anchor;
    return new Placement.AtPoint(
        a.endsWith("left") ? 0 : a.endsWith("right") ? 1 : 0.5,
        a.startsWith("bottom") ? 0 : a.startsWith("top") ? 1 : 0.5,
        offset == null ? 0 : offset[0] * size,
        offset == null || offset[1] == 0 ? 0 : -offset[1] * size,
        rotation);
  }

  private Symbolizer text() {
    Expression label = label();
    Expression size = value("text-size", 16.0);
    double em = constant(size) != null ? constant(size) : 16;
    double[] offset = numbers("text-offset");
    Placement placement;
    String along = word("symbol-placement");
    if (along != null && along.startsWith("line")) {
      placement = new Placement.AlongLine(offset == null || offset[1] == 0 ? 0 : -offset[1] * em);
    } else {
      double rotation = has("text-rotate") ? number("text-rotate", 0) : 0;
      placement = at(word("text-anchor"), offset, em, rotation);
    }
    Paint fill = colored("text-color", "#000000", "text-opacity");
    Halo halo = null;
    if (has("text-halo-width")) {
      halo =
          new Halo(
              colored("text-halo-color", "rgba(0,0,0,0)", null), value("text-halo-width", 0.0));
    } else {
      seen.add("text-halo-color");
    }
    return new Symbolizer.Text(label, font(size), fill, halo, placement, Unit.PIXEL);
  }
}
