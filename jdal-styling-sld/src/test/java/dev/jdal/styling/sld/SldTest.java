package dev.jdal.styling.sld;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.JdalException;
import dev.jdal.expr.Expression;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldType;
import dev.jdal.styling.Converted;
import dev.jdal.styling.LayerMatcher;
import dev.jdal.styling.LayerStyle;
import dev.jdal.styling.Rule;
import dev.jdal.styling.StyleCheck;
import dev.jdal.styling.StyleSheet;
import dev.jdal.styling.Styles;
import dev.jdal.styling.Symbolizer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SldTest {

  static final FeatureType TYPE =
      FeatureType.of(
          "boreholes",
          List.of(
              FieldDefn.of("name", FieldType.STRING),
              FieldDefn.of("method", FieldType.STRING),
              FieldDefn.of("depth", FieldType.REAL)));

  static Converted<StyleSheet> read() throws IOException {
    try (var in = SldTest.class.getResourceAsStream("/boreholes.sld")) {
      byte[] data = in.readAllBytes();
      var format = Styles.format("sld");
      assertTrue(format.identify(data, "boreholes.sld"));
      return format.read(data, "boreholes.sld");
    }
  }

  @Test
  void layersRulesAndNotes() throws IOException {
    Converted<StyleSheet> result = read();
    List<LayerStyle> layers = result.value().layers();
    assertEquals(
        List.of("boreholes", "areas"), layers.stream().map(LayerStyle::layer).toList());
    assertEquals(
        List.of("Total sounding", "Deep", "Other"),
        layers.getFirst().rules().stream().map(Rule::title).toList());
    assertEquals(
        List.of(
            "layer boreholes, rule \"Deep\": vendor option conflictResolution is ignored",
            "layer boreholes, rule \"Near a point\": filter DWithin is not supported; rule dropped"),
        result.notes());
    var text =
        (Symbolizer.Text) layers.getFirst().rules().get(1).symbolizers().get(1);
    assertInstanceOf(Expression.Concat.class, text.label());
  }

  static List<String> drawn(StyleSheet sheet, Feature feature, double scale) {
    LayerMatcher matcher =
        LayerMatcher.of(sheet.layers().getFirst(), TYPE, sheet.settings(), m -> {});
    return matcher.rules(feature, scale).stream().map(Rule::title).toList();
  }

  static Feature borehole(String method, Double depth) {
    return Feature.builder(TYPE).set("method", method).set("depth", depth).build();
  }

  @Test
  void rulesSelectFeatures() throws IOException {
    StyleSheet sheet = read().value();
    assertEquals(
        List.of("Total sounding", "Deep"), drawn(sheet, borehole("Total", 30.0), 10000));
    // case matters, unlike in an attribute filter
    assertEquals(List.of("Other"), drawn(sheet, borehole("total", 5.0), 10000));
    // the rule for deep holes is only in effect close up
    assertEquals(List.of("Other"), drawn(sheet, borehole("Dreie", 30.0), 100000));
    assertEquals(List.of("Other"), drawn(sheet, borehole(null, null), 10000));
  }

  @Test
  void checkNamesMissingFields() throws IOException {
    StyleSheet sheet = read().value();
    FeatureType other =
        FeatureType.of("t", List.of(FieldDefn.of("name", FieldType.STRING)));
    List<String> found =
        StyleCheck.check(sheet.layers().getFirst(), other, sheet.settings());
    assertTrue(
        found.contains(
            "rule \"total\": \"method\" not recognised as an available field."),
        found.toString());
    assertEquals(
        List.of(),
        StyleCheck.check(sheet.layers().getFirst(), TYPE, sheet.settings()));
    List<String> problems = new ArrayList<>();
    LayerMatcher matcher =
        LayerMatcher.of(sheet.layers().getFirst(), other, sheet.settings(), problems::add);
    assertFalse(problems.isEmpty());
    assertEquals(
        List.of("Other"),
        matcher.rules(Feature.builder(other).build(), 1000).stream()
            .map(Rule::title)
            .toList());
  }

  @Test
  void documentTypesAreRefused() {
    String xml =
        "<!DOCTYPE x [<!ENTITY e SYSTEM 'file:///etc/hosts'>]><UserStyle>&e;</UserStyle>";
    JdalException e =
        assertThrows(
            JdalException.class,
            () ->
                new SldFormat().read(xml.getBytes(StandardCharsets.UTF_8), "x.sld"));
    assertTrue(e.getMessage().startsWith("x.sld: not well formed XML"), e.getMessage());
  }
}
