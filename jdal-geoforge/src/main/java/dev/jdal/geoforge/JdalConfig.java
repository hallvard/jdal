package dev.jdal.geoforge;

import dev.jdal.geoforge.ServiceModel.Collection;
import dev.jdal.geoforge.ServiceModel.Link;
import dev.jdal.geoforge.ServiceModel.Property;
import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonValue;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Writes a {@link ServiceModel} as the configuration of jdal's server ({@code jdal serve --config}).
 * The template is a configuration of the same kind, with one source that says where the database
 * is but not what is in it; the layers, the mapping and the collections come from the model.
 */
final class JdalConfig {

  private JdalConfig() {}

  /** Members of the template that are about the translation, not the service. */
  static final Set<String> TEMPLATE_ONLY = Set.of("model", "include", "exclude");

  static JsonObject write(ServiceModel model, JsonObject template) {
    if (!(template.path("sources") instanceof JsonArray sources) || sources.size() != 1) {
      throw new dev.jdal.core.JdalException("The template needs exactly one source");
    }
    var out = new LinkedHashMap<String, Object>();
    template
        .members()
        .forEach(
            (name, value) -> {
              if (TEMPLATE_ONLY.contains(name) || name.equals("collections")) return;
              out.put(name, name.equals("sources") ? source(model, sources) : value);
            });
    out.put("collections", collections(model));
    return (JsonObject) Json.of(out);
  }

  private static JsonValue source(ServiceModel model, JsonArray sources) {
    var source = new LinkedHashMap<String, Object>();
    ((JsonObject) sources.get(0))
        .members()
        .forEach(
            (name, value) -> {
              if (!name.equals("layers") && !name.equals("mapping")) source.put(name, value);
            });
    List<String> layers = new ArrayList<>(model.collections().stream().map(Collection::table).toList());
    layers.addAll(model.pairTables());
    source.put("layers", layers);
    source.put("mapping", mapping(model));
    return Json.of(List.of(source));
  }

  private static Map<String, Object> mapping(ServiceModel model) {
    var datatypes = new LinkedHashMap<String, Object>();
    var layers = new LinkedHashMap<String, Object>();
    for (Collection c : model.collections()) {
      var layer = new LinkedHashMap<String, Object>();
      if (c.severalGeometries()) layer.put("geometry", c.geometryColumn());
      layer.put("drop", List.of("objtype"));
      var fields = new LinkedHashMap<String, Object>();
      var collect = new LinkedHashMap<String, Object>();
      for (Property p : c.properties()) {
        if (p.isObject()) {
          declare(datatypes, p);
          var from = new LinkedHashMap<String, Object>();
          sources(p, "", from);
          collect.put(p.name(), ordered("type", p.datatype(), "from", from));
        } else if (!p.column().equals(p.name())) {
          fields.put(p.column(), p.name());
        }
      }
      if (!fields.isEmpty()) layer.put("fields", fields);
      if (!collect.isEmpty()) layer.put("collect", collect);
      layers.put(c.table(), layer);
    }
    var out = new LinkedHashMap<String, Object>();
    if (!datatypes.isEmpty()) out.put("datatypes", datatypes);
    out.put("layers", layers);
    return out;
  }

  /** The columns of an object's members, by the member's name; {@code a.b} for nested ones. */
  private static void sources(Property object, String prefix, Map<String, Object> from) {
    for (Property m : object.members()) {
      if (m.isObject()) sources(m, prefix + m.name() + ".", from);
      else from.put(prefix + m.name(), m.column());
    }
  }

  /** Declares the datatype of an object, and those of the objects inside it. */
  private static void declare(Map<String, Object> datatypes, Property object) {
    if (datatypes.containsKey(object.datatype())) return;
    List<Object> members = new ArrayList<>();
    for (Property m : object.members()) {
      String type = m.isObject() ? m.datatype() : m.type();
      members.add(type == null ? m.name() : ordered("name", m.name(), "type", type));
    }
    datatypes.put(object.datatype(), members);
    for (Property m : object.members()) if (m.isObject()) declare(datatypes, m);
  }

  private static Map<String, Object> collections(ServiceModel model) {
    var out = new LinkedHashMap<String, Object>();
    for (Collection c : model.collections()) {
      var entry = new LinkedHashMap<String, Object>();
      entry.put("title", c.title());
      if (c.description() != null) entry.put("description", c.description());
      var properties = new LinkedHashMap<String, Object>();
      for (Property p : c.properties()) {
        if (p.description() != null) properties.put(p.name(), ordered("description", p.description()));
      }
      if (!properties.isEmpty()) entry.put("properties", properties);
      var links = new LinkedHashMap<String, Object>();
      for (Link l : c.links()) links.put(l.name(), link(l));
      if (!links.isEmpty()) entry.put("links", links);
      out.put(c.id(), entry);
    }
    return out;
  }

  private static Map<String, Object> link(Link l) {
    var out = new LinkedHashMap<String, Object>();
    out.put("to", l.to());
    switch (l.kind()) {
      case FIELD -> out.put("field", l.column());
      case INVERSE_FIELD -> out.put("inverseField", l.column());
      case THROUGH ->
          out.put("through", ordered("table", l.table(), "from", l.from(), "to", l.toColumn()));
    }
    if (l.description() != null) out.put("description", l.description());
    return out;
  }

  private static Map<String, Object> ordered(Object... keysAndValues) {
    var out = new LinkedHashMap<String, Object>();
    for (int i = 0; i < keysAndValues.length; i += 2) out.put((String) keysAndValues[i], keysAndValues[i + 1]);
    return out;
  }

  /** The JSON written for people: short objects and arrays on a line, the rest indented. */
  static String pretty(JsonValue value) {
    var out = new StringBuilder();
    pretty(value, 0, out);
    return out.append('\n').toString();
  }

  private static final int WIDTH = 100;

  private static void pretty(JsonValue value, int indent, StringBuilder out) {
    String line = line(value);
    if (line.length() + indent <= WIDTH
        || !(value instanceof JsonObject || value instanceof JsonArray)) {
      out.append(line);
      return;
    }
    String pad = " ".repeat(indent + 2);
    if (value instanceof JsonObject o) {
      out.append("{\n");
      int n = 0;
      for (var e : o.members().entrySet()) {
        out.append(pad).append(Json.quote(e.getKey())).append(": ");
        pretty(e.getValue(), indent + 2, out);
        out.append(++n < o.size() ? ",\n" : "\n");
      }
      out.append(" ".repeat(indent)).append('}');
    } else {
      JsonArray a = (JsonArray) value;
      out.append("[\n");
      for (int i = 0; i < a.size(); i++) {
        out.append(pad);
        pretty(a.get(i), indent + 2, out);
        out.append(i + 1 < a.size() ? ",\n" : "\n");
      }
      out.append(" ".repeat(indent)).append(']');
    }
  }

  private static String line(JsonValue value) {
    if (value instanceof JsonObject o) {
      var sb = new StringBuilder("{");
      int n = 0;
      for (var e : o.members().entrySet()) {
        if (n++ > 0) sb.append(", ");
        sb.append(Json.quote(e.getKey())).append(": ").append(line(e.getValue()));
      }
      return sb.append('}').toString();
    }
    if (value instanceof JsonArray a) {
      var sb = new StringBuilder("[");
      for (int i = 0; i < a.size(); i++) {
        if (i > 0) sb.append(", ");
        sb.append(line(a.get(i)));
      }
      return sb.append(']').toString();
    }
    return Json.write(value);
  }
}
