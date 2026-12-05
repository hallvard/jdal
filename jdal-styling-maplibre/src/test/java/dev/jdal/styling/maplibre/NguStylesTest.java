package dev.jdal.styling.maplibre;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.styling.Converted;
import dev.jdal.styling.LayerStyle;
import dev.jdal.styling.Rule;
import dev.jdal.styling.StyleSheet;
import dev.jdal.styling.Styles;
import dev.jdal.styling.Symbolizer;
import dev.jdal.styling.WriteOptions;
import dev.jdal.styling.svg.Legend;
import dev.jdal.styling.svg.LegendOptions;
import dev.jdal.testkit.Autotest;
import dev.jdal.vsi.Vsi;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/** NGU's published styles (see the README beside them), with a sprite made up here. */
class NguStylesTest {

  private static final List<String> NAMES =
      List.of(
          "deformasjonmaling",
          "geotekniskborehull",
          "geotekniskborehullunders",
          "geotekniskfeltunders",
          "geoteknisktolketlag",
          "geoteknisktolketpunkt",
          "geotekniskunders",
          "grunnundersokelser_utvidet_kart",
          "grunnundersokelser_utvidet_kart2");

  private static Converted<StyleSheet> read(String name) throws Exception {
    String text;
    try (var in = NguStylesTest.class.getResourceAsStream("/ngu/style-" + name + ".json")) {
      text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    // not from the network
    String dir = Autotest.vsimem();
    text = text.replace("https://geo.ngu.no/kart/images/sprites/nadag/sprite", "icons");
    Vsi.global().writeString(dir + "/style.json", text);
    Vsi.global()
        .writeString(
            dir + "/icons.json",
            "{\"borhull.png\":{\"x\":1,\"y\":1,\"width\":12,\"height\":12,\"pixelRatio\":1}}");
    byte[] sheet =
        ByteBuffer.allocate(33)
            .put(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 26, '\n'})
            .putInt(13)
            .put("IHDR".getBytes(StandardCharsets.US_ASCII))
            .putInt(14)
            .putInt(14)
            .array();
    Vsi.global().writeBytes(dir + "/icons.png", sheet);
    return Styles.read(dir + "/style.json", 63);
  }

  @Test
  void allAreReadWrittenAndGivenLegends() throws Exception {
    for (String name : NAMES) {
      Converted<StyleSheet> read = read(name);
      assertFalse(read.value().layers().isEmpty(), name);
      // nothing but what is left out on purpose
      for (String note : read.notes()) {
        assertTrue(
            note.contains("hidden; left out")
                || note.startsWith("background layers left out")
                || note.startsWith("zoom levels are turned into scales"),
            name + ": " + note);
      }
      var written = new MapLibreFormat().write(read.value(), WriteOptions.DEFAULT);
      assertTrue(new String(written.value(), StandardCharsets.UTF_8).contains("\"layers\""));
      assertTrue(Legend.write(read.value(), LegendOptions.DEFAULT).value().startsWith("<svg"));
    }
  }

  @Test
  void theCombinedStyle() throws Exception {
    StyleSheet style = read("grunnundersokelser_utvidet_kart2").value();
    assertEquals(
        List.of("geotekniskunders", "geotekniskborehull"),
        style.layers().stream().map(LayerStyle::layer).toList());
    Rule areas = style.layers().getFirst().rules().getFirst();
    assertEquals(2, areas.symbolizers().size());
    assertInstanceOf(Symbolizer.Fill.class, areas.symbolizers().getFirst());
    assertInstanceOf(Symbolizer.Line.class, areas.symbolizers().getLast());
    Rule boreholes = style.layers().getLast().rules().getFirst();
    var marker = assertInstanceOf(Symbolizer.Marker.class, boreholes.symbolizers().getFirst());
    assertEquals(
        "12.0", String.valueOf(((dev.jdal.expr.Expression.Literal) marker.graphic().size()).value()));
  }
}
