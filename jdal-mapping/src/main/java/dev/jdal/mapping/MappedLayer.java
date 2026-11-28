package dev.jdal.mapping;

import dev.jdal.core.Capability;
import dev.jdal.core.Layer;
import dev.jdal.core.Query;
import dev.jdal.core.SqlEngine;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.geom.Envelope;
import dev.jdal.sql.FilterNames;
import dev.jdal.sql.WhereRewriter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * A layer with other names and possibly fewer fields. The source layer still does the filtering.
 * Attribute filters on a layer with renamed or left out fields are evaluated here, against the
 * view's schema, so that they use the new names and cannot see fields that are left out; the source
 * gets them with its own names, to preselect.
 */
final class MappedLayer implements Layer {

  private final Layer source;
  private final String name;
  private final Mapping.LayerMapping mapping; // null: the layer is not mentioned
  private FeatureType type;
  private int[] kept; // source index of each field; null: all fields, in order

  MappedLayer(Layer source, Mapping.LayerMapping mapping) {
    this.source = source;
    this.mapping = mapping;
    this.name = mapping == null || mapping.name() == null ? source.name() : mapping.name();
    if (changesFields()) type(); // report unknown fields and clashes at once
  }

  private boolean changesFields() {
    return mapping != null && (!mapping.fields().isEmpty() || selectsFields());
  }

  private boolean selectsFields() {
    return mapping != null && (mapping.keep() != null || !mapping.drop().isEmpty());
  }

  @Override
  public String name() {
    return name;
  }

  @Override
  public synchronized FeatureType type() {
    if (type == null) type = mapType(source.type());
    return type;
  }

  private FeatureType mapType(FeatureType t) {
    FeatureType out = name.equals(source.name()) ? t : t.withName(name);
    if (!changesFields()) return out;
    Set<String> selected = mapping.keep() != null ? mapping.keep() : mapping.drop();
    Stream.concat(mapping.fields().keySet().stream(), selected.stream())
        .filter(field -> t.fieldIndex(field).isEmpty())
        .findFirst()
        .ifPresent(
            field -> {
              throw Mapping.error("no field '" + field + "' in layer '" + source.name() + "'");
            });
    List<FieldDefn> fields = new ArrayList<>();
    var indexes = new ArrayList<Integer>();
    var names = new HashSet<String>();
    for (int i = 0; i < t.fields().size(); i++) {
      FieldDefn f = t.fields().get(i);
      if (!mapping.includes(f.name())) continue;
      indexes.add(i);
      String renamed = mapping.fields().getOrDefault(f.name(), f.name());
      if (!names.add(renamed.toLowerCase(Locale.ROOT))) {
        throw Mapping.error(
            "two fields of layer '" + source.name() + "' would be called '" + renamed + "'");
      }
      fields.add(f.withName(renamed));
    }
    if (selectsFields()) kept = indexes.stream().mapToInt(Integer::intValue).toArray();
    return out.withFields(fields);
  }

  private Feature map(Feature f) {
    FeatureType t = type();
    List<Object> values = f.values();
    if (kept != null) {
      values = new ArrayList<>(kept.length);
      for (int i : kept) values.add(f.values().get(i));
    }
    return new Feature(t, f.fid(), values, f.geometries());
  }

  /** The query for the source layer; the caller's predicate sees the new names. */
  private Query toSource(Query q) {
    Predicate<Feature> filter = q.filter();
    return filter == null ? q : q.withFilter(f -> filter.test(map(f)));
  }

  private boolean filtersHere(Query q) {
    return q.where() != null && changesFields();
  }

  /** The source's name for a name in a filter on this view, or null if it must not get it. */
  private String sourceName(String property) {
    int i = FilterNames.resolve(type(), property);
    if (i == FilterNames.FID) {
      // a source field called FID, left out or renamed here, would take the name
      return source.type().fieldIndex("FID").isPresent() ? null : "FID";
    }
    if (i < 0) return null;
    return source.type().fields().get(kept == null ? i : kept[i]).name();
  }

  @Override
  public Stream<Feature> features() {
    return source.features().map(this::map);
  }

  @Override
  public Stream<Feature> features(Query query) {
    if (!filtersHere(query)) return source.features(toSource(query)).map(this::map);
    Predicate<Feature> where = SqlEngine.require().compileFilter(type(), query.where());
    String preselection = WhereRewriter.rename(query.where(), this::sourceName);
    Stream<Feature> s =
        source
            .features(toSource(query).withWhere(preselection).withLimit(-1))
            .map(this::map)
            .filter(where);
    return query.limit() >= 0 ? s.limit(query.limit()) : s;
  }

  @Override
  public Stream<Feature> features(Query query, long offset) {
    return filtersHere(query)
        ? Layer.super.features(query, offset)
        : source.features(toSource(query), offset).map(this::map);
  }

  @Override
  public long count() {
    return source.count();
  }

  @Override
  public long count(Query query) {
    return filtersHere(query) ? Layer.super.count(query) : source.count(toSource(query));
  }

  @Override
  public Optional<Envelope> extent() {
    return source.extent();
  }

  @Override
  public Optional<Feature> feature(long fid) {
    return source.feature(fid).map(this::map);
  }

  @Override
  public Set<Capability> capabilities() {
    Set<Capability> out = EnumSet.noneOf(Capability.class);
    out.addAll(source.capabilities());
    out.removeAll(
        EnumSet.of(
            Capability.SEQUENTIAL_WRITE,
            Capability.RANDOM_WRITE,
            Capability.CREATE_FIELD,
            Capability.DELETE_FIELD,
            Capability.DELETE_FEATURE,
            Capability.TRANSACTIONS,
            Capability.CREATE_GEOM_FIELD));
    return out;
  }

  @Override
  public void close() {
    source.close();
  }
}
