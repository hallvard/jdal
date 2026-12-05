package dev.jdal.cli;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.aesh.AeshRuntimeRunner;
import org.aesh.command.CommandResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StyleCommandTest {

  @TempDir Path dir;

  private static final String SLD =
      """
      <StyledLayerDescriptor version="1.0.0" xmlns="http://www.opengis.net/sld"
          xmlns:ogc="http://www.opengis.net/ogc">
        <NamedLayer><Name>wells</Name><UserStyle><FeatureTypeStyle>
          <Rule><Title>Deep</Title>
            <ogc:Filter><ogc:PropertyIsGreaterThan>
              <ogc:PropertyName>depth</ogc:PropertyName><ogc:Literal>10</ogc:Literal>
            </ogc:PropertyIsGreaterThan></ogc:Filter>
            <PointSymbolizer><Graphic><Mark><WellKnownName>circle</WellKnownName>
              <Fill><CssParameter name="fill">#0000ff</CssParameter></Fill>
            </Mark><Size>8</Size></Graphic></PointSymbolizer>
          </Rule>
        </FeatureTypeStyle></UserStyle></NamedLayer>
      </StyledLayerDescriptor>
      """;

  private static int run(String... args) {
    CommandResult r =
        AeshRuntimeRunner.builder().command(JdalCommand.class).args(args).execute();
    return r.getExitCode();
  }

  private String style() throws Exception {
    return Files.writeString(dir.resolve("wells.sld"), SLD).toString();
  }

  @Test
  void convertsSldToAMapLibreStyleAndALegend() throws Exception {
    Path out = dir.resolve("wells.json");
    Path legend = dir.resolve("wells.svg");
    List<String> args =
        new ArrayList<>(List.of("style", style(), out.toString(), "--legend", legend.toString()));
    args.addAll(List.of("--latitude", "63", "--source", "https://example.org/{layer}"));
    assertEquals(0, run(args.toArray(String[]::new)));
    String json = Files.readString(out);
    assertTrue(json.contains("\"circle-color\""), json);
    assertTrue(json.contains("https://example.org/wells"), json);
    assertTrue(Files.readString(legend).contains(">Deep</text>"));
  }

  @Test
  void anSvgDestinationIsALegend() throws Exception {
    Path out = dir.resolve("legend.svg");
    assertEquals(0, run("style", style(), out.toString()));
    assertTrue(Files.readString(out).startsWith("<svg"));
  }

  @Test
  void fieldTypesComeFromTheData() throws Exception {
    Path data = Files.writeString(dir.resolve("wells.csv"), "depth\n12\n");
    Files.writeString(dir.resolve("wells.csvt"), "Integer\n");
    Path out = dir.resolve("typed.json");
    assertEquals(0, run("style", "--data", data.toString(), style(), out.toString()));
    // a number field compares as a number, without conversion
    String json = Files.readString(out).replaceAll("\\s", "");
    assertTrue(json.contains("[\">\",[\"get\",\"depth\"],10"), json);
  }

  @Test
  void failuresAndBadUse() throws Exception {
    assertEquals(1, run("style", dir.resolve("none.sld").toString()));
    assertEquals(1, run("style", "-f", "qml", style()));
    assertEquals(1, run("style", "--latitude", "north", style()));
    assertEquals(CommandResult.USAGE_ERROR.getExitCode(), run("style"));
  }
}
