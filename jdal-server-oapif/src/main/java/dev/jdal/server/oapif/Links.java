package dev.jdal.server.oapif;

import dev.jdal.core.Dataset;
import dev.jdal.core.Diagnostics;
import dev.jdal.core.JdalException;
import dev.jdal.core.Layer;
import dev.jdal.core.Query;
import dev.jdal.core.ValueFilter;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** The {@link LinkDefinition}s, checked against the collections of a dataset. */
final class Links {

  private Links() {}

  /**
   * @param targets the collections that it leads to, at least one
   * @param table the layer that pairs ids, for a link through one, else null
   */
  record Link(String name, LinkDefinition definition, List<Collection> targets, Layer table) {

    /** Whether it is defined to lead to more than one collection, so that items cannot give it. */
    boolean several() {
      return definition.to().size() > 1;
    }

    /** The collection that a link leads to which is not {@link #several}. */
    Collection target() {
      return targets.getFirst();
    }

    /** Whether items of the declaring collection take a parameter named after this link. */
    boolean parameter() {
      return table != null;
    }

    /**
     * The ids that a feature of the declaring collection must have for this link, followed from the
     * other end, to lead to it: those paired with {@code id} of the target.
     */
    Set<String> related(String id) {
      LinkDefinition.Through through = definition.through();
      Map<String, Set<String>> wanted = Map.of(through.to(), Set.of(id));
      // the attribute filter is for sources that preselect with it
      Query query =
          Query.sql(new ValueFilter(wanted, null).where()).withAnyOf(wanted);
      int from = table.type().requireFieldIndex(through.from());
      var out = new LinkedHashSet<String>();
      try (Stream<Feature> rows = table.features(query)) {
        rows.forEach(
            row -> {
              Object value = row.get(from);
              if (value != null) out.add(value.toString());
            });
      }
      return out;
    }
  }

  /**
   * Gives the collections their links. A link to or through something that is not there is left out
   * with a warning; one that does not fit the data is a mistake.
   */
  static void resolve(
      Dataset dataset,
      Map<String, Map<String, LinkDefinition>> definitions,
      Map<String, Collection> collections) {
    definitions.forEach(
        (id, links) -> {
          Collection c = collections.get(id);
          if (c == null) {
            Diagnostics.warn("The links of " + id + " are left out: there is no such collection");
            return;
          }
          var out = new ArrayList<Link>();
          links.forEach(
              (name, definition) -> {
                Link link = resolve(dataset, definitions, collections, c, name, definition);
                if (link != null) out.add(link);
              });
          c.links(List.copyOf(out));
        });
  }

  private static Link resolve(
      Dataset dataset,
      Map<String, Map<String, LinkDefinition>> definitions,
      Map<String, Collection> collections,
      Collection c,
      String name,
      LinkDefinition link) {
    String where = "link " + name + " of " + c.id();
    var targets = new ArrayList<Collection>();
    var missing = new ArrayList<String>();
    for (String to : link.to()) {
      Collection found = collections.get(to);
      if (found != null) targets.add(found);
      else missing.add(to);
    }
    if (targets.isEmpty()) {
      Diagnostics.warn("The " + where + " is left out: there is no collection " + missing.getFirst());
      return null;
    }
    for (String to : missing) {
      Diagnostics.warn("The " + where + " does not lead to " + to + ": there is no such collection");
    }
    Collection target = targets.getFirst();
    FeatureType type = c.layer().type();
    if (type.fieldIndex(name).isPresent()
        || type.objects().stream().anyMatch(o -> o.name().equalsIgnoreCase(name))
        || type.geomFields().stream().anyMatch(g -> g.name().equalsIgnoreCase(name))) {
      throw error(where + ": a property has that name");
    }
    if (link.field() != null) {
      require(type, link.field(), where);
      return new Link(name, link, List.copyOf(targets), null);
    }
    if (link.inverseField() != null) {
      for (Collection each : targets) {
        if (each.queryable(link.inverseField()).isEmpty()) {
          throw error(
              where + ": " + each.id() + " has no field '" + link.inverseField() + "' to ask for");
        }
      }
      return new Link(name, link, List.copyOf(targets), null);
    }
    LinkDefinition.Through through = link.through();
    Layer table =
        dataset.layers().stream()
            .filter(l -> l.name().equalsIgnoreCase(through.table()))
            .findFirst()
            .orElse(null);
    if (table == null) {
      Diagnostics.warn("The " + where + " is left out: there is no table " + through.table());
      return null;
    }
    require(table.type(), through.from(), where);
    require(table.type(), through.to(), where);
    if (c.layer().idField().isEmpty()) {
      // not supported yet: finding features by a list of feature ids
      throw error(where + ": " + c.id() + " needs an id field for a link through a table");
    }
    if (Api.ITEMS_PARAMETERS.contains(name) || c.queryable(name).isPresent()) {
      throw error(where + ": the name is taken by a parameter of the items");
    }
    boolean back =
        definitions.getOrDefault(target.id(), Map.of()).values().stream()
            .anyMatch(
                other ->
                    other.through() != null
                        && other.to().contains(c.id())
                        && other.through().table().equalsIgnoreCase(through.table())
                        && other.through().from().equalsIgnoreCase(through.to())
                        && other.through().to().equalsIgnoreCase(through.from()));
    if (!back) {
      throw error(
          where
              + ": "
              + target.id()
              + " needs the link back, through "
              + through.table()
              + " from "
              + through.to()
              + " to "
              + through.from());
    }
    return new Link(name, link, List.copyOf(targets), table);
  }

  /** The name that the link back has in the target, which is the parameter that follows a link. */
  static String back(Collection c, Link link) {
    LinkDefinition.Through through = link.definition().through();
    return link.target().links().stream()
        .filter(
            other ->
                other.parameter()
                    && other.target().id().equals(c.id())
                    && other.table().name().equalsIgnoreCase(link.table().name())
                    && other.definition().through().from().equalsIgnoreCase(through.to())
                    && other.definition().through().to().equalsIgnoreCase(through.from()))
        .findFirst()
        .orElseThrow()
        .name();
  }

  private static void require(FeatureType type, String field, String where) {
    if (type.fieldIndex(field).isEmpty()) {
      throw error(where + ": " + type.name() + " has no field '" + field + "'");
    }
  }

  private static JdalException error(String message) {
    return new JdalException("API configuration: " + message);
  }
}
