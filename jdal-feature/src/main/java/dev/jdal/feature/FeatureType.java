package dev.jdal.feature;

import dev.jdal.geom.Dimension;
import dev.jdal.geom.GeometryType;
import dev.jdal.srs.SpatialReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.stream.Collectors;

/**
 * The schema of a layer: a name, attribute fields and geometry fields. Field names match
 * case-insensitively.
 *
 * @param objects embedded objects made up of fields; each field belongs to at most one
 */
public record FeatureType(
    String name,
    List<FieldDefn> fields,
    List<GeomFieldDefn> geomFields,
    List<ObjectDefn> objects) {

  public FeatureType {
    Objects.requireNonNull(name, "name");
    fields = List.copyOf(fields);
    geomFields = List.copyOf(geomFields);
    objects = List.copyOf(objects);
  }

  /** A schema without embedded objects. */
  public FeatureType(String name, List<FieldDefn> fields, List<GeomFieldDefn> geomFields) {
    this(name, fields, geomFields, List.of());
  }

  public static FeatureType of(String name, List<FieldDefn> fields) {
    return new FeatureType(name, fields, List.of());
  }

  /** Schema with one geometry field called "" (GDAL's default for single-geometry formats). */
  public static FeatureType of(
      String name, GeometryType type, SpatialReference srs, List<FieldDefn> fields) {
    List<GeomFieldDefn> g =
        type == GeometryType.NONE
            ? List.of()
            : List.of(new GeomFieldDefn("", type, Dimension.XY, srs, true));
    return new FeatureType(name, fields, g);
  }

  public OptionalInt fieldIndex(String fieldName) {
    for (int i = 0; i < fields.size(); i++) {
      if (fields.get(i).name().equalsIgnoreCase(fieldName)) return OptionalInt.of(i);
    }
    return OptionalInt.empty();
  }

  public int requireFieldIndex(String fieldName) {
    return fieldIndex(fieldName)
        .orElseThrow(() -> new IllegalArgumentException("No field '" + fieldName + "' in " + name));
  }

  public OptionalInt geomFieldIndex(String geomFieldName) {
    for (int i = 0; i < geomFields.size(); i++) {
      if (geomFields.get(i).name().equalsIgnoreCase(geomFieldName)) return OptionalInt.of(i);
    }
    return OptionalInt.empty();
  }

  /** The first geometry field's type, or {@link GeometryType#NONE}. */
  public GeometryType geometryType() {
    return geomFields.isEmpty() ? GeometryType.NONE : geomFields.getFirst().type();
  }

  public SpatialReference srs() {
    return geomFields.isEmpty() ? null : geomFields.getFirst().srs();
  }

  public FeatureType withName(String newName) {
    return new FeatureType(newName, fields, geomFields, objects);
  }

  /** With other fields; objects that lack one of theirs among them are no longer objects. */
  public FeatureType withFields(List<FieldDefn> newFields) {
    var names = newFields.stream().map(FieldDefn::name).collect(Collectors.toSet());
    return new FeatureType(
        name,
        newFields,
        geomFields,
        objects.stream().filter(o -> o.fieldNames().allMatch(names::contains)).toList());
  }

  public FeatureType withObjects(List<ObjectDefn> newObjects) {
    return new FeatureType(name, fields, geomFields, newObjects);
  }

  /**
   * This schema for a format without embedded objects: the fields of an object are called after the
   * object and the member, joined by {@code _}, and there are no objects. Fields keep their order.
   *
   * @throws IllegalArgumentException if two fields would get the same name
   */
  public FeatureType flatten() {
    if (objects.isEmpty()) return this;
    var flat = new HashMap<String, String>();
    objects.forEach(o -> flatNames(o, o.name() + "_", flat));
    var taken = new HashSet<String>();
    List<FieldDefn> out = new ArrayList<>();
    for (FieldDefn f : fields) {
      String n = flat.getOrDefault(f.name(), f.name());
      if (!taken.add(n.toLowerCase(Locale.ROOT))) {
        throw new IllegalArgumentException(
            "Flattening " + name + " would give two fields the name '" + n + "'");
      }
      out.add(f.withName(n));
    }
    return new FeatureType(name, out, geomFields, List.of());
  }

  private static void flatNames(ObjectDefn object, String prefix, Map<String, String> out) {
    for (ObjectPart part : object.parts()) {
      switch (part) {
        case ObjectDefn.Member m -> out.put(m.field(), prefix + m.name());
        case ObjectDefn o -> flatNames(o, prefix + o.name() + "_", out);
      }
    }
  }

  public FeatureType withGeomFields(List<GeomFieldDefn> newGeomFields) {
    return new FeatureType(name, fields, newGeomFields, objects);
  }

  public FeatureType addField(FieldDefn f) {
    var l = new ArrayList<>(fields);
    l.add(f);
    return withFields(l);
  }
}
