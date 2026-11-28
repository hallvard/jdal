package dev.jdal.mapping;

import dev.jdal.config.Config;
import dev.jdal.core.Dataset;
import dev.jdal.core.Jdal;
import dev.jdal.core.JdalException;
import dev.jdal.core.OpenInfo;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import dev.jdal.json.JsonValue;
import dev.jdal.vsi.Vsi;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Layers taken from several datasets, as one read-only dataset:
 *
 * <pre>
 * [{"location": "PG:dbname=gis password=${PGPASSWORD}", "layers": ["veg", "bru"]},
 *  {"location": "stations.xlsx",
 *   "options": {"X_POSSIBLE_NAMES": "lon", "Y_POSSIBLE_NAMES": "lat"},
 *   "mapping": {"layers": {"Ark1": {"name": "stations"}}}}]
 * </pre>
 *
 * Each source has a {@code location}, and may have open {@code options}, the {@code layers} to take
 * (by the source's names; all without it) and a {@code mapping}, either as in a {@link Mapping} file
 * or the path of one. In the location and the option values, {@code ${NAME}} stands for the setting
 * {@code NAME} ({@link Config}), so that passwords need not be written down.
 *
 * <p>The layers keep the order of the sources. Two of them cannot have the same name: a mapping can
 * rename one.
 *
 * @param sources in the order of their layers
 */
public record Sources(List<Source> sources) {

  /**
   * @param location as given to {@link Jdal#open(String)}, with settings filled in
   * @param options open options
   * @param layers the source's names of the layers to take; empty for all
   * @param mapping how the source is seen, or null
   */
  public record Source(
      String location, Map<String, String> options, List<String> layers, Mapping mapping) {
    public Source {
      options = Map.copyOf(options);
      layers = List.copyOf(layers);
    }

    /** Without the location, which may hold a password. */
    @Override
    public String toString() {
      return "Source[layers=" + layers + "]";
    }
  }

  private static final Pattern SETTING = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_.]*)}");

  public Sources {
    sources = List.copyOf(sources);
    if (sources.isEmpty()) throw error("there is no source");
  }

  /**
   * Reads the array of sources.
   *
   * @param directory that relative file names start from, or null for the current directory
   * @param settings the value of a setting, or null
   */
  public static Sources parse(
      JsonValue json, String directory, UnaryOperator<String> settings) {
    if (!(json instanceof JsonArray array)) throw error("sources must be an array");
    var out = new ArrayList<Source>();
    for (JsonValue v : array) {
      out.add(source(v, "source " + (out.size() + 1), directory, settings));
    }
    return new Sources(out);
  }

  /** As {@link #parse(JsonValue, String, UnaryOperator)}, with the settings of this process. */
  public static Sources parse(JsonValue json, String directory) {
    return parse(json, directory, Config.global()::get);
  }

  private static Source source(
      JsonValue value, String where, String directory, UnaryOperator<String> settings) {
    if (!(value instanceof JsonObject o)) throw error(where + " must be an object");
    for (String member : o.members().keySet()) {
      if (!List.of("location", "options", "layers", "mapping").contains(member)) {
        throw error(
            "unknown member '"
                + member
                + "' in "
                + where
                + " (expected location, options, layers, mapping)");
      }
    }
    String location =
        resolve(expand(text(o.get("location"), where + ", location"), where, settings), directory);
    var options = new LinkedHashMap<String, String>();
    if (o.has("options")) {
      if (!(o.get("options") instanceof JsonObject all)) {
        throw error(where + ", options must be an object");
      }
      all.members()
          .forEach(
              (key, v) -> {
                String at = where + ", option '" + key + "'";
                if (!(v instanceof JsonString s)) throw error(at + " must be a string");
                options.put(key, expand(s.value(), at, settings));
              });
    }
    var layers = new ArrayList<String>();
    if (o.has("layers")) {
      if (!(o.get("layers") instanceof JsonArray a) || a.size() == 0) {
        throw error(where + ", layers must be a list of layer names");
      }
      a.forEach(v -> layers.add(text(v, where + ", a layer")));
    }
    Mapping mapping = null;
    if (o.has("mapping")) {
      mapping =
          o.get("mapping") instanceof JsonString file
              ? Mapping.read(resolve(file.value(), directory))
              : Mapping.parse(o.get("mapping").toString());
    }
    return new Source(location, options, layers, mapping);
  }

  private static String text(JsonValue value, String where) {
    if (value instanceof JsonString s && !s.value().isBlank()) return s.value();
    throw error(where + " must be a non-empty string");
  }

  private static String expand(String text, String where, UnaryOperator<String> settings) {
    Matcher m = SETTING.matcher(text);
    var out = new StringBuilder();
    while (m.find()) {
      String value = settings.apply(m.group(1));
      if (value == null) throw error(where + ": the setting " + m.group(1) + " is not set");
      m.appendReplacement(out, Matcher.quoteReplacement(value));
    }
    return m.appendTail(out).toString();
  }

  /** A relative file name seen from {@code directory}; connection strings are left as they are. */
  private static String resolve(String location, String directory) {
    if (directory == null
        || directory.isEmpty()
        || !new OpenInfo(location, Map.of()).isPath()
        || location.startsWith("/")
        || location.startsWith("~")
        || location.startsWith("file:")
        || location.matches("^[A-Za-z]:.*")) {
      return location;
    }
    return directory.replaceAll("/+$", "") + "/" + location;
  }

  /**
   * Opens every source and returns their layers as one dataset; closing it closes them all.
   *
   * @throws JdalException if a source cannot be opened or lacks a layer, or if two layers have the
   *     same name
   */
  public Dataset open() {
    var opened = new ArrayList<Dataset>();
    boolean done = false;
    try {
      var layers = new ArrayList<CombinedDataset.Part>();
      for (int i = 0; i < sources.size(); i++) {
        Source source = sources.get(i);
        String where = "source " + (i + 1);
        Dataset dataset;
        try {
          dataset = Jdal.open(Vsi.expandHome(source.location()), false, source.options());
        } catch (JdalException e) {
          throw new JdalException("Cannot open " + where + ": " + e.getMessage(), e);
        }
        opened.add(dataset);
        // a mapped dataset has the layers of its source, in the same order
        Dataset view = source.mapping() == null ? dataset : source.mapping().apply(dataset);
        for (String name : source.layers()) {
          if (dataset.layers().stream().noneMatch(l -> l.name().equalsIgnoreCase(name))) {
            throw error("no layer '" + name + "' in " + where);
          }
        }
        for (int j = 0; j < dataset.layers().size(); j++) {
          String name = dataset.layers().get(j).name();
          if (source.layers().isEmpty()
              || source.layers().stream().anyMatch(name::equalsIgnoreCase)) {
            layers.add(new CombinedDataset.Part(i + 1, view.layers().get(j)));
          }
        }
      }
      Dataset combined = new CombinedDataset(opened, layers);
      done = true;
      return combined;
    } finally {
      if (!done) CombinedDataset.close(opened);
    }
  }

  static JdalException error(String message) {
    return new JdalException("Sources: " + message);
  }
}
