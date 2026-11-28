package dev.jdal.mapping;

import dev.jdal.core.Dataset;
import dev.jdal.core.JdalException;
import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonException;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import dev.jdal.json.JsonValue;
import dev.jdal.vsi.Vsi;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Configured names for the layers and fields of a source, and a selection of its fields:
 *
 * <pre>
 * {"layers": {"veg": {"name": "roads",
 *                     "fields": {"vnavn": "name", "vkat": "category"},
 *                     "drop": ["internal_note"]}}}
 * </pre>
 *
 * Layers and fields are given by the source's names (matched ignoring case). A layer may have
 * either {@code drop}, the fields to leave out, or {@code keep}, the only fields to include; the
 * latter also leaves out fields that the source gets later. Otherwise, what is not mentioned is kept
 * as it is.
 *
 * @param layers per source layer name
 */
public record Mapping(Map<String, LayerMapping> layers) {

  /**
   * @param name the new layer name, or null to keep it
   * @param fields new names by source field name
   * @param keep the only source fields that the view has, or null for all but the dropped ones
   * @param drop source fields that the view does not have; empty if {@code keep} is given
   */
  public record LayerMapping(
      String name, Map<String, String> fields, Set<String> keep, Set<String> drop) {
    public LayerMapping {
      fields = ignoringCase(fields);
      keep = keep == null ? null : names(keep);
      drop = names(drop);
      if (keep != null && !drop.isEmpty()) throw error("a layer has either keep or drop, not both");
      for (String field : fields.keySet()) {
        if (drop.contains(field)) throw error("field '" + field + "' is both renamed and dropped");
        if (keep != null && !keep.contains(field)) {
          throw error("field '" + field + "' is renamed but not kept");
        }
      }
    }

    /** Whether the view has the source field {@code field}. */
    boolean includes(String field) {
      return keep == null ? !drop.contains(field) : keep.contains(field);
    }

    private static Set<String> names(Set<String> names) {
      var out = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
      out.addAll(names);
      return Collections.unmodifiableSet(out);
    }
  }

  public Mapping {
    layers = ignoringCase(layers);
  }

  private static <V> Map<String, V> ignoringCase(Map<String, V> map) {
    var out = new TreeMap<String, V>(String.CASE_INSENSITIVE_ORDER);
    map.forEach(
        (key, value) -> {
          if (out.put(key, value) != null) throw error("'" + key + "' is mapped twice");
        });
    return Collections.unmodifiableMap(out);
  }

  /** Reads a mapping file (any path that the virtual file system reads). */
  public static Mapping read(String path) {
    try {
      return parse(Vsi.global().readString(path));
    } catch (IOException e) {
      throw new JdalException("Cannot read mapping " + path + ": " + e.getMessage(), e);
    }
  }

  /** Parses the JSON form; unknown members are errors, so that typos do not go unnoticed. */
  public static Mapping parse(String json) {
    JsonValue value;
    try {
      value = Json.parse(json);
    } catch (JsonException e) {
      throw new JdalException("Mapping is not valid JSON: " + e.getMessage(), e);
    }
    JsonObject root = object(value, "the mapping");
    only(root, "the mapping", "layers");
    var layers = new TreeMap<String, LayerMapping>();
    if (root.has("layers")) {
      object(root.get("layers"), "layers")
          .members()
          .forEach((source, v) -> layers.put(source, layer(source, v)));
    }
    return new Mapping(layers);
  }

  private static LayerMapping layer(String source, JsonValue value) {
    String where = "layer '" + source + "'";
    JsonObject o = object(value, where);
    only(o, where, "name", "fields", "keep", "drop");
    if (o.has("keep") && o.has("drop")) {
      throw error(where + " has either keep or drop, not both");
    }
    var fields = new TreeMap<String, String>();
    if (o.has("fields")) {
      object(o.get("fields"), where + ", fields")
          .members()
          .forEach((field, v) -> fields.put(field, name(v, where + ", field '" + field + "'")));
    }
    return new LayerMapping(
        o.has("name") ? name(o.get("name"), where + ", name") : null,
        fields,
        o.has("keep") ? list(o, "keep", where) : null,
        o.has("drop") ? list(o, "drop", where) : Set.of());
  }

  private static Set<String> list(JsonObject o, String member, String where) {
    if (!(o.get(member) instanceof JsonArray a)) {
      throw error(where + ", " + member + " must be an array");
    }
    var out = new LinkedHashSet<String>();
    a.forEach(v -> out.add(name(v, where + ", a field in " + member)));
    return out;
  }

  private static JsonObject object(JsonValue value, String where) {
    if (value instanceof JsonObject o) return o;
    throw error(where + " must be an object");
  }

  private static String name(JsonValue value, String where) {
    if (value instanceof JsonString s && !s.value().isBlank()) return s.value();
    throw error(where + " must be a non-empty string");
  }

  private static void only(JsonObject o, String where, String... allowed) {
    for (String member : o.members().keySet()) {
      if (!java.util.List.of(allowed).contains(member)) {
        throw error(
            "unknown member '"
                + member
                + "' in "
                + where
                + " (expected "
                + String.join(", ", allowed)
                + ")");
      }
    }
  }

  static JdalException error(String message) {
    return new JdalException("Mapping: " + message);
  }

  /**
   * A read-only view of {@code source} with the mapped names and the selected fields. Closing the view closes the source.
   *
   * @throws JdalException if the mapping names a layer or field that the source does not have, or
   *     gives two of them the same name; the source is then left open
   */
  public Dataset apply(Dataset source) {
    return new MappedDataset(source, this);
  }
}
