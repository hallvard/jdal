package dev.jdal.server.oapif;

import dev.jdal.core.JdalException;
import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonBoolean;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * crs}, {@code downloadLimit}, {@code connections}, {@code concurrentDownloads}, {@code areaSimplification}, {@code
 * areas} ({@link AreaDefinition}), {@code background} and {@code collections}, as in {@link
 * ServerOptions}. {@code background} is that of the HTML view ({@link MapOptions}): {@code {"url":
 * "https://host/{z}/{x}/{y}.png", "attribution": "..."}}, or {@code false} for none. What is about a
 * collection is given under its id: its styles as files by name, the default first ({@code "styles":
 * {"nadag": "boreholes.sld"}}), a title and description, descriptions of its properties ({@link CollectionDescription}), and its
 * links to other collections ({@link LinkDefinition}):
 *
 * <pre>
 * "collections": {
 *   "areas": {"title": "Areas", "description": "Where we survey",
 *             "properties": {"name": {"title": "Name", "description": "Its name"}},
 *             "links": {"holes": {"to": "holes", "description": "The holes of the area",
 *                                 "through": {"table": "pairs", "from": "area", "to": "hole"}},
 *                       "documents": {"to": "documents", "inverseField": "area"}}},
 *   "surveys": {"links": {"hole": {"to": "holes", "field": "hole"}}},
 *   "boreholes": {"links": {"methods": {"to": ["soundings", "samples"], "inverseField": "borehole",
 *                                     "child": true}}}}
 * </pre>
 *
 * The same file serves locally ({@code jdal serve --config}) and in an application:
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
          "concurrentDownloads",
          "areaSimplification",
          "areas",
          "background",
          "collections");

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
        boolean unlimited =
            o.get("downloadLimit") instanceof JsonNumber n && n.text().equals("-1");
        options =
            options.withDownloadLimit(
                unlimited
                    ? ServerOptions.UNLIMITED
                    : number(o, "downloadLimit", Long.MAX_VALUE));
      }
      if (o.has("areaSimplification")) {
        if (!(o.get("areaSimplification") instanceof JsonNumber n)) {
          throw error("areaSimplification must be a number, not negative");
        }
        options = options.withAreaSimplification(Double.parseDouble(n.text()));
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
      if (o.has("background")) options = background(o.get("background"), options);
      if (o.has("collections")) options = collections(o.get("collections"), options, directory);
      if (o.has("areas")) options = options.withAreas(areas(o.get("areas"), directory));
    } catch (IllegalArgumentException e) {
      throw error(e.getMessage());
    }
    return new ApiConfig(Sources.parse(o.get("sources"), directory), options);
  }

  private static ServerOptions background(JsonValue value, ServerOptions options) {
    if (value instanceof JsonBoolean b && !b.value()) {
      return options.withMaps(options.maps().withBackground(null, null));
    }
    JsonObject o = object(value, "background");
    known(o, "background", "url", "attribution");
    return options.withMaps(
        options
            .maps()
            .withBackground(
                text(o.get("url"), "background.url"),
                optional(o, "attribution", "background")));
  }

  /** The kinds of areas that downloads can name. */
  private static Map<String, AreaDefinition> areas(JsonValue value, String directory) {
    var out = new LinkedHashMap<String, AreaDefinition>();
    object(value, "areas")
        .members()
        .forEach(
            (type, v) -> {
              String where = "areas." + type;
              JsonObject o = object(v, where);
              known(o, where, "location", "options", "layer", "mapping", "id", "names");
              // the source is described as one of the sources of the layers
              var source = JsonObject.builder();
              for (String member : List.of("location", "options", "mapping")) {
                if (o.has(member)) source.put(member, o.get(member));
              }
              if (o.has("layer")) {
                source.put(
                    "layers",
                    new JsonArray(
                        List.of(JsonString.of(text(o.get("layer"), where + ".layer")))));
              }
              var names = new ArrayList<String>();
              if (o.has("names")) {
                if (!(o.get("names") instanceof JsonArray a)) {
                  throw error(where + ".names must be a list of fields");
                }
                a.forEach(n -> names.add(text(n, where + ".names")));
              }
              out.put(
                  type,
                  new AreaDefinition(
                      Sources.parse(new JsonArray(List.of(source.build())), directory)
                          .sources()
                          .getFirst(),
                      text(o.get("id"), where + ".id"),
                      names));
            });
    return out;
  }

  /** What the configuration says of each collection: words, and links to other collections. */
  private static ServerOptions collections(
      JsonValue value, ServerOptions options, String directory) {
    var styles = new LinkedHashMap<String, Map<String, String>>();
    var links = new LinkedHashMap<String, Map<String, LinkDefinition>>();
    var descriptions = new LinkedHashMap<String, CollectionDescription>();
    object(value, "collections")
        .members()
        .forEach(
            (collection, all) -> {
              String where = "collection " + collection;
              JsonObject o = object(all, where);
              known(o, where, "title", "description", "properties", "links", "styles");
              if (o.has("styles")) {
                var own = new LinkedHashMap<String, String>();
                object(o.get("styles"), where + ", styles")
                    .members()
                    .forEach(
                        (name, file) ->
                            own.put(
                                name,
                                beside(
                                    text(file, "style " + name + " of " + collection),
                                    directory)));
                styles.put(collection, own);
              }
              var properties = new LinkedHashMap<String, CollectionDescription.Property>();
              if (o.has("properties")) {
                object(o.get("properties"), where + ", properties")
                    .members()
                    .forEach(
                        (name, p) -> {
                          String at = "property " + name + " of " + collection;
                          JsonObject po = object(p, at);
                          known(po, at, "title", "description");
                          properties.put(
                              name,
                              new CollectionDescription.Property(
                                  optional(po, "title", at), optional(po, "description", at)));
                        });
              }
              if (o.has("links")) {
                var own = new LinkedHashMap<String, LinkDefinition>();
                object(o.get("links"), where + ", links")
                    .members()
                    .forEach(
                        (name, link) -> {
                          String at = "link " + name + " of " + collection;
                          own.put(name, link(link, at));
                          // a link is a property too, which can be described
                          String description = optional((JsonObject) link, "description", at);
                          if (description != null) {
                            var known = properties.get(name);
                            properties.put(
                                name,
                                new CollectionDescription.Property(
                                    known == null ? null : known.title(),
                                    known != null && known.description() != null
                                        ? known.description()
                                        : description));
                          }
                        });
                links.put(collection, own);
              }
              descriptions.put(
                  collection,
                  new CollectionDescription(
                      optional(o, "title", where), optional(o, "description", where), properties));
            });
    return options
        .withLinks(links)
        .withDescriptions(descriptions)
        .withMaps(options.maps().withStyles(styles));
  }

  /** A relative file name starts from the configuration's directory. */
  private static String beside(String file, String directory) {
    return directory == null || file.startsWith("/") || file.contains("://")
        ? file
        : directory + file;
  }

  private static String optional(JsonObject o, String name, String where) {
    return o.has(name) ? text(o.get(name), where + ", " + name) : null;
  }

  private static LinkDefinition link(JsonValue value, String where) {
    JsonObject o = object(value, where);
    known(o, where, "to", "field", "inverseField", "through", "title", "description", "child");
    LinkDefinition.Through through = null;
    if (o.has("through")) {
      String at = where + ", through";
      JsonObject t = object(o.get("through"), at);
      known(t, at, "table", "from", "to");
      through =
          new LinkDefinition.Through(
              text(t.get("table"), at + ", table"),
              text(t.get("from"), at + ", from"),
              text(t.get("to"), at + ", to"));
    }
    try {
      return new LinkDefinition(
          targets(o.get("to"), where + ", to"),
          o.has("field") ? text(o.get("field"), where + ", field") : null,
          o.has("inverseField") ? text(o.get("inverseField"), where + ", inverseField") : null,
          through,
          o.has("title") ? text(o.get("title"), where + ", title") : null,
          o.has("child") && bool(o.get("child"), where + ", child"));
    } catch (IllegalArgumentException e) {
      throw error(where + ": " + e.getMessage());
    }
  }

  /** A collection id, or a list of them. */
  private static List<String> targets(JsonValue value, String name) {
    if (!(value instanceof JsonArray a)) return List.of(text(value, name));
    var out = new ArrayList<String>();
    a.forEach(v -> out.add(text(v, name)));
    return out;
  }

  private static boolean bool(JsonValue value, String name) {
    if (value instanceof JsonBoolean b) return b.value();
    throw error(name + " must be true or false");
  }

  private static JsonObject object(JsonValue value, String where) {
    if (value instanceof JsonObject o) return o;
    throw error(where + " must be an object");
  }

  private static void known(JsonObject o, String where, String... members) {
    for (String member : o.members().keySet()) {
      if (!List.of(members).contains(member)) {
        throw error("unknown member '" + member + "' in " + where);
      }
    }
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
