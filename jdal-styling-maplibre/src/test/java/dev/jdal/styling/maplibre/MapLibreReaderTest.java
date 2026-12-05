package dev.jdal.styling.maplibre;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.JdalException;
import dev.jdal.expr.Expression;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldType;
import dev.jdal.styling.Converted;
import dev.jdal.styling.Graphic;
import dev.jdal.styling.LayerMatcher;
import dev.jdal.styling.LayerStyle;
import dev.jdal.styling.Placement;
import dev.jdal.styling.Rule;
import dev.jdal.styling.StyleSheet;
import dev.jdal.styling.Styles;
import dev.jdal.styling.Symbolizer;
import dev.jdal.styling.WriteOptions;
import dev.jdal.testkit.Autotest;
import dev.jdal.vsi.Vsi;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MapLibreReaderTest {

  private static Converted<StyleSheet> read(String layers) {
    String style = "{\"version\":8,\"sources\":{},\"layers\":[" + layers.replace('\'', '"') + "]}";
    return new MapLibreFormat().read(style.getBytes(StandardCharsets.UTF_8), null);
  }

  private static Rule rule(Converted<StyleSheet> style) {
    return style.value().layers().getFirst().rules().getFirst();
  }

  private static Object literal(Expression e) {
    return ((Expression.Literal) e).value();
  }

  private static final FeatureType TYPE =
      FeatureType.of(
          "wells",
          List.of(
              FieldDefn.of("depth", FieldType.INTEGER), FieldDefn.of("kind", FieldType.STRING)));

  private static Feature well(Integer depth, String kind) {
    var builder = Feature.builder(TYPE);
    if (depth != null) builder.set("depth", depth);
    if (kind != null) builder.set("kind", kind);
    return builder.build();
  }

  private static boolean draws(String filter, Feature feature) {
    Converted<StyleSheet> style =
        read("{'id':'a','type':'circle','source':'wells','filter':" + filter + "}");
    LayerStyle layer = style.value().layers().getFirst();
    return !LayerMatcher.of(layer, TYPE, style.value().settings(), m -> {})
        .rules(feature, Double.NaN)
        .isEmpty();
  }

  @Test
  void filtersHoldAsInMapLibre() {
    Feature deep = well(20, "Rock"), unknown = well(null, null);
    String expression = "['all',['>',['get','depth'],10],['==',['get','kind'],'Rock']]";
    assertTrue(draws(expression, deep));
    assertFalse(draws(expression, well(20, "rock")));
    assertFalse(draws(expression, unknown));
    // missing is a value: unequal to every other
    assertTrue(draws("['!=',['get','kind'],'Rock']", unknown));
    assertTrue(draws("['==',['get','kind'],null]", unknown));
    assertTrue(draws("['match',['get','kind'],['Rock','Clay'],true,false]", deep));
    assertFalse(draws("['in',['get','kind'],['literal',['Clay']]]", deep));
    assertTrue(draws("['in','oc',['get','kind']]", deep));
    assertTrue(draws("['has','depth']", deep));
    assertFalse(draws("['!',['has','depth']]", deep));
    assertTrue(
        draws("['==',['downcase',['to-string',['get','kind']]],'rock']", well(1, "ROCK")));
  }

  @Test
  void theOlderFiltersAreUnderstood() {
    Feature deep = well(20, "Rock");
    assertTrue(draws("['all',['>=','depth',20],['in','kind','Clay','Rock']]", deep));
    assertFalse(draws("['!in','kind','Rock']", deep));
    assertTrue(draws("['none',['==','kind','Clay']]", deep));
    assertTrue(draws("['all',['==','$type','Point'],['has','kind']]", deep));
  }

  @Test
  void aFilterThatCannotBeSaidDropsTheLayer() {
    var style =
        read("{'id':'a','type':'circle','source':'s','filter':['within',{'type':'Polygon'}]}");
    assertTrue(style.value().layers().isEmpty());
    assertTrue(style.notes().getFirst().contains("layer a: the filter uses"), style.notes()::toString);
  }

  @Test
  void colorsWithAlphaBecomeColorAndOpacity() {
    var fill =
        (Symbolizer.Fill)
            rule(
                    read(
                        "{'id':'a','type':'fill','source':'s','paint':{"
                            + "'fill-color':'rgba(146, 246, 241, 0.5)','fill-opacity':0.8}}"))
                .symbolizers()
                .getFirst();
    assertEquals("#92f6f1", literal(fill.fill().color()));
    assertEquals(0.4, (Double) literal(fill.fill().opacity()), 1e-9);
    var line =
        (Symbolizer.Line)
            rule(
                    read(
                        "{'id':'a','type':'line','source':'s','paint':{'line-color':"
                            + "['match',['get','kind'],'Rock','#f00','hsl(240,100%,50%)'],"
                            + "'line-width':2,'line-dasharray':[3,1],'line-offset':4}}"))
                .symbolizers()
                .getFirst();
    var match = (Expression.Match) line.stroke().color();
    assertEquals("#ff0000", literal(match.branches().getFirst().result()));
    assertEquals("#0000ff", literal(match.otherwise()));
    assertEquals(1.0, literal(line.stroke().opacity()));
    assertEquals(List.of(6.0, 2.0), line.stroke().dashes());
    assertEquals(-4.0, literal(line.offset()));
  }

  @Test
  void layersBecomeRulesOfTheirDataLayer() {
    var style =
        read(
            "{'id':'bg','type':'raster','source':'osm'},"
                + "{'id':'area','type':'fill','source':'v','source-layer':'areas','minzoom':10},"
                + "{'id':'edge','type':'line','source':'v','source-layer':'areas','minzoom':10},"
                + "{'id':'hidden','type':'line','source':'v','source-layer':'areas',"
                + "'layout':{'visibility':'none'}},"
                + "{'id':'dots','type':'circle','source':'v','source-layer':'wells',"
                + "'paint':{'circle-radius':['interpolate',['linear'],['zoom'],5,1,10,3],"
                + "'circle-blur':1}}");
    List<LayerStyle> layers = style.value().layers();
    assertEquals(List.of("areas", "wells"), layers.stream().map(LayerStyle::layer).toList());
    // same filter and zoom levels: one rule, drawn as one
    assertEquals(1, layers.getFirst().rules().size());
    assertEquals(2, layers.getFirst().rules().getFirst().symbolizers().size());
    var scales = layers.getFirst().rules().getFirst().scales();
    assertEquals(0, scales.min());
    assertEquals(272989.39, scales.max(), 1);
    var marker = (Symbolizer.Marker) layers.get(1).rules().getFirst().symbolizers().getFirst();
    var size = (Expression.Interpolate) marker.graphic().size();
    assertEquals(6.0, literal(size.stops().getLast().result()));
    assertTrue(style.notes().contains("background layers left out: bg"), style.notes()::toString);
    assertTrue(style.notes().contains("layer hidden: hidden; left out"));
    assertTrue(style.notes().contains("layer dots: circle-blur is not supported"));
  }

  @Test
  void functionsWithStops() {
    var marker =
        (Symbolizer.Marker)
            rule(
                    read(
                        "{'id':'a','type':'circle','source':'s','paint':{"
                            + "'circle-radius':{'stops':[[5,1],[10,2]]},"
                            + "'circle-color':{'property':'kind','type':'categorical',"
                            + "'stops':[['Rock','red']],'default':'blue'}}}"))
                .symbolizers()
                .getFirst();
    assertInstanceOf(Expression.Interpolate.class, marker.graphic().size());
    var color = (Expression.Match) ((Graphic.Mark) marker.graphic().source()).fill().color();
    assertEquals("#0000ff", literal(color.otherwise()));
  }

  @Test
  void labels() {
    var text =
        (Symbolizer.Text)
            rule(
                    read(
                        "{'id':'a','type':'symbol','source':'s','layout':{"
                            + "'text-field':'{kind}, {depth} m','text-size':10,"
                            + "'text-font':['Open Sans Bold'],'text-anchor':'bottom-left',"
                            + "'text-offset':[1,-2]},'paint':{'text-halo-width':2,"
                            + "'text-halo-color':'#fff'}}"))
                .symbolizers()
                .getFirst();
    assertEquals(4, ((Expression.Concat) text.label()).parts().size());
    assertEquals(List.of("Open Sans"), text.font().families());
    assertEquals("bold", text.font().weight());
    assertEquals(new Placement.AtPoint(0, 0, 10, 20, 0), text.placement());
    assertEquals("#ffffff", literal(text.halo().fill().color()));
  }

  /** The reader needs only the signature and the size of the sheet. */
  private static byte[] sheet() {
    return ByteBuffer.allocate(33)
        .put(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 26, '\n'})
        .putInt(13)
        .put("IHDR".getBytes(StandardCharsets.US_ASCII))
        .putInt(40)
        .putInt(20)
        .array();
  }

  @Test
  void iconsComeFromTheSpriteBesideTheStyle() throws Exception {
    String dir = Autotest.vsimem();
    Vsi.global()
        .writeString(
            dir + "/icons.json",
            "{\"well\":{\"x\":8,\"y\":0,\"width\":24,\"height\":20,\"pixelRatio\":2}}");
    Vsi.global().writeBytes(dir + "/icons.png", sheet());
    String style =
        "{\"version\":8,\"sprite\":\"icons\",\"sources\":{},\"layers\":[{\"id\":\"a\","
            + "\"type\":\"symbol\",\"source\":\"wells\",\"layout\":{\"icon-size\":2,"
            + "\"icon-image\":[\"match\",[\"get\",\"kind\"],\"Rock\",\"well\",\"none\"]}}]}";
    Vsi.global().writeString(dir + "/style.json", style);
    Converted<StyleSheet> read = Styles.read(dir + "/style.json");
    // one rule for each image the style has
    List<Rule> rules = read.value().layers().getFirst().rules();
    assertEquals(1, rules.size());
    var graphic = ((Symbolizer.Marker) rules.getFirst().symbolizers().getFirst()).graphic();
    assertEquals(20.0, literal(graphic.size()));
    String address = ((Graphic.External) graphic.source()).href();
    String svg =
        new String(
            Base64.getDecoder().decode(address.substring(address.indexOf(',') + 1)),
            StandardCharsets.UTF_8);
    assertTrue(svg.contains("width=\"12.0\" height=\"10.0\" viewBox=\"8 0 24 20\""), svg);
    assertTrue(svg.contains("<image width=\"40\" height=\"20\""), svg);
    assertTrue(
        read.notes().stream().anyMatch(n -> n.contains("the image none is not in")),
        read.notes()::toString);
  }

  @Test
  void aStyleCannotNameOtherFiles() {
    String style = "{\"version\":8,\"sprite\":\"/etc/hosts\",\"layers\":[]}";
    var read =
        new MapLibreFormat()
            .read(style.getBytes(StandardCharsets.UTF_8), "/vsimem/x/style.json");
    assertTrue(read.notes().getFirst().contains("is not read"), read.notes()::toString);
  }

  @Test
  void recognisesItsOwnFormat() {
    MapLibreFormat format = new MapLibreFormat();
    assertTrue(format.identify("{\"version\":8,\"layers\":[]}".getBytes(), "s.json"));
    assertFalse(format.identify("{\"type\":\"FeatureCollection\"}".getBytes(), "f.json"));
    assertFalse(format.identify("<StyledLayerDescriptor/>".getBytes(), "s.sld"));
    assertThrows(JdalException.class, () -> format.read("{".getBytes(), null));
  }

  /** What was written from SLD reads back to rules taking the same features. */
  @Test
  void aWrittenStyleReadsBackWithTheSameRules() {
    String sld =
        """
        <StyledLayerDescriptor version="1.0.0" xmlns="http://www.opengis.net/sld"
            xmlns:ogc="http://www.opengis.net/ogc">
          <NamedLayer><Name>wells</Name><UserStyle><FeatureTypeStyle>
            <Rule><Title>Deep rock</Title><ogc:Filter><ogc:And>
              <ogc:PropertyIsGreaterThan><ogc:PropertyName>depth</ogc:PropertyName>
                <ogc:Literal>10</ogc:Literal></ogc:PropertyIsGreaterThan>
              <ogc:PropertyIsEqualTo matchCase="false"><ogc:PropertyName>kind</ogc:PropertyName>
                <ogc:Literal>Rock</ogc:Literal></ogc:PropertyIsEqualTo>
              </ogc:And></ogc:Filter>
              <PointSymbolizer><Graphic><Mark><WellKnownName>star</WellKnownName>
              </Mark><Size>12</Size></Graphic></PointSymbolizer></Rule>
            <Rule><Title>Other</Title><ElseFilter/>
              <PointSymbolizer><Graphic><Mark><WellKnownName>circle</WellKnownName>
              </Mark><Size>8</Size></Graphic></PointSymbolizer></Rule>
          </FeatureTypeStyle></UserStyle></NamedLayer>
        </StyledLayerDescriptor>
        """;
    StyleSheet original =
        Styles.format("sld").read(sld.getBytes(StandardCharsets.UTF_8), null).value();
    var options = new WriteOptions(Map.of("wells", TYPE), 0, null);
    byte[] written = new MapLibreFormat().write(original, options).value();
    StyleSheet back = new MapLibreFormat().read(written, null).value();
    var before =
        LayerMatcher.of(original.layers().getFirst(), TYPE, original.settings(), m -> {});
    var after = LayerMatcher.of(back.layers().getFirst(), TYPE, back.settings(), m -> {});
    for (Feature f :
        List.of(well(20, "ROCK"), well(20, "Clay"), well(5, "rock"), well(null, null))) {
      assertEquals(
          before.rules(f, Double.NaN).stream().map(Rule::title).toList(),
          after.rules(f, Double.NaN).stream().map(Rule::title).toList(),
          () -> f.toString());
    }
    // the second writing has the images of the first
    String again = new String(new MapLibreFormat().write(back, options).value());
    assertTrue(again.contains("\"jdal:images\""), again);
    assertTrue(again.contains("\"circle-radius\":4.0"), again);
  }
}
