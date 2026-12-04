package dev.jdal.server.oapif;

import dev.jdal.core.Dataset;
import dev.jdal.core.JdalException;
import dev.jdal.core.Layer;
import dev.jdal.feature.Feature;
import dev.jdal.geom.Geometry;
import dev.jdal.geom.MultiPolygon;
import dev.jdal.geom.Polygon;
import dev.jdal.mapping.Sources;
import dev.jdal.ops.Polygons;
import dev.jdal.srs.CoordinateTransformation;
import dev.jdal.srs.SpatialReference;
import dev.jdal.srs.TransformException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Looks up named areas. Their sources are opened for each request, so that changes show and requests
 * share nothing.
 */
final class Areas {

  /** A polygon or multipolygon in {@code srs}. */
  record Area(Geometry geometry, SpatialReference srs) {}

  private final Map<String, AreaDefinition> types;

  /**
   * @throws JdalException if a source cannot be read as its definition says
   */
  Areas(Map<String, AreaDefinition> types) {
    this.types = types;
    types.forEach(
        (type, definition) -> {
          try (Dataset ds = open(definition)) {
            check(type, definition, ds);
          }
        });
  }

  private static Dataset open(AreaDefinition definition) {
    return new Sources(List.of(definition.source())).open();
  }

  private static Layer check(String type, AreaDefinition definition, Dataset ds) {
    String where = "Areas " + type + ": ";
    if (ds.layers().size() != 1) {
      throw new JdalException(where + "name the layer, the source has " + ds.layers().size());
    }
    Layer layer = ds.layers().getFirst();
    var fields = new ArrayList<>(definition.names());
    fields.add(0, definition.id());
    for (String field : fields) {
      if (layer.type().fields().stream().noneMatch(f -> f.name().equals(field))) {
        throw new JdalException(where + "layer " + layer.name() + " has no field " + field);
      }
    }
    if (layer.type().srs() == null) {
      throw new JdalException(where + "layer " + layer.name() + " has no CRS");
    }
    return layer;
  }

  /**
   * What is in any of the areas, in the CRS of the first.
   *
   * @param names each as type:id or type:name
   */
  Area find(List<String> names) {
    if (types.isEmpty()) throw ApiException.badParameter("This server has no named areas");
    var wanted = new LinkedHashMap<String, List<String>>();
    for (String n : names) {
      int colon = n.indexOf(':');
      String type = colon < 0 ? "" : n.substring(0, colon).strip();
      String value = colon < 0 ? "" : n.substring(colon + 1).strip();
      if (type.isEmpty() || value.isEmpty()) {
        throw ApiException.badParameter("Not an area-name such as type:name: " + n);
      }
      if (!types.containsKey(type)) {
        throw ApiException.badParameter(
            "No areas of kind " + type + " (there are " + String.join(", ", types.keySet()) + ")");
      }
      wanted.computeIfAbsent(type, k -> new ArrayList<>()).add(value);
    }
    var parts = new ArrayList<Geometry>();
    SpatialReference srs = null;
    for (var e : wanted.entrySet()) {
      AreaDefinition definition = types.get(e.getKey());
      try (Dataset ds = open(definition)) {
        Layer layer = check(e.getKey(), definition, ds);
        SpatialReference here = layer.type().srs();
        if (srs == null) srs = here;
        for (Geometry g : find(e.getKey(), definition, layer, e.getValue())) {
          parts.add(
              here.isSame(srs) ? g : CoordinateTransformation.between(here, srs).transform(g));
        }
      } catch (TransformException x) {
        throw ApiException.badParameter("The areas cannot be transformed to one CRS");
      }
    }
    return new Area(Polygons.union(parts), srs);
  }

  /** The geometries of the areas that the values name, reading the layer once. */
  private static List<Geometry> find(
      String type, AreaDefinition definition, Layer layer, List<String> values) {
    // for each value, the geometries by the id of the area they are part of
    List<Map<String, List<Geometry>>> byId = new ArrayList<>();
    List<Map<String, List<Geometry>>> byName = new ArrayList<>();
    for (int i = 0; i < values.size(); i++) {
      byId.add(new LinkedHashMap<>());
      byName.add(new LinkedHashMap<>());
    }
    try (Stream<Feature> s = layer.features()) {
      s.forEach(
          f -> {
            Object id = f.get(definition.id());
            if (id == null) return;
            for (int i = 0; i < values.size(); i++) {
              String value = values.get(i);
              Map<String, List<Geometry>> into = null;
              if (same(id, value)) into = byId.get(i);
              else if (definition.names().stream().anyMatch(n -> same(f.get(n), value))) {
                into = byName.get(i);
              }
              if (into != null) {
                into.computeIfAbsent(id.toString(), k -> new ArrayList<>()).add(f.geometry());
              }
            }
          });
    }
    var out = new ArrayList<Geometry>();
    for (int i = 0; i < values.size(); i++) {
      // what is an id is not taken as a name
      var found = byId.get(i).isEmpty() ? byName.get(i) : byId.get(i);
      String named = type + " " + values.get(i);
      if (found.isEmpty()) throw ApiException.badParameter("There is no " + named);
      if (found.size() > 1) {
        throw ApiException.badParameter(
            "There are several of "
                + named
                + ": give one of "
                + String.join(", ", found.keySet().stream().sorted().toList()));
      }
      for (Geometry g : found.values().iterator().next()) {
        if (!(g instanceof Polygon || g instanceof MultiPolygon) || g.isEmpty()) {
          throw new JdalException("Areas " + type + ": " + values.get(i) + " is not a polygon");
        }
        out.add(g);
      }
    }
    return out;
  }

  /** Whether a field value is what was asked for: ignoring case, and numbers by their value. */
  private static boolean same(Object field, String value) {
    if (field == null) return false;
    if (field instanceof Number n) {
      return value.matches("\\d{1,18}") && n.doubleValue() == Long.parseLong(value);
    }
    return Normalizer.normalize(field.toString(), Normalizer.Form.NFC)
        .equalsIgnoreCase(Normalizer.normalize(value, Normalizer.Form.NFC));
  }
}
