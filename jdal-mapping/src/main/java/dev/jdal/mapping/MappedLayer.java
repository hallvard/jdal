package dev.jdal.mapping;

import dev.jdal.core.Capability;
import dev.jdal.core.Diagnostics;
import dev.jdal.core.JdalException;
import dev.jdal.core.Layer;
import dev.jdal.core.Query;
import dev.jdal.core.SqlEngine;
import dev.jdal.core.ValueFilter;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldDomain;
import dev.jdal.feature.FieldType;
import dev.jdal.feature.ObjectDefn;
import dev.jdal.feature.ObjectPart;
import dev.jdal.geom.Envelope;
import dev.jdal.json.JsonValue;
import dev.jdal.sql.FilterNames;
import dev.jdal.expr.WhereRewriter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * A layer with other names, possibly fewer fields, fields collected into objects, and fields that
 * hold JSON split into members; the field of an object's member is called {@code property.member}. The source layer still does the filtering. Attribute
 * filters on a layer with changed fields are evaluated here, against the
 * view's schema, so that they use the new names and cannot see fields that are left out; the source
 * gets them with its own names, to preselect.
 */
final class MappedLayer implements Layer {

  private final Layer source;
  private final String name;
  private final Mapping config;
  private final Mapping.LayerMapping mapping; // null: the layer is not mentioned
  private FeatureType type;
  private List<Slot> slots; // where each field comes from; null: all source fields, in order
  private final Map<String, FieldDomain> memberCodelists = new HashMap<>(); // of collected members

  /**
   * @param source the index of the source field
   * @param path the member to take out of that field's JSON, or null for the field's value
   * @param provided where the values come from instead; then {@code source} is the one field that
   *     they are converted from, or -1
   */
  private record Slot(int source, List<String> path, Provided provided) {
    Slot(int source, List<String> path) {
      this(source, path, null);
    }
  }

  MappedLayer(Layer source, Mapping config, Mapping.LayerMapping mapping) {
    this.source =
        mapping == null || mapping.geometry() == null
            ? source
            : source.withGeometry(mapping.geometry());
    this.config = config;
    this.mapping = mapping;
    this.name = mapping == null || mapping.name() == null ? this.source.name() : mapping.name();
    if (changesFields()) type(); // report unknown fields and clashes at once
    if (mapping != null && mapping.id() != null) idField();
    else if (selectsFields() && this.source.idField().isPresent() && idField().isEmpty()) {
      Diagnostics.warn(
          "Layer "
              + this.source.name()
              + ": its id field "
              + this.source.idField().get()
              + " is left out, so features are identified by number");
    }
  }

  private boolean changesFields() {
    return changesValues() || mapping != null && !mapping.codelists().isEmpty();
  }

  /** Whether the view has other names or values, and not just more about the same fields. */
  private boolean changesValues() {
    return mapping != null
        && (!mapping.fields().isEmpty()
            || selectsFields()
            || !mapping.collect().isEmpty()
            || !mapping.nested().isEmpty()
            || !mapping.flatten().isEmpty()
            || !mapping.provide().isEmpty());
  }

  private boolean selectsFields() {
    return mapping != null && (mapping.keep() != null || !mapping.drop().isEmpty());
  }

  /** The provider of a kind of provided field. */
  private static ValueProvider provider(String key, String field) {
    for (ValueProvider p : ServiceLoader.load(ValueProvider.class)) {
      if (p.key().equals(key)) return p;
    }
    throw Mapping.error("no provider '" + key + "' for field '" + field + "'");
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
    Stream.of(
            mapping.fields().keySet(),
            selected,
            mapping.nested().keySet(),
            mapping.flatten().keySet(),
            mapping.codelists().keySet())
        .flatMap(Set::stream)
        .filter(field -> t.fieldIndex(field).isEmpty())
        .findFirst()
        .ifPresent(
            field -> {
              throw Mapping.error("no field '" + field + "' in layer '" + source.name() + "'");
            });
    Collected collected = collect(t);
    List<FieldDefn> fields = new ArrayList<>();
    var from = new ArrayList<Slot>();
    var names = new HashSet<String>();
    var done = new HashSet<ObjectDefn>();
    var objects = new ArrayList<ObjectDefn>(collected.objects());
    var properties = new ArrayList<String>();
    var replaced = new HashSet<String>(); // provided fields that took the place of source fields
    for (int i = 0; i < t.fields().size(); i++) {
      FieldDefn f = withCodelist(t.fields().get(i));
      if (!mapping.includes(f.name())) continue;
      ObjectDefn object = collected.owners().get(i);
      String renamed = mapping.fields().getOrDefault(f.name(), f.name());
      String nested = mapping.nested().get(f.name());
      Mapping.Flatten flatten = mapping.flatten().get(f.name());
      if (object != null && (nested != null || flatten != null)) {
        throw Mapping.error("field '" + f.name() + "' is both collected and split");
      }
      if (nested != null) {
        requireText(f);
        Mapping.noDot(renamed);
        var split = new Split(fields, names, from, i, renamed + ".", ".");
        objects.add(split.object(renamed, nested, List.of()));
        properties.add(renamed);
      } else if (flatten != null) {
        requireText(f);
        String prefix = flatten.prefix() != null ? flatten.prefix() : f.name() + "_";
        new Split(fields, names, from, i, prefix, "_").object(f.name(), flatten.type(), List.of());
      } else if (object == null) {
        Map.Entry<String, Mapping.Provide> replacing = replacing(renamed);
        if (replacing == null) {
          add(fields, names, f, renamed);
          from.add(new Slot(i, null));
        } else {
          if (replacing.getValue().convert() && f.type() != FieldType.STRING) {
            throw Mapping.error(
                "field '" + f.name() + "' is a " + f.type().displayName() + " and cannot be converted");
          }
          FieldDefn text = f.type() == FieldType.STRING ? f.withDomain(null) : FieldDefn.of(f.name(), FieldType.STRING);
          add(fields, names, text, renamed);
          from.add(provided(replacing.getKey(), replacing.getValue(), t));
          replaced.add(replacing.getKey());
        }
      } else if (done.add(object)) {
        // the fields of an object stay together, in the order of its members
        object
            .fieldNames()
            .forEach(
                field -> {
                  int source = collected.sources().get(field);
                  add(fields, names, withCodelist(t.fields().get(source), field), field);
                  from.add(new Slot(source, null));
                });
      }
    }
    done.forEach(o -> properties.add(o.name()));
    var taken = new HashSet<>(names);
    for (String property : properties) {
      if (!taken.add(property.toLowerCase(Locale.ROOT))) throw clash(property);
    }
    mapping
        .provide()
        .forEach(
            (field, how) -> {
              if (replaced.contains(field)) return;
              if (how.convert()) {
                throw Mapping.error(
                    "no field '" + field + "' to convert in layer '" + source.name() + "'");
              }
              if (!taken.add(field.toLowerCase(Locale.ROOT))) throw clash(field);
              fields.add(FieldDefn.of(field, FieldType.STRING));
              from.add(provided(field, how, t));
            });
    slots = List.copyOf(from);
    return out.withFields(fields).withObjects(objects);
  }

  /** The provided field that has the name of a field of the view, which it replaces. */
  private Map.Entry<String, Mapping.Provide> replacing(String name) {
    for (var e : mapping.provide().entrySet()) {
      if (e.getKey().equalsIgnoreCase(name)) return e;
    }
    return null;
  }

  private Slot provided(String field, Mapping.Provide how, FeatureType t) {
    Provided provided = provider(how.provider(), field).create(how.argument(), t);
    int from = provided.converts().map(n -> t.fieldIndex(n).orElse(-1)).orElse(-1);
    return new Slot(from, null, provided);
  }

  private void requireText(FieldDefn f) {
    if (f.type() != FieldType.STRING) {
      throw Mapping.error(
          "field '" + f.name() + "' is a " + f.type().displayName() + " and holds no object");
    }
  }

  /** Adds the fields of a datatype whose values are in the JSON of one source field. */
  private final class Split {

    private final List<FieldDefn> fields;
    private final Set<String> names;
    private final List<Slot> slots;
    private final int source;
    private final String prefix;
    private final String separator;

    Split(
        List<FieldDefn> fields,
        Set<String> names,
        List<Slot> slots,
        int source,
        String prefix,
        String separator) {
      this.fields = fields;
      this.names = names;
      this.slots = slots;
      this.source = source;
      this.prefix = prefix;
      this.separator = separator;
    }

    ObjectDefn object(String name, String type, List<String> path) {
      List<ObjectPart> parts = new ArrayList<>();
      for (Mapping.DatatypeMember member : config.datatypes().get(type)) {
        List<String> at = new ArrayList<>(path);
        at.add(member.name());
        if (config.isObject(member)) {
          parts.add(object(member.name(), member.type(), at));
          continue;
        }
        String field = prefix + String.join(separator, at);
        add(fields, names, config.memberField(member, field), field);
        slots.add(new Slot(source, List.copyOf(at)));
        parts.add(new ObjectDefn.Member(member.name(), field));
      }
      return new ObjectDefn(name, type, parts);
    }
  }

  /** The source field with the codelist that the layer gives it, if any. */
  private FieldDefn withCodelist(FieldDefn f) {
    String list = mapping.codelists().get(f.name());
    return list == null ? f : checked(f, config.codelists().get(list));
  }

  /** As above, for a member of a collected object, whose datatype may name a codelist. */
  private FieldDefn withCodelist(FieldDefn source, String member) {
    FieldDefn f = withCodelist(source);
    FieldDomain declared = memberCodelists.get(member);
    return declared == null || f.domain() != null ? f : checked(f, declared);
  }

  private FieldDefn checked(FieldDefn f, FieldDomain list) {
    FieldType type = f.type();
    for (String code : list.codes().keySet()) {
      try {
        switch (type) {
          case INTEGER, INTEGER_LIST -> Integer.parseInt(code);
          case INTEGER64, INTEGER64_LIST -> Long.parseLong(code);
          case REAL, REAL_LIST -> Double.parseDouble(code);
          case STRING, STRING_LIST -> {}
          default ->
              throw Mapping.error(
                  "field '" + f.name() + "' is a " + type.displayName() + " and takes no codelist");
        }
      } catch (NumberFormatException e) {
        throw Mapping.error(
            "code '" + code + "' of codelist '" + list.name() + "' is not a "
                + type.displayName() + " (field '" + f.name() + "')");
      }
    }
    return f.withDomain(list);
  }

  private void add(List<FieldDefn> fields, Set<String> names, FieldDefn f, String name) {
    if (!names.add(name.toLowerCase(Locale.ROOT))) throw clash(name);
    fields.add(f.withName(name));
  }

  private JdalException clash(String name) {
    return Mapping.error(
        "two fields of layer '" + source.name() + "' would be called '" + name + "'");
  }

  /**
   * @param objects the embedded objects of the view
   * @param owners the object that a source field is collected into, by its index
   * @param sources the source index of each field of an object, by its name in the view
   */
  private record Collected(
      List<ObjectDefn> objects,
      Map<Integer, ObjectDefn> owners,
      Map<String, Integer> sources) {}

  private Collected collect(FeatureType t) {
    var objects = new ArrayList<ObjectDefn>();
    var owners = new HashMap<Integer, ObjectDefn>();
    var sources = new HashMap<String, Integer>();
    var properties = new HashSet<String>();
    mapping
        .collect()
        .forEach(
            (property, how) -> {
              if (!properties.add(property.toLowerCase(Locale.ROOT))) throw clash(property);
              var indexes = new ArrayList<Integer>();
              ObjectDefn object =
                  object(property, how.type(), "", property, how, t, sources, indexes);
              checkMembers(property, how);
              objects.add(object);
              for (int i : indexes) {
                if (owners.put(i, object) != null) {
                  throw Mapping.error(
                      "field '" + t.fields().get(i).name() + "' is collected twice");
                }
              }
            });
    return new Collected(objects, owners, sources);
  }

  private void checkMembers(String property, Mapping.Collect how) {
    if (how.type() == null) return;
    var paths = config.memberPaths(how.type());
    for (String member : how.from().keySet()) {
      if (!paths.contains(member)) {
        throw Mapping.error(
            "datatype '" + how.type() + "' has no member '" + member + "' (" + property + ")");
      }
    }
  }

  /**
   * The object of datatype {@code type} (or of the members that {@code from} names) at {@code path}
   * within the property.
   */
  private ObjectDefn object(
      String name,
      String type,
      String path,
      String property,
      Mapping.Collect how,
      FeatureType t,
      Map<String, Integer> sources,
      List<Integer> indexes) {
    List<Mapping.DatatypeMember> members =
        type != null
            ? config.datatypes().get(type)
            : how.from().keySet().stream().map(m -> new Mapping.DatatypeMember(m, null)).toList();
    List<ObjectPart> parts = new ArrayList<>();
    for (Mapping.DatatypeMember member : members) {
      String at = path + member.name();
      if (config.isObject(member)) {
        parts.add(
            object(member.name(), member.type(), at + ".", property, how, t, sources, indexes));
        continue;
      }
      String prefix = how.prefix() != null ? how.prefix() : property + "_";
      String wanted = how.from().getOrDefault(at, prefix + at.replace('.', '_'));
      int i =
          t.fieldIndex(wanted)
              .orElseThrow(
                  () ->
                      Mapping.error(
                          "no field '"
                              + wanted
                              + "' in layer '"
                              + source.name()
                              + "' for "
                              + property
                              + "."
                              + at));
      String sourceName = t.fields().get(i).name();
      if (!mapping.includes(sourceName)) {
        throw Mapping.error("field '" + sourceName + "' is collected but left out");
      }
      if (mapping.fields().containsKey(sourceName)) {
        throw Mapping.error("field '" + sourceName + "' is both renamed and collected");
      }
      String field = property + "." + at;
      if (config.codelist(member) != null) memberCodelists.put(field, config.codelist(member));
      sources.put(field, i);
      indexes.add(i);
      parts.add(new ObjectDefn.Member(member.name(), field));
    }
    return new ObjectDefn(name, type, parts);
  }

  private Feature map(Feature f) {
    FeatureType t = type();
    if (slots == null) return new Feature(t, f.fid(), f.values(), f.geometries());
    List<Object> values = new ArrayList<>(slots.size());
    var parsed = new HashMap<Integer, JsonValue>();
    for (int i = 0; i < slots.size(); i++) {
      Slot slot = slots.get(i);
      if (slot.provided() != null) {
        values.add(slot.provided().value(f));
        continue;
      }
      if (slot.path() == null) {
        values.add(f.values().get(slot.source()));
        continue;
      }
      try {
        JsonValue object =
            parsed.computeIfAbsent(slot.source(), s -> NestedValues.parse(f.values().get(s)));
        values.add(NestedValues.member(object, slot.path(), t.fields().get(i)));
      } catch (IllegalArgumentException e) {
        throw Mapping.error(
            "field '"
                + source.type().fields().get(slot.source()).name()
                + "' of feature "
                + f.fid()
                + " in layer '"
                + source.name()
                + "': "
                + e.getMessage());
      }
    }
    return new Feature(t, f.fid(), values, f.geometries());
  }

  /** The query for the source layer; the caller's predicate sees the new names. */
  private Query toSource(Query q) {
    Predicate<Feature> filter = q.filter();
    if (filter == null) return q;
    Predicate<Feature> whole = f -> filter.test(map(f));
    if (!(filter instanceof ValueFilter v)) return q.withFilter(whole);
    // the source gets the values by its names, so that it can look them up
    var values = new LinkedHashMap<String, Set<String>>();
    boolean all = true;
    for (var e : v.values().entrySet()) {
      int k = type().requireFieldIndex(e.getKey());
      Slot slot = slots == null ? new Slot(k, null) : slots.get(k);
      if (slot.provided() != null) {
        all = false; // checked again here, whether or not the source preselects
        Optional<Set<String>> stored = stored(slot, e.getValue());
        if (stored.isPresent()) values.put(source.type().fields().get(slot.source()).name(), stored.get());
        continue;
      }
      if (slot.path() != null) {
        all = false; // the source cannot look into its JSON
        continue;
      }
      values.put(source.type().fields().get(slot.source()).name(), e.getValue());
    }
    if (values.isEmpty()) return q.withFilter(whole);
    return q.withFilter(new ValueFilter(values, all && v.rest() == null ? null : whole));
  }

  /** The values of the source field that can give one of these values, if the slot can tell. */
  private static Optional<Set<String>> stored(Slot slot, Set<String> wanted) {
    if (slot.source() < 0) return Optional.empty();
    var out = new LinkedHashSet<String>();
    for (String value : wanted) {
      Optional<Set<String>> one = slot.provided().stored(value);
      if (one.isEmpty()) return Optional.empty();
      out.addAll(one.get());
    }
    return Optional.of(out);
  }

  private boolean filtersHere(Query q) {
    return q.where() != null && changesValues();
  }

  /** The source's name for a name in a filter on this view, or null if it must not get it. */
  private String sourceName(String property) {
    int i = FilterNames.resolve(type(), property);
    if (i == FilterNames.FID) {
      // a source field called FID, left out or renamed here, would take the name
      return source.type().fieldIndex("FID").isPresent() ? null : "FID";
    }
    if (i < 0) return null;
    if (slots == null) return source.type().fields().get(i).name();
    Slot slot = slots.get(i);
    // the source cannot look into its JSON, or has no such field
    return slot.path() == null && slot.provided() == null
        ? source.type().fields().get(slot.source()).name()
        : null;
  }

  @Override
  public Stream<Feature> features() {
    return source.features().map(this::map);
  }

  @Override
  public Stream<Feature> features(Query unreduced) {
    Query query = unreduced.withoutImpliedWhere();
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
  public Stream<Feature> features(Query unreduced, long offset) {
    Query query = unreduced.withoutImpliedWhere();
    return filtersHere(query)
        ? Layer.super.features(query, offset)
        : source.features(toSource(query), offset).map(this::map);
  }

  @Override
  public long count() {
    return source.count();
  }

  @Override
  public long count(Query unreduced) {
    Query query = unreduced.withoutImpliedWhere();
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

  /** The mapping's id field, or the source's, by its name here. */
  @Override
  public Optional<String> idField() {
    String configured = mapping == null ? null : mapping.id();
    String field = configured != null ? configured : source.idField().orElse(null);
    if (field == null) return Optional.empty();
    int i =
        source
            .type()
            .fieldIndex(field)
            .orElseThrow(
                () -> Mapping.error("no field '" + field + "' in layer '" + source.name() + "'"));
    type(); // fills in the slots
    if (slots == null) return Optional.of(type().fields().get(i).name());
    for (int k = 0; k < slots.size(); k++) {
      if (slots.get(k).source() == i && slots.get(k).path() == null) {
        return Optional.of(type().fields().get(k).name());
      }
    }
    if (configured != null) {
      throw Mapping.error("field '" + configured + "' is the id but is left out");
    }
    return Optional.empty();
  }

  @Override
  public Optional<Feature> featureByValue(String field, String value) {
    int k = type().requireFieldIndex(field);
    Slot slot = slots == null ? new Slot(k, null) : slots.get(k);
    if (slot.provided() != null) {
      Optional<Set<String>> stored = stored(slot, Set.of(value));
      if (stored.isEmpty()) return Layer.super.featureByValue(field, value);
      String name = source.type().fields().get(slot.source()).name();
      for (String candidate : stored.get()) {
        Optional<Feature> found =
            source
                .featureByValue(name, candidate)
                .map(this::map)
                .filter(f -> value.equals(String.valueOf(f.get(k))));
        if (found.isPresent()) return found;
      }
      return Optional.empty();
    }
    // the source cannot look into its JSON
    if (slot.path() != null) return Layer.super.featureByValue(field, value);
    return source
        .featureByValue(source.type().fields().get(slot.source()).name(), value)
        .map(this::map);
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
