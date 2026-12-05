package dev.jdal.cli;

import dev.jdal.core.Dataset;
import dev.jdal.core.Jdal;
import dev.jdal.core.JdalException;
import dev.jdal.core.Layer;
import dev.jdal.feature.FeatureType;
import dev.jdal.styling.Converted;
import dev.jdal.styling.LayerStyle;
import dev.jdal.styling.StyleCheck;
import dev.jdal.styling.StyleSheet;
import dev.jdal.styling.Styles;
import dev.jdal.styling.WriteOptions;
import dev.jdal.styling.svg.Legend;
import dev.jdal.styling.svg.LegendOptions;
import dev.jdal.vsi.Vsi;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.invocation.CommandInvocation;
import org.aesh.command.option.Arguments;
import org.aesh.command.option.Option;

/** Converts a style sheet to another format, or draws its legend. */
@CommandDefinition(
    name = "style",
    description = "Converts a style sheet, or draws its legend: style SRC [DST]")
public class StyleCommand implements Command<CommandInvocation> {

  private static final String LEGEND = "legend";

  @Option(
      shortName = 'f',
      name = "format",
      description =
          "Output: a style format (maplibre) or 'legend' (SVG); default: legend for *.svg, else"
              + " maplibre")
  String format;

  @Option(
      name = "legend",
      description = "Also write the legend as SVG to this file",
      completer = org.aesh.command.impl.completer.FileOptionCompleter.class)
  String legend;

  @Option(
      name = "data",
      description = "Dataset with the styled layers: their field types are used and checked",
      completer = org.aesh.command.impl.completer.FileOptionCompleter.class)
  String data;

  @Option(
      name = "latitude",
      description = "Latitude maps are looked at, for zoom levels (default 0)")
  String latitude;

  @Option(
      name = "source",
      description = "Address of the data of a layer in the written style; {layer} is its name")
  String source;

  @Option(name = "scale", description = "Legend of what is drawn at this scale denominator")
  String scale;

  @Arguments(
      description = "SRC [DST]",
      completer = org.aesh.command.impl.completer.FileOptionCompleter.class)
  List<String> args;

  @Override
  public CommandResult execute(CommandInvocation invocation) {
    if (args == null || args.isEmpty() || args.size() > 2) {
      invocation.printErr("usage: jdal style [options] SRC [DST]");
      return CommandResult.USAGE_ERROR;
    }
    try {
      String target = args.size() > 1 ? args.get(1) : null;
      String to = format;
      if (to == null) {
        to = target != null && target.toLowerCase(Locale.ROOT).endsWith(".svg") ? LEGEND : "maplibre";
      }
      LegendOptions legendOptions =
          scale == null
              ? LegendOptions.DEFAULT
              : LegendOptions.DEFAULT.atScale(number("--scale", scale));
      double at = latitude == null ? 0 : number("--latitude", latitude);

      Converted<StyleSheet> read = Styles.read(args.get(0), at);
      StyleSheet style = read.value();
      List<String> notes = new ArrayList<>(read.notes());
      Map<String, FeatureType> types = data == null ? Map.of() : types(style, notes);

      String text;
      if (to.equalsIgnoreCase(LEGEND)) {
        Converted<String> drawn = Legend.write(style, legendOptions);
        notes.addAll(drawn.notes());
        text = drawn.value();
      } else {
        Converted<byte[]> written =
            Styles.format(to).write(style, new WriteOptions(types, at, source));
        notes.addAll(written.notes());
        text = new String(written.value(), StandardCharsets.UTF_8);
      }
      if (target == null) {
        invocation.println(text);
      } else {
        save(target, text);
      }
      if (legend != null) {
        Converted<String> drawn = Legend.write(style, legendOptions);
        notes.addAll(drawn.notes());
        save(legend, drawn.value());
      }
      notes.stream().distinct().forEach(n -> invocation.printErr("Warning: " + n));
      return CommandResult.SUCCESS;
    } catch (JdalException e) {
      invocation.printErr("ERROR: " + e.getMessage());
      return CommandResult.FAILURE;
    }
  }

  /** The feature types of the styled layers, telling of what does not fit them. */
  private Map<String, FeatureType> types(StyleSheet style, List<String> notes) {
    Map<String, FeatureType> types = new LinkedHashMap<>();
    try (Dataset ds = Jdal.open(data)) {
      for (LayerStyle layerStyle : style.layers()) {
        String name = layerStyle.layer();
        Layer layer =
            ds.layers().stream()
                .filter(l -> l.type().name().equalsIgnoreCase(name))
                .findFirst()
                .orElse(null);
        if (layer == null) {
          notes.add(data + " has no layer " + name);
          continue;
        }
        types.put(name, layer.type());
        for (String problem : StyleCheck.check(layerStyle, layer.type(), style.settings())) {
          notes.add("layer " + name + ", " + problem);
        }
      }
    }
    return types;
  }

  private static double number(String option, String value) {
    try {
      return Double.parseDouble(value);
    } catch (NumberFormatException e) {
      throw new JdalException(option + " is not a number: " + value);
    }
  }

  private static void save(String path, String text) {
    try {
      Vsi.global().writeString(path, text);
    } catch (IOException e) {
      throw new JdalException("Cannot write " + path + ": " + e.getMessage(), e);
    }
  }
}
