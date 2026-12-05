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
import dev.jdal.json.JsonValue;
import dev.jdal.styling.Converted;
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
            "boreholes-1-circle",
            "boreholes-2-circle",
            "boreholes-2-symbol",
            "boreholes-3-circle",
            "areas-1-fill",
            "areas-1-line",
            "areas-1-line-2"),
        layers.elements().stream().map(l -> l.path("id").asString("")).toList());
    // the deep holes are drawn from 1:50000 and closer; the zoom depends on the latitude
    assertEquals("11.45", layers.get(1).path("minzoom").toString());
    assertEquals("6.0", layers.get(0).path("paint").path("circle-radius").toString());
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
    assertTrue(
        result.notes().stream().anyMatch(n -> n.contains("mark triangle is drawn as a circle")),
        result.notes().toString());
  }
}
