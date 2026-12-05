package dev.jdal.styling.maplibre;

import static dev.jdal.expr.Expression.*;
import static dev.jdal.expr.WhereFilter.Cmp.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.expr.EvalSettings;
import dev.jdal.expr.EvalSettings.CaseRule;
import dev.jdal.expr.Expression;
import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonNumber;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import dev.jdal.json.JsonValue;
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
import dev.jdal.styling.WriteOptions;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The shape of the expressions written, for a style using most of the model. Not a substitute for
 * MapLibre's own validator, which also checks types and which property takes what.
 */
class MapLibreShapeTest {

  private static final Set<String> OPERATORS =
      Set.of(
          "all", "any", "!", "==", "!=", "<", "<=", ">", ">=", "get", "downcase", "to-string",
          "to-number", "in", "slice", "length", "-", "+", "*", "/", "%", "concat", "match",
          "step", "interpolate", "case", "zoom", "literal");

  private static void expression(JsonValue value, String where) {
    assertFalse(value instanceof JsonObject, where);
    if (!(value instanceof JsonArray a)) return;
    assertTrue(a.size() > 0 && a.get(0) instanceof JsonString, where + ": " + a);
    String op = a.get(0).asString("");
    assertTrue(OPERATORS.contains(op), where + ": " + a);
    if (op.equals("literal")) {
      assertEquals(2, a.size(), where + ": " + a);
      return;
    }
    for (int i = 1; i < a.size(); i++) {
      // labels of a match may be lists, and the curve of an interpolation is no expression
      if (op.equals("match") && i > 1 && i % 2 == 0 && i < a.size() - 1) continue;
      if (op.equals("interpolate") && i == 1) continue;
      expression(a.get(i), where);
    }
  }

  /** MapLibre allows zoom only as the input of an outermost interpolation or step. */
  private static void zoomAtTop(JsonValue value, String where) {
    String json = value.toJson();
    if (!json.contains("[\"zoom\"]")) return;
    assertTrue(
        json.startsWith("[\"interpolate\"") || json.startsWith("[\"step\""), where + ": " + json);
  }

  private static StyleSheet stress(EvalSettings settings) {
    Expression name = property("name"), depth = property("depth");
    List<Expression> filters =
        List.of(
            new Compare(EQ, name, literal("A"), CaseRule.IGNORE),
            not(compare(LT, depth, literal(3))),
            new Between(depth, literal(1), literal(2), null),
            new In(name, List.of(literal("a"), literal("b")), null),
            new Like(name, "a%", (char) 0, null),
            new Like(name, "%a", (char) 0, null),
            not(new Like(name, "%a%", (char) 0, null)),
            new IsNull(name),
            or(
                compare(NE, name, property("method")),
                compare(
                    GT, new Arithmetic(ArithmeticOp.ADD, depth, literal(1)), literal(2))));
    Expression color =
        new Match(
            name,
            List.of(new Branch(List.of("x", "y"), literal("#ff0000"))),
            literal("#000000"));
    Expression width = new Step(depth, literal(1), List.of(new Stop(10, literal(3))));
    Expression ramp =
        new Interpolate(
            depth, 1, List.of(new Stop(0, literal("#000000")), new Stop(9, literal("#ffffff"))));
    Expression choose =
        new Choose(List.of(new When(compare(GT, depth, literal(1)), literal(2))), literal(1));
    List<Rule> rules = new ArrayList<>();
    for (Expression filter : filters) {
      Stroke dashed =
          new Stroke(
              color, literal(1), literal(2), List.of(4.0, 2.0), 0, "round", "miter", null);
      rules.add(
          new Rule(
              null,
              null,
              filter,
              null,
              false,
              List.of(new Symbolizer.Line(dashed, literal(3), Unit.PIXEL))));
    }
    Font font = new Font(List.of("Noto Sans"), "italic", "bold", literal(12));
    rules.add(
        new Rule(
            null,
            null,
            null,
            new ScaleRange(100, 5000),
            false,
            List.of(
                new Symbolizer.Line(
                    new Stroke(ramp, literal(0.5), width, List.of(), 0, null, null, null),
                    null,
                    Unit.PIXEL),
                new Symbolizer.Line(Stroke.of("#000000", 5), literal(2), Unit.METRE),
                new Symbolizer.Line(
                    new Stroke(
                        literal("#000000"),
                        new Interpolate(
                            Variable.ZOOM,
                            1,
                            List.of(new Stop(5, literal(0.2)), new Stop(15, literal(1)))),
                        new Interpolate(
                            Variable.ZOOM,
                            1,
                            List.of(new Stop(5, literal(1)), new Stop(15, literal(8)))),
                        List.of(),
                        0,
                        null,
                        null,
                        null),
                    null,
                    Unit.MILLIMETRE),
                new Symbolizer.Marker(
                    Graphic.of(
                        new Graphic.Mark(
                            "circle", new Paint(ramp, choose, null), Stroke.of("#000000", 1)),
                        8),
                    Unit.MILLIMETRE),
                new Symbolizer.Marker(
                    Graphic.of(new Graphic.External("a/b.png", null), 10), Unit.PIXEL),
                new Symbolizer.Fill(Paint.of("#00ff00"), Stroke.of("#000000", 1), Unit.PIXEL),
                new Symbolizer.Text(
                    new Concat(List.of(name, literal(" "), depth)),
                    font,
                    Paint.of("#000000"),
                    new Halo(Paint.of("#ffffff"), literal(1)),
                    new Placement.AtPoint(0, 0.5, 3, 4, 10),
                    Unit.PIXEL),
                new Symbolizer.Text(
                    name,
                    font,
                    Paint.of("#000000"),
                    null,
                    new Placement.AlongLine(5),
                    Unit.PIXEL))));
    return new StyleSheet(
        "stress",
        null,
        settings,
        List.of(new LayerStyle("boreholes", null, LayerStyle.Matching.FIRST, rules)));
  }

  @Test
  void expressionsAreWellFormed() {
    EvalSettings settings = EvalSettings.OGR_SQL.withStrings(CaseRule.MATCH);
    for (var nulls : EvalSettings.NullRule.values()) {
      var result =
          new MapLibreWriter(
                  stress(settings.withNulls(nulls)),
                  new WriteOptions(Map.of("boreholes", MapLibreTest.TYPE), 60, null))
              .write();
      JsonValue root = Json.parse(new String(result.value(), StandardCharsets.UTF_8));
      JsonArray layers = (JsonArray) root.path("layers");
      assertTrue(layers.size() > 15, result.notes().toString());
      for (JsonValue layer : layers.elements()) {
        String id = layer.path("id").asString("");
        if (layer instanceof JsonObject o && o.has("filter")) expression(o.get("filter"), id);
        for (String part : List.of("paint", "layout")) {
          if (!(layer.path(part) instanceof JsonObject o)) continue;
          o.members().forEach((key, value) -> expression(value, id + " " + key));
          o.members().forEach((key, value) -> zoomAtTop(value, id + " " + key));
        }
        if (layer.path("minzoom") instanceof JsonNumber z) {
          assertTrue(z.doubleValue() >= 0 && z.doubleValue() <= 24, id);
        }
      }
    }
  }
}
