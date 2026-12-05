package dev.jdal.styling.maplibre;

import static dev.jdal.expr.Expression.*;
import static dev.jdal.expr.WhereFilter.Cmp.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.expr.EvalSettings;
import dev.jdal.expr.EvalSettings.CaseRule;
import dev.jdal.expr.EvalSettings.NullRule;
import dev.jdal.expr.Expression;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldType;
import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonValue;
import dev.jdal.styling.Converted;
import dev.jdal.styling.Graphic;
import dev.jdal.styling.LayerStyle;
import dev.jdal.styling.Paint;
import dev.jdal.styling.Rule;
import dev.jdal.styling.Symbolizer;
import dev.jdal.styling.Unit;
import dev.jdal.styling.StyleSheet;
import dev.jdal.styling.Styles;
import dev.jdal.styling.WriteOptions;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MapLibreTest {

  static final FeatureType TYPE =
      FeatureType.of(
          "boreholes",
          List.of(
              FieldDefn.of("name", FieldType.STRING),
              FieldDefn.of("method", FieldType.STRING),
              FieldDefn.of("depth", FieldType.REAL)));

  static StyleSheet sheet() throws IOException {
    byte[] data =
        Files.readAllBytes(Path.of("../jdal-styling-sld/src/test/resources/boreholes.sld"));
    return Styles.format("sld").read(data, "boreholes.sld").value();
  }

  static String json(Object o) {
    return Json.write(Json.of(o));
  }

  static Expressions expressions(EvalSettings settings) {
    return new Expressions(settings, TYPE, note -> {});
  }

  static final EvalSettings SQL_NULLS =
      EvalSettings.OGR_SQL.withStrings(CaseRule.MATCH);

  @Test
  void conditions() {
    Expressions x = expressions(SQL_NULLS);
    Expression deep = compare(GT, property("depth"), literal("20"));
    assertEquals(
        "[\"all\",[\"!=\",[\"get\",\"depth\"],null],[\">\",[\"get\",\"depth\"],20.0]]",
        json(x.condition(deep, true)));
    // the negation of an unknown comparison does not hold either
    assertEquals(
        "[\"all\",[\"!=\",[\"get\",\"depth\"],null],[\"<=\",[\"get\",\"depth\"],20.0]]",
        json(x.condition(not(deep), true)));
    assertEquals(
        "[\"==\",[\"get\",\"name\"],\"a\"]",
        json(x.condition(compare(EQ, property("name"), literal("a")), true)));
    // with null as a value the negation does hold
    assertTrue(
        json(expressions(SQL_NULLS.withNulls(NullRule.VALUE)).condition(not(deep), true))
            .startsWith("[\"any\",[\"==\",[\"get\",\"depth\"],null]"));
  }

  @Test
  void nestedOperatorsStayNested() {
    Expressions x = expressions(EvalSettings.OGR_SQL);
    assertEquals(
        "[\"all\",[\"!=\",[\"get\",\"name\"],null],[\"==\","
            + "[\"downcase\",[\"to-string\",[\"get\",\"name\"]]],"
            + "[\"downcase\",[\"to-string\",\"A\"]]]]",
        json(x.condition(compare(EQ, property("name"), literal("A")), true)));
    assertEquals(
        "[\"all\",[\"!=\",[\"get\",\"name\"],null],[\"!\",[\"in\",\"a\","
            + "[\"to-string\",[\"get\",\"name\"]]]]]",
        json(
            expressions(SQL_NULLS)
                .condition(new Expression.Like(property("name"), "%a%", (char) 0, null), false)));
  }

  @Test
  void aMarkThatDependsOnTheFeatureHasAnImageForEachCase() {
    Expression color =
        new Expression.Match(
            property("method"),
            List.of(new Expression.Branch(List.of("Total"), literal("#cc0000"))),
            literal("#888888"));
    var mark = new Graphic.Mark("star", new Paint(color, literal(1), null), null);
    var marker =
        new Symbolizer.Marker(
            new Graphic(
                mark, property("depth"), literal(0), literal(1), 0, 0),
            Unit.PIXEL);
    var sheet =
        new StyleSheet(
            null,
            null,
            SQL_NULLS,
            List.of(
                new LayerStyle(
                    "a",
                    null,
                    LayerStyle.Matching.ALL,
                    List.of(new Rule(null, null, null, null, false, List.of(marker))))));
    JsonValue root = parse(new MapLibreWriter(sheet, WriteOptions.DEFAULT).write());
    JsonValue layout = root.path("layers").path(0).path("layout");
    JsonObject images = (JsonObject) root.path("metadata").path("jdal:images");
    assertEquals(2, images.size());
    JsonValue name = layout.path("icon-image");
    assertEquals("match", name.path(0).asString(""));
    assertTrue(images.get(name.path(3).asString("")).path("svg").asString("").contains("#cc0000"));
    assertTrue(images.get(name.path(4).asString("")).path("svg").asString("").contains("#888888"));
    // drawn at 16 pixels and scaled to the size of each feature
    assertEquals(
        "[\"*\",0.0625,[\"to-number\",[\"get\",\"depth\"]]]",
        layout.path("icon-size").toString());
  }

  static JsonValue parse(Converted<byte[]> result) {
    return Json.parse(new String(result.value(), StandardCharsets.UTF_8));
  }

  @Test
  void style() throws IOException {
    Converted<byte[]> result =
        Styles.format("maplibre")
            .write(sheet(), new WriteOptions(Map.of("boreholes", TYPE), 60, "{layer}/items"));
    JsonValue root = parse(result);
    assertEquals("boreholes/items", root.path("sources").path("boreholes").path("data").asString(""));
    JsonArray layers = (JsonArray) root.path("layers");
    assertEquals(
        List.of(
            "boreholes-1-symbol",
            "boreholes-2-circle",
            "boreholes-2-symbol",
            "boreholes-3-symbol",
            "areas-1-fill",
            "areas-1-line",
            "areas-1-line-2"),
        layers.elements().stream().map(l -> l.path("id").asString("")).toList());
    // the deep holes are drawn from 1:50000 and closer; the zoom depends on the latitude
    assertEquals("11.45", layers.get(1).path("minzoom").toString());
    assertEquals("8.0", layers.get(1).path("paint").path("circle-radius").toString());
    // the rule for the rest excludes what the others take
    assertEquals(
        "[\"all\",[\"!\",[\"==\",[\"get\",\"method\"],\"Total\"]],"
            + "[\"!\",[\"all\",[\"!=\",[\"get\",\"depth\"],null],[\">\",[\"get\",\"depth\"],20.0]]]]",
        layers.get(3).path("filter").toString());
    assertEquals(
        "[\"concat\",[\"get\",\"name\"],\" (\",[\"get\",\"depth\"],\" m)\"]",
        layers.get(2).path("layout").path("text-field").toString());
    // a literal array stays one argument
    assertTrue(
        layers.get(5).path("paint").path("line-dasharray").toString().startsWith("[\"literal\",["));
    // MapLibre draws circles itself; the triangle, the default square and the hatching are images
    JsonObject images = (JsonObject) root.path("metadata").path("jdal:images");
    String triangle = layers.get(0).path("layout").path("icon-image").asString("");
    assertTrue(images.get(triangle).path("svg").asString("").contains("<polygon"), triangle);
    assertTrue(images.get(triangle).path("svg").asString("").contains("#cc0000"));
    String hatch = layers.get(4).path("paint").path("fill-pattern").asString("");
    assertEquals("8.0", images.get(hatch).path("width").toString());
    assertTrue(images.get(hatch).path("svg").asString("").contains("<line"), hatch);
    assertEquals(3, images.size());
  }
}
