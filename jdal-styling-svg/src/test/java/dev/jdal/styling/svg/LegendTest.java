package dev.jdal.styling.svg;

import static dev.jdal.expr.Expression.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.expr.EvalSettings;
import dev.jdal.expr.Expression;
import dev.jdal.styling.Converted;
import dev.jdal.styling.Graphic;
import dev.jdal.styling.LayerStyle;
import dev.jdal.styling.Paint;
import dev.jdal.styling.Rule;
import dev.jdal.styling.Stroke;
import dev.jdal.styling.StyleSheet;
import dev.jdal.styling.Styles;
import dev.jdal.styling.Symbolizer;
import dev.jdal.styling.Unit;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;

class LegendTest {

  static StyleSheet sheet() throws IOException {
    byte[] data =
        Files.readAllBytes(Path.of("../jdal-styling-sld/src/test/resources/boreholes.sld"));
    return Styles.format("sld").read(data, "boreholes.sld").value();
  }

  static List<String> texts(String svg) throws Exception {
    Element root =
        DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(new ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)))
            .getDocumentElement();
    var nodes = root.getElementsByTagName("text");
    List<String> texts = new ArrayList<>();
    for (int i = 0; i < nodes.getLength(); i++) texts.add(nodes.item(i).getTextContent());
    return texts;
  }

  @Test
  void entriesByLayerAndScale() throws Exception {
    Converted<String> all = Legend.write(sheet(), LegendOptions.DEFAULT);
    Files.writeString(Path.of("target/boreholes.svg"), all.value());
    assertEquals(
        List.of(
            "boreholes",
            "Total sounding",
            "Deep",
            "Other",
            "areas",
            "Surveyed area"),
        texts(all.value()));
    assertEquals(List.of(), all.notes());
    // far out the rule for deep holes is not in effect
    String far = Legend.write(sheet(), LegendOptions.DEFAULT.atScale(100000)).value();
    assertFalse(texts(far).contains("Deep"));
  }

  @Test
  void dataDrivenRulesGiveAnEntryForEachValue() throws Exception {
    Expression color =
        new Match(
            property("method"),
            List.of(
                new Branch(List.of("Total"), literal("#cc0000")),
                new Branch(List.of("Dreie", "Ram"), literal("#00cc00"))),
            literal("#888888"));
    Expression width =
        new Step(property("depth"), literal(1), List.of(new Stop(10, literal(3))));
    var marker =
        new Symbolizer.Marker(
            Graphic.of(
                new Graphic.Mark("star", new Paint(color, literal(1), null), null), 14),
            Unit.PIXEL);
    var line =
        new Symbolizer.Line(
            new Stroke(
                literal("#000000"), literal(1), width, List.of(), 0, null, null, null),
            null,
            Unit.PIXEL);
    StyleSheet sheet =
        new StyleSheet(
            null,
            null,
            EvalSettings.OGR_SQL,
            List.of(
                new LayerStyle(
                    "a",
                    null,
                    LayerStyle.Matching.ALL,
                    List.of(
                        new Rule(null, "Method", null, null, false, List.of(marker)),
                        new Rule(null, "Depth", null, null, false, List.of(line))))));
    String svg = Legend.write(sheet, LegendOptions.DEFAULT).value();
    Files.writeString(Path.of("target/driven.svg"), svg);
    assertEquals(
        List.of(
            "Method: Total",
            "Method: Dreie, Ram",
            "Method: other",
            "Depth: < 10",
            "Depth: ≥ 10"),
        texts(svg));
    assertTrue(svg.contains("#00cc00") && svg.contains("#888888"), svg);
    assertTrue(svg.contains("stroke-width=\"3\""), svg);
  }
}
