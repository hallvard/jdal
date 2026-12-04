package dev.jdal.server.oapif;

import dev.jdal.core.Layer;
import dev.jdal.core.Query;
import dev.jdal.core.ValueFilter;
import dev.jdal.feature.Feature;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Follows links from features to the related features, to give structures whole: the paths of an
 * {@code expand} parameter, such as {@code holes.surveys}. Related features are read level by level,
 * for all parents together, so the number of queries follows the paths, not the number of features.
 *
 * <p>An instance expands one batch of the features that the paths start from, so that what is held
 * in memory follows the size of a batch, not of a download. It knows nothing of the formats that the
 * features are written in.
 */
final class Expansion {

  /** The most links in a path. */
  static final int MAX_DEPTH = 8;

  private static final int MAX_PATHS = 50;

  /** The most values that one query asks for. */
  private static final int BATCH = 500;

  /**
   * A link to follow, and what to follow from the features that it leads to: by the collection of
   * those, then by the names of the links.
   */
  record Branch(Links.Link link, Map<Collection, Map<String, Branch>> then) {
    /** What to follow from the features of one of the collections that the link leads to. */
    Map<String, Branch> from(Collection target) {
      return then.getOrDefault(target, Map.of());
    }
  }

  /** A feature and, by link name, those related to it that were asked for. */
  static final class Node {
    final Collection collection;
    final Feature feature;
    final Map<String, List<Node>> related = new LinkedHashMap<>();

    Node(Collection collection, Feature feature) {
      this.collection = collection;
      this.feature = feature;
    }
  }

  /** What hears of the features found, and chooses which to follow links from. */
  interface Listener {
    /** A feature that links have led to; once for each place in the tree and batch. */
    void found(Node node);

    /** A row of a table of pairs that a link has gone through. */
    default void paired(Layer table, Feature row) {}

    /** Whether to follow further from this node, which the branch has led to. */
    default boolean follow(Branch branch, Node node) {
      return true;
    }

    /** The most rows of tables of pairs that one query may give. */
    default long mostPairs() {
      return Long.MAX_VALUE;
    }

    /** The exception for more than that. */
    default RuntimeException tooMany() {
      return new IllegalStateException("Too many pairs");
    }
  }

  private final Listener listener;

  Expansion(Listener listener) {
    this.listener = listener;
  }

  /** A collection that a path has led to, and what is followed from there. */
  private record Reached(Collection collection, Map<String, Branch> level) {}

  /**
   * The links to follow from each of the collections, for paths of link names separated by dots. A
   * name is followed from each collection reached that has such a link, and at least one must have
   * it. {@code *} stands for all child links, and {@code **} at the end of a path for all child links
   * all the way down.
   *
   * @return by collection; those that no path applies to are left out
   */
  static Map<Collection, Map<String, Branch>> trees(List<String> paths, List<Collection> roots) {
    if (paths.size() > MAX_PATHS) {
      throw ApiException.badParameter("expand has more than " + MAX_PATHS + " paths");
    }
    var out = new LinkedHashMap<Collection, Map<String, Branch>>();
    for (String path : paths) {
      String[] names = path.strip().split("\\.", -1);
      if (names.length > MAX_DEPTH) {
        throw ApiException.badParameter("A path of expand has more than " + MAX_DEPTH + " links");
      }
      List<Reached> reached =
          roots.stream().map(c -> new Reached(c, new LinkedHashMap<>())).toList();
      var starts = reached;
      for (int i = 0; i < names.length; i++) {
        String name = names[i];
        if (name.equals("**")) {
          if (i < names.length - 1) {
            throw ApiException.badParameter("expand: ** must end its path (in " + path + ")");
          }
          for (Reached at : reached) {
            descend(at.collection(), at.level(), new ArrayList<>(List.of(at.collection())));
          }
          break;
        }
        var next = new ArrayList<Reached>();
        boolean found = false;
        for (Reached at : reached) {
          for (Links.Link link : at.collection().links()) {
            if (name.equals("*")
                ? !link.definition().child()
                : !link.name().equalsIgnoreCase(name)) continue;
            found = true;
            Branch branch = branch(at.level(), link);
            for (Collection target : link.targets()) {
              next.add(new Reached(target, level(branch, target)));
            }
          }
        }
        // a wildcard may find nothing; a name must be known
        if (!found && !name.equals("*")) throw unknown(name, i, reached, path);
        reached = next;
      }
      for (Reached start : starts) {
        if (start.level().isEmpty()) continue;
        merge(out.computeIfAbsent(start.collection(), c -> new LinkedHashMap<>()), start.level());
      }
    }
    return out;
  }

  private static ApiException unknown(String name, int step, List<Reached> reached, String path) {
    if (step == 0) {
      return ApiException.badParameter("expand: no chosen collection has the link '" + name + "'");
    }
    var from = reached.stream().map(r -> r.collection().id()).distinct().toList();
    return ApiException.badParameter(
        "expand: "
            + (from.size() == 1
                ? from.getFirst() + " has no link"
                : "none of the " + from.size() + " collections reached has the link")
            + " '"
            + name
            + "' (in "
            + path
            + ")");
  }

  /** Follows all child links, and those of what they lead to. */
  private static void descend(Collection c, Map<String, Branch> level, List<Collection> above) {
    for (Links.Link link : c.links()) {
      if (!link.definition().child()) continue;
      Branch branch = branch(level, link);
      for (Collection target : link.targets()) {
        // such a structure has no end that is known beforehand
        if (above.contains(target)) {
          throw ApiException.badParameter(
              "expand: ** goes round, from "
                  + c.id()
                  + " back to "
                  + target.id()
                  + ": name the links");
        }
        above.add(target);
        descend(target, level(branch, target), above);
        above.removeLast();
      }
    }
  }

  private static Branch branch(Map<String, Branch> level, Links.Link link) {
    return level.computeIfAbsent(link.name(), n -> new Branch(link, new LinkedHashMap<>()));
  }

  private static Map<String, Branch> level(Branch branch, Collection target) {
    return branch.then().computeIfAbsent(target, c -> new LinkedHashMap<>());
  }

  /** Adds what one path asks for to what others do. */
  private static void merge(Map<String, Branch> into, Map<String, Branch> from) {
    from.forEach(
        (name, branch) -> {
          Branch there = branch(into, branch.link());
          branch.then().forEach((target, level) -> merge(level(there, target), level));
        });
  }

  /**
   * What tells apart what has been remembered: the value of the id field. Without one the whole
   * feature, as some stores number the rows of each answer anew, so that the fid alone does not.
   */
  static Object identity(Collection c, Feature f) {
    return c.layer().idField().isPresent() && id(c, f) != null ? id(c, f) : f;
  }

  /** What has been seen, by some key of its own for each thing remembered. */
  static final class Seen {
    private final Map<Object, Set<Object>> sets = new IdentityHashMap<>();

    /** Whether this is the first time. */
    boolean add(Object of, Object value) {
      return sets.computeIfAbsent(of, k -> new HashSet<>()).add(value);
    }
  }

  /**
   * The collections and tables that can give the same feature or row more than once, when each
   * feature is followed from once at each place of the trees: those with several places, and the
   * collections that a field or a table of pairs leads to, which many features may share.
   */
  static Set<Object> repeating(List<Collection> roots, Map<Collection, Map<String, Branch>> trees) {
    var places = new IdentityHashMap<Object, Integer>();
    for (Collection c : roots) {
      places.merge(c, 1, Integer::sum);
      count(trees.getOrDefault(c, Map.of()), places);
    }
    var out = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
    places.forEach(
        (what, n) -> {
          if (n > 1) out.add(what);
        });
    return out;
  }

  private static void count(Map<String, Branch> tree, Map<Object, Integer> places) {
    for (Branch branch : tree.values()) {
      if (branch.link().table() != null) places.merge(branch.link().table(), 1, Integer::sum);
      int n = branch.link().definition().inverseField() != null ? 1 : 2;
      for (Collection target : branch.link().targets()) {
        places.merge(target, n, Integer::sum);
        count(branch.from(target), places);
      }
    }
  }

  /** Fills in what is related to these features of one collection, as the tree says. */
  void expand(List<Node> parents, Map<String, Branch> tree) {
    if (parents.isEmpty()) return;
    tree.forEach(
        (name, branch) -> {
          for (Node parent : parents) parent.related.put(name, new ArrayList<>());
          for (Collection target : branch.link().targets()) {
            // a feature that several parents lead to is one node, and expanded once
            var found = new LinkedHashMap<Object, Node>();
            follow(parents, name, branch.link(), target, found);
            Map<String, Branch> then = branch.from(target);
            if (then.isEmpty()) continue;
            expand(found.values().stream().filter(n -> listener.follow(branch, n)).toList(), then);
          }
        });
  }

  private void follow(
      List<Node> parents,
      String name,
      Links.Link link,
      Collection target,
      Map<Object, Node> found) {
    LinkDefinition definition = link.definition();
    // what each parent is looked up by: the field that names the other, or its own id
    var keys = new IdentityHashMap<Node, String>();
    for (Node parent : parents) {
      String key;
      if (definition.field() != null) {
        Object value =
            parent.feature.get(parent.feature.type().requireFieldIndex(definition.field()));
        key = value == null ? null : value.toString();
      } else {
        key = id(parent.collection, parent.feature);
      }
      if (key != null) keys.put(parent, key);
    }
    var wanted = new LinkedHashSet<String>();
    for (Node parent : parents) if (keys.containsKey(parent)) wanted.add(keys.get(parent));

    // the related features of each key
    var related = new LinkedHashMap<String, List<Node>>();
    if (definition.field() != null) {
      byId(target, wanted, found).forEach((key, node) -> related.put(key, List.of(node)));
    } else if (definition.inverseField() != null) {
      String field = target.queryable(definition.inverseField()).orElseThrow().name();
      int i = target.layer().type().requireFieldIndex(field);
      matching(
          target.layer(),
          field,
          wanted,
          f -> {
            Object value = f.get(i);
            if (value == null) return;
            related.computeIfAbsent(value.toString(), k -> new ArrayList<>())
                .add(node(target, f, found));
          });
    } else {
      through(link, wanted, found, related);
    }
    for (Node parent : parents) {
      String key = keys.get(parent);
      if (key != null) parent.related.get(name).addAll(related.getOrDefault(key, List.of()));
    }
  }

  private void through(
      Links.Link link,
      Set<String> wanted,
      Map<Object, Node> found,
      Map<String, List<Node>> related) {
    LinkDefinition.Through through = link.definition().through();
    Layer table = link.table();
    int from = table.type().requireFieldIndex(through.from());
    int to = table.type().requireFieldIndex(through.to());
    var rows = new ArrayList<Feature>();
    var others = new LinkedHashSet<String>();
    matching(
        table,
        through.from(),
        wanted,
        row -> {
          if (row.get(from) == null || row.get(to) == null) return;
          // pairs of features that are not there would otherwise have no bound
          if (rows.size() >= listener.mostPairs()) throw listener.tooMany();
          rows.add(row);
          others.add(row.get(to).toString());
        });
    Map<String, Node> targets = byId(link.target(), others, found);
    for (Feature row : rows) {
      Node node = targets.get(row.get(to).toString());
      if (node == null) continue;
      listener.paired(table, row);
      related.computeIfAbsent(row.get(from).toString(), k -> new ArrayList<>()).add(node);
    }
  }

  /** The features with these ids, by id. */
  private Map<String, Node> byId(Collection c, Set<String> ids, Map<Object, Node> found) {
    var out = new LinkedHashMap<String, Node>();
    var field = c.layer().idField();
    if (field.isPresent()) {
      int i = c.layer().type().requireFieldIndex(field.get());
      matching(
          c.layer(),
          field.get(),
          ids,
          f -> {
            if (f.get(i) != null) out.putIfAbsent(f.get(i).toString(), node(c, f, found));
          });
    } else {
      for (String id : ids) {
        long fid;
        try {
          fid = Long.parseLong(id);
        } catch (NumberFormatException e) {
          continue; // names no feature
        }
        c.layer().feature(fid).ifPresent(f -> out.put(id, node(c, f, found)));
      }
    }
    return out;
  }

  private Node node(Collection c, Feature f, Map<Object, Node> found) {
    return found.computeIfAbsent(
        identity(c, f),
        k -> {
          var node = new Node(c, f);
          listener.found(node);
          return node;
        });
  }

  /** The rows whose {@code field} has one of the values. */
  private static void matching(
      Layer layer, String field, Set<String> values, Consumer<Feature> each) {
    var all = new ArrayList<>(values);
    for (int start = 0; start < all.size(); start += BATCH) {
      var batch = new LinkedHashSet<>(all.subList(start, Math.min(start + BATCH, all.size())));
      Map<String, Set<String>> wanted = Map.of(field, batch);
      // for one value there is also an attribute filter, for sources that preselect with it
      String where = new ValueFilter(wanted, null).where();
      Query query = where.isEmpty() ? Query.ALL : Query.sql(where);
      try (Stream<Feature> s = layer.features(query.withAnyOf(wanted))) {
        s.forEach(each);
      }
    }
  }

  /** The id that links name a feature by, or null if it has none. */
  private static String id(Collection c, Feature f) {
    var field = c.layer().idField();
    if (field.isPresent()) {
      Object value = f.get(f.type().requireFieldIndex(field.get()));
      return value == null ? null : value.toString();
    }
    return f.hasFid() ? Long.toString(f.fid()) : null;
  }

}
