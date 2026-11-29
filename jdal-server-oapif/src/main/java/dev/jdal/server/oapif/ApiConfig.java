package dev.jdal.server.oapif;

import dev.jdal.core.JdalException;
import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonException;
import dev.jdal.json.JsonNumber;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import dev.jdal.json.JsonValue;
import dev.jdal.mapping.Sources;
import dev.jdal.srs.SpatialReference;
import dev.jdal.vsi.Vsi;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * An API described in JSON: the {@link Sources} of its layers and how they are served.
 *
 * <pre>
 * {"title": "Roads and stations",
 *  "crs": ["EPSG:25833"],
 *  "downloadLimit": 50000,
 *  "sources": [{"location": "PG:dbname=gis", "layers": ["roads"]},
 *              {"location": "stations.gpkg"}]}
 * </pre>
 *
 * Only {@code sources} is required. The other members are {@code title}, {@code baseUrl}, {@code
 * crs}, {@code downloadLimit}, {@code connections} and {@code concurrentDownloads}, as in {@link
 * ServerOptions}. The same file serves locally ({@code jdal serve --config}) and in an application:
 *
 * <pre>{@code
 * FeatureApi api = ApiConfig.read("api.json").open();
 * }</pre>
 *
 * @param sources where the layers come from
 * @param options how they are served
 */
public record ApiConfig(Sources sources, ServerOptions options) {

  private static final Set<String> MEMBERS =
      Set.of(
          "sources",
          "title",
          "baseUrl",
          "crs",
          "downloadLimit",
          "connections",
          "concurrentDownloads");

  /**
   * Reads a configuration file (any path that the virtual file system reads). Relative file names in
   * it start from its directory.
   */
  public static ApiConfig read(String path) {
    String text;
    try {
      text = Vsi.global().readString(Vsi.expandHome(path));
    } catch (IOException e) {
      throw new JdalException("Cannot read configuration " + path + ": " + e.getMessage(), e);
    }
    int slash = path.lastIndexOf('/');
    return parse(text, slash < 0 ? null : path.substring(0, slash + 1));
  }

  /** Parses the JSON form; relative file names start from the current directory. */
  public static ApiConfig parse(String json) {
    return parse(json, null);
  }

  private static ApiConfig parse(String json, String directory) {
    JsonValue value;
    try {
      value = Json.parse(json);
    } catch (JsonException e) {
      throw error("not valid JSON: " + e.getMessage());
    }
    if (!(value instanceof JsonObject o)) throw error("it must be an object");
    for (String member : o.members().keySet()) {
      if (!MEMBERS.contains(member)) {
        throw error(
            "unknown member '"
                + member
                + "' (expected "
                + String.join(", ", MEMBERS.stream().sorted().toList())
                + ")");
      }
    }
    if (!o.has("sources")) throw error("it needs sources");
    ServerOptions options = ServerOptions.defaults();
    try {
      if (o.has("title")) options = options.withTitle(text(o.get("title"), "title"));
      if (o.has("baseUrl")) options = options.withBaseUrl(text(o.get("baseUrl"), "baseUrl"));
      if (o.has("crs")) options = options.withCrs(crs(o.get("crs")));
      if (o.has("downloadLimit")) {
        options = options.withDownloadLimit(number(o, "downloadLimit", Long.MAX_VALUE));
      }
      if (o.has("connections")) {
        options =
            options.withConnections((int) number(o, "connections", Integer.MAX_VALUE));
      }
      if (o.has("concurrentDownloads")) {
        options =
            options.withConcurrentDownloads(
                (int) number(o, "concurrentDownloads", Integer.MAX_VALUE));
      }
    } catch (IllegalArgumentException e) {
      throw error(e.getMessage());
    }
    return new ApiConfig(Sources.parse(o.get("sources"), directory), options);
  }

  private static String text(JsonValue value, String name) {
    if (value instanceof JsonString s && !s.value().isBlank()) return s.value();
    throw error(name + " must be a non-empty string");
  }

  /** A whole number from 0 up to {@code max}. */
  private static long number(JsonObject o, String name, long max) {
    if (o.get(name) instanceof JsonNumber n) {
      try {
        long v = Long.parseLong(n.text());
        if (v >= 0 && v <= max) return v;
      } catch (NumberFormatException e) {
        // reported below
      }
    }
    throw error(name + " must be a whole number, not negative");
  }

  private static List<SpatialReference> crs(JsonValue value) {
    if (!(value instanceof JsonArray a)) throw error("crs must be a list such as [\"EPSG:25833\"]");
    var out = new ArrayList<SpatialReference>();
    for (JsonValue v : a) {
      String name = text(v, "a crs");
      try {
        out.add(SpatialReference.fromUserInput(name));
      } catch (RuntimeException e) {
        throw error("unknown crs " + name);
      }
    }
    return out;
  }

  private static JdalException error(String message) {
    return new JdalException("API configuration: " + message);
  }

  /**
   * An API that opens the sources as requests need them. Close it after use.
   *
   * @throws JdalException if a source cannot be opened or no layer can be served
   */
  public FeatureApi open() {
    return new FeatureApi(sources.opener(), options);
  }
}
