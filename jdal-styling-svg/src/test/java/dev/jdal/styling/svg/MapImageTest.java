package dev.jdal.styling.svg;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.expr.EvalSettings;
import dev.jdal.expr.Expression;
import dev.jdal.expr.WhereFilter.Cmp;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldType;
import dev.jdal.geom.Envelope;
import dev.jdal.geom.Geometry;
import dev.jdal.geom.GeometryType;
import dev.jdal.geom.Wkt;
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
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

class MapImageTest {

  private static final FeatureType TYPE =
      FeatureType.of(
          "things",
          GeometryType.UNKNOWN,
          null,
          List.of(FieldDefn.of("kind", FieldType.STRING), FieldDefn.of("name", FieldType.STRING)));

  private static Rule rule(Expression filter, ScaleRange scales, Symbolizer... symbolizers) {
    return new Rule(null, null, filter, scales, false, List.of(symbolizers));
  }

  private static Document draw(List<Rule> rules, double scale, Object... features)
      throws Exception {
    LayerStyle layer = new LayerStyle("things", null, LayerStyle.Matching.ALL, rules);
    StyleSheet style = new StyleSheet(null, null, EvalSettings.OGR_SQL, List.of(layer));
    List<String> notes = new ArrayList<>();
    MapImage image =
        new MapImage(
            style,
            style.layers(),
            TYPE,
            new MapImage.Frame(new Envelope(0, 0, 1000, 500), 200, 100, scale, scale, 10, "x-"),
            notes::add);
    for (int i = 0; i < features.length; i += 3) {
      var builder = Feature.builder(TYPE).geometry((Geometry) Wkt.read((String) features[i]));
      if (features[i + 1] != null) builder.set("kind", (String) features[i + 1]);
      if (features[i + 2] != null) builder.set("name", (String) features[i + 2]);
      image.add(builder.build(), "id" + (i / 3 + 1));
    }
    String svg = image.write(Map.of("data-count", features.length / 3));
    return DocumentBuilderFactory.newNSInstance()
        .newDocumentBuilder()
        .parse(new ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)));
  }

  private static List<Element> all(Document d, String name) {
    var nodes = d.getElementsByTagNameNS("*", name);
    List<Element> all = new ArrayList<>();
    for (int i = 0; i < nodes.getLength(); i++) all.add((Element) nodes.item(i));
    return all;
  }

  private static Symbolizer marker(String color) {
    return new Symbolizer.Marker(
        Graphic.of(new Graphic.Mark("circle", Paint.of(color), null), 6), Unit.PIXEL);
  }

  @Test
  void pointsShareTheirSymbolsAndCarryTheirIds() throws Exception {
    Expression rock =
        Expression.compare(Cmp.EQ, Expression.property("kind"), Expression.literal("rock"));
    Document d =
        draw(
            List.of(
                rule(rock, null, marker("#ff0000")),
                rule(Expression.not(rock), null, marker("#0000ff"))),
            5000,
            "POINT (500 250)", "rock", null,
            "POINT (0 500)", "rock", null,
            "MULTIPOINT ((1000 0), (100 400))", "clay", null);
    assertEquals("3", d.getDocumentElement().getAttribute("data-count"));
    // two looks, four places
    assertEquals(2, all(d, "circle").size());
    List<Element> uses = all(d, "use");
    assertEquals(4, uses.size());
    assertEquals("100", uses.getFirst().getAttribute("x"));
    assertEquals("50", uses.getFirst().getAttribute("y"));
    assertEquals("#x-s1", uses.getFirst().getAttribute("href"));
    assertEquals("id1", ((Element) uses.getFirst().getParentNode()).getAttribute("data-id"));
  }

  @Test
  void areasAndLinesArePaths() throws Exception {
    Symbolizer fill =
        new Symbolizer.Fill(Paint.of("#00ff00"), Stroke.of("#000000", 2), Unit.PIXEL);
    Symbolizer line = new Symbolizer.Line(Stroke.of("#123456", 1), null, Unit.PIXEL);
    Document d =
        draw(
            List.of(rule(null, null, fill, line)),
            5000,
            "POLYGON ((0 0, 500 0, 500 500, 0 0), (400 100, 450 100, 450 200, 400 100))", null, null,
            "LINESTRING (0 0, 0.1 0.1, 1000 500)", null, null);
    List<Element> paths = all(d, "path");
    assertEquals(3, paths.size());
    assertEquals("M0 100L100 100L100 0ZM80 80L90 80L90 60Z", paths.get(0).getAttribute("d"));
    assertEquals("evenodd", paths.get(0).getAttribute("fill-rule"));
    // the outline of the area, then the line, without the point that falls on its start
    assertEquals("none", paths.get(1).getAttribute("fill"));
    assertEquals("M0 100L200 0", paths.get(2).getAttribute("d"));
  }

  @Test
  void outlinesStayOnTopWhereTheStyleDrawsBySymbolizer() throws Exception {
    Symbolizer fill = new Symbolizer.Fill(Paint.of("#00ff00"), null, Unit.PIXEL);
    Symbolizer line = new Symbolizer.Line(Stroke.of("#000000", 2), null, Unit.PIXEL);
    for (LayerStyle.Order order : LayerStyle.Order.values()) {
      LayerStyle layer =
          new LayerStyle(
              "things", null, LayerStyle.Matching.ALL, List.of(rule(null, null, fill, line)), order);
      MapImage image =
          new MapImage(
              new StyleSheet(null, null, EvalSettings.OGR_SQL, List.of(layer)),
              List.of(layer),
              TYPE,
              new MapImage.Frame(new Envelope(0, 0, 10, 10), 10, 10, 1, 1, 1, ""),
              n -> {});
      for (String x : List.of("1", "5")) {
        image.add(
            Feature.builder(TYPE)
                .geometry((Geometry) Wkt.read("POLYGON ((" + x + " 1, 9 1, 9 9, " + x + " 1))"))
                .build(),
            x);
      }
      List<String> drawn =
          java.util.regex.Pattern.compile("fill=\"(#00ff00|none)\"")
              .matcher(image.write(Map.of()))
              .results()
              .map(m -> m.group(1).equals("none") ? "line" : "fill")
              .toList();
      assertEquals(
          order == LayerStyle.Order.BY_FEATURE
              ? List.of("fill", "line", "fill", "line")
              : List.of("fill", "fill", "line", "line"),
          drawn);
    }
  }

  @Test
  void rulesFollowTheScale() throws Exception {
    List<Rule> rules = List.of(rule(null, new ScaleRange(0, 1000), marker("#ff0000")));
    assertEquals(1, all(draw(rules, 500, "POINT (1 1)", null, null), "use").size());
    assertEquals(0, all(draw(rules, 2000, "POINT (1 1)", null, null), "use").size());
  }

  @Test
  void patternsAreDefinedOnce() throws Exception {
    Graphic hatch =
        Graphic.of(new Graphic.Mark("slash", null, Stroke.of("#000000", 1)), 8);
    Symbolizer fill =
        new Symbolizer.Fill(
            new Paint(Expression.literal("#000000"), Expression.literal(1.0), hatch),
            null,
            Unit.PIXEL);
    Document d =
        draw(
            List.of(rule(null, null, fill)),
            5000,
            "POLYGON ((0 0, 500 0, 500 500, 0 0))", null, null,
            "POLYGON ((500 0, 900 0, 900 500, 500 0))", null, null);
    assertEquals(1, all(d, "pattern").size());
    assertEquals("x-0-0-p1", all(d, "pattern").getFirst().getAttribute("id"));
    for (Element path : all(d, "path")) assertEquals("url(#x-0-0-p1)", path.getAttribute("fill"));
  }

  @Test
  void labelsAreOnTopAndDataCannotBreakTheDocument() throws Exception {
    Symbolizer text =
        new Symbolizer.Text(
            Expression.property("name"),
            new Font(List.of(), "normal", "normal", Expression.literal(12.0)),
            Paint.of("#000000"),
            null,
            new Placement.AtPoint(0.5, 0.5, 0, 0, 0),
            Unit.PIXEL);
    Document d =
        draw(
            List.of(rule(null, null, marker("#ff0000"), text)),
            5000,
            "POINT (500 250)", null, "<script> & \"\u0001B",
            "POINT (1 1)", null, null);
    List<Element> texts = all(d, "text");
    assertEquals(1, texts.size());
    assertEquals("<script> & \"B", texts.getFirst().getTextContent());
    assertTrue(all(d, "script").isEmpty());
  }
}
