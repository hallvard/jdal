package dev.jdal.geoforge;

import dev.jdal.geoforge.GeoForgeModel.Kind;
import dev.jdal.geoforge.GeoForgeModel.Property;
import dev.jdal.geoforge.GeoForgeModel.PropertyKind;
import dev.jdal.geoforge.GeoForgeModel.Type;
import dev.jdal.geoforge.ServiceModel.CollectionKind;
import dev.jdal.geoforge.ServiceModel.Link;
import dev.jdal.geoforge.ServiceModel.LinkKind;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Binds a model to the tables of the distribution database, by these rules. Tags have the name of
 * who they are for first: {@code distdb} for the database and {@code oapif} for the API.
 *
 * <ul>
 *   <li>A concrete feature type is a table and a collection, and so is a datatype that a feature
 *       has many of. {@code oapif.collection} false turns one off, on the type or on the property.
 *   <li>Names are lower case, with æ, ø and å as e, o and a. {@code distdb.column} gives another
 *       column, or {@code false} for none.
 *   <li>A property of a datatype is its members, in columns without prefix; the API gives them as
 *       an object.
 *   <li>The first geometry property is the geometry of the collection.
 *   <li>A parent and child relation is a column {@code <parent property>_fk} in the child's
 *       table; if both are to many, a table {@code <parent property>_<child property>} pairs them.
 * </ul>
 */
final class Binder {

  static final String COLUMN = "distdb.column";
  static final String COLLECTION = "oapif.collection";

  private final GeoForgeModel model;
  private final Scope scope;
  private final List<String> notes = new ArrayList<>();
  private final Map<String, Mutable> collections = new LinkedHashMap<>();
  private final Map<String, Type> concrete = new LinkedHashMap<>(); // served feature type by id
  private final Set<String> pairTables = new LinkedHashSet<>();

  /** A collection while it is built. */
  private static final class Mutable {
    final String id;
    final String title;
    final String description;
    final CollectionKind kind;
    final List<ServiceModel.Property> properties = new ArrayList<>();
    final List<Link> links = new ArrayList<>();
    String geometry;
    int geometries;
    Type owner; // of a data collection

    Mutable(String id, Type type, CollectionKind kind) {
      this.id = id;
      this.title = type.name();
      this.description = clean(type.description());
      this.kind = kind;
    }
  }

  Binder(GeoForgeModel model, Scope scope) {
    this.model = model;
    this.scope = scope;
  }

  /** The name that a model name has in the database. */
  static String column(String name) {
    return name.toLowerCase(Locale.ROOT)
        .replace('æ', 'e')
        .replace('ø', 'o')
        .replace('å', 'a');
  }

  /** The words of a description: the first language, on one line; null if there are none. */
  static String clean(String description) {
    if (description == null) return null;
    int english = description.indexOf("<engelsk>");
    String text = english < 0 ? description : description.substring(0, english);
    text = text.replaceAll("\\s+", " ").trim();
    return text.isEmpty() ? null : text;
  }

  ServiceModel bind() {
    List<Type> features =
        model.types().stream()
            .filter(t -> t.kind() == Kind.FEATURE && !t.isAbstract())
            .filter(t -> !Boolean.FALSE.equals(GeoForgeModel.flag(t.tags(), COLLECTION)))
            .filter(scope::isRoot)
            .toList();
    for (Type t : features) {
      concrete.put(column(t.name()), t);
      collections.put(column(t.name()), new Mutable(column(t.name()), t, CollectionKind.FEATURE));
    }
    for (Type t : features) values(t);
    for (Type t : features) relations(t);

    List<ServiceModel.Collection> out =
        collections.values().stream()
            .sorted(Comparator.comparing(c -> c.id))
            .map(
                c ->
                    new ServiceModel.Collection(
                        c.id,
                        c.title,
                        c.description,
                        c.kind,
                        c.id,
                        c.geometry,
                        c.geometries > 1,
                        List.copyOf(c.properties),
                        List.copyOf(c.links)))
            .toList();
    return new ServiceModel(out, List.copyOf(pairTables), List.copyOf(notes));
  }

  /** The columns of a feature type's table, as properties, and its data collections. */
  private void values(Type type) {
    Mutable c = collections.get(column(type.name()));
    for (Property p : model.properties(type)) {
      switch (p.kind()) {
        case GEOMETRY -> {
          String column = columnOf(p);
          if (column == null) break;
          if (c.geometry == null) c.geometry = column;
          c.geometries++;
        }
        case CHILD, PARENT -> {}
        default -> {
          Type t = model.typeOf(p);
          if (t == null) {
            notes.add(type.name() + "." + p.name() + " has the unknown type " + p.type());
          } else if (t.kind() == Kind.FEATURE) {
            notes.add(type.name() + "." + p.name() + " is a relation without child or parent");
          } else if (!scope.allows(t)) {
            // outside the scope: not part of the service
          } else if (p.many()) {
            many(type, c, p, t);
          } else {
            value(type.name(), p, t, c.properties);
          }
        }
      }
    }
  }

  /** The column of a property: its tag, or its name; null if it has none. */
  private String columnOf(Property p) {
    String tag = GeoForgeModel.text(p.tags(), COLUMN);
    if (tag != null) return tag.equalsIgnoreCase("false") ? null : tag;
    if (Boolean.FALSE.equals(GeoForgeModel.flag(p.tags(), COLUMN))) return null;
    return column(p.name());
  }

  /** Adds a property that has at most one value. */
  private void value(String where, Property p, Type t, List<ServiceModel.Property> out) {
    if (t.kind() == Kind.DATATYPE) {
      if (columnOf(p) == null) return;
      List<ServiceModel.Property> members = new ArrayList<>();
      for (Property m : model.properties(t)) {
        if (m.kind() == PropertyKind.GEOMETRY) continue;
        Type mt = model.typeOf(m);
        if (mt != null && !scope.allows(mt)) continue;
        if (mt == null || mt.kind() == Kind.FEATURE || m.many()) {
          notes.add(where + "." + p.name() + "." + m.name() + " is left out of its object");
          continue;
        }
        value(where + "." + p.name(), m, mt, members);
      }
      out.add(
          new ServiceModel.Property(
              p.name(), clean(p.description()), null, null, t.name(), List.copyOf(members)));
      return;
    }
    String column = columnOf(p);
    if (column == null) return;
    out.add(
        new ServiceModel.Property(
            p.name(), clean(p.description()), column, fieldType(t), null, List.of()));
  }

  /** The type that values of a model type have when jdal reads them from JSON; null for text. */
  private String fieldType(Type t) {
    String name = t.kind() == Kind.BUILTIN ? t.params().getOrDefault("base", t.name()) : null;
    return switch (name == null ? "" : name) {
      case "Integer" -> "Integer";
      case "Real" -> "Real";
      case "Boolean" -> "Boolean";
      case "Date" -> "Date";
      case "DateTime" -> "DateTime";
      default -> null;
    };
  }

  /** A property with many values: the rows of a data table, or a code list we do not serve yet. */
  private void many(Type owner, Mutable c, Property p, Type t) {
    if (t.kind() != Kind.DATATYPE) {
      notes.add(owner.name() + "." + p.name() + " has many values of " + t.name() + ": left out");
      return;
    }
    if (Boolean.FALSE.equals(GeoForgeModel.flag(p.tags(), COLLECTION))
        || Boolean.FALSE.equals(GeoForgeModel.flag(t.tags(), COLLECTION))) {
      return;
    }
    String id = column(t.name());
    if (!scope.allows(t)) return;
    Mutable data = collections.get(id);
    if (data != null) {
      if (data.owner != owner) {
        notes.add(
            owner.name() + "." + p.name() + ": " + id + " already belongs to " + data.owner.name());
      }
      return;
    }
    data = new Mutable(id, t, CollectionKind.DATA);
    data.owner = owner;
    collections.put(id, data);
    for (Property m : model.properties(t)) {
      Type mt = model.typeOf(m);
      if (mt == null || mt.kind() == Kind.FEATURE || m.many() || m.kind() == PropertyKind.GEOMETRY) {
        notes.add(t.name() + "." + m.name() + " is left out of its table");
        continue;
      }
      value(t.name(), m, mt, data.properties);
    }
    String fk = foreignKey(p, owner.name());
    String back = Character.toLowerCase(owner.name().charAt(0)) + owner.name().substring(1);
    String ownerId = column(owner.name());
    data.links.add(
        new Link(back, null, ownerId, LinkKind.FIELD, fk, null, null, null));
    c.links.add(
        new Link(p.name(), clean(p.description()), id, LinkKind.INVERSE_FIELD, fk, null, null, null));
  }

  /** The links that the parent and child properties of a type give. */
  private void relations(Type type) {
    Mutable c = collections.get(column(type.name()));
    for (Property p : model.properties(type)) {
      if (p.kind() != PropertyKind.PARENT && p.kind() != PropertyKind.CHILD) continue;
      Type target = model.typeOf(p);
      if (target == null || target.kind() != Kind.FEATURE) {
        notes.add(type.name() + "." + p.name() + " relates to what is not a feature type");
        continue;
      }
      List<Type> targets = served(target);
      if (targets.size() != 1) {
        if (targets.size() > 1) {
          notes.add(
              type.name() + "." + p.name() + " leads to " + targets.size() + " collections: left out");
        }
        continue;
      }
      Type other = targets.getFirst();
      // the property on the other side that is the same relation
      PropertyKind opposite =
          p.kind() == PropertyKind.PARENT ? PropertyKind.CHILD : PropertyKind.PARENT;
      Property back =
          model.properties(other).stream()
              .filter(q -> q.kind() == opposite && model.typeOf(q) != null)
              .filter(q -> model.isA(type, q.type()))
              .findFirst()
              .orElse(null);
      Property parent = p.kind() == PropertyKind.PARENT ? p : back;
      Property child = p.kind() == PropertyKind.CHILD ? p : back;
      if (parent == null) {
        notes.add(type.name() + "." + p.name() + " has no parent property in " + other.name());
        continue;
      }
      String name = p.name();
      if (c.properties.stream().anyMatch(q -> q.name().equalsIgnoreCase(name))) {
        notes.add(type.name() + "." + name + " is a property too: link left out");
        continue;
      }
      String description = clean(p.description());
      String otherId = column(other.name());
      if (child != null && child.many() && parent.many()) {
        String qColumn = column(parent.name()) + "_fk";
        String cColumn = column(child.name()) + "_fk";
        String table = column(parent.name()) + "_" + column(child.name());
        pairTables.add(table);
        boolean fromChild = p.kind() == PropertyKind.PARENT;
        c.links.add(
            new Link(
                name,
                description,
                otherId,
                LinkKind.THROUGH,
                null,
                table,
                fromChild ? cColumn : qColumn,
                fromChild ? qColumn : cColumn));
      } else if (p.kind() == PropertyKind.PARENT) {
        c.links.add(
            new Link(name, description, otherId, LinkKind.FIELD, fk(parent), null, null, null));
      } else {
        c.links.add(
            new Link(
                name, description, otherId, LinkKind.INVERSE_FIELD, fk(parent), null, null, null));
      }
    }
  }

  /** The column that holds the id of the other feature: tagged, or the property and {@code _fk}. */
  private static String foreignKey(Property relation, String defaultName) {
    String tag = GeoForgeModel.text(relation.tags(), COLUMN);
    return tag != null ? tag : column(defaultName) + "_fk";
  }

  private static String fk(Property parent) {
    return foreignKey(parent, parent.name());
  }

  /** The served feature types that are, or extend, a type. */
  private List<Type> served(Type type) {
    return concrete.values().stream().filter(t -> model.isA(t, type.qname())).toList();
  }
}
