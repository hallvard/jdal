package dev.jdal.core;

import dev.jdal.feature.Feature;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Text fields that must have exactly these values, case included, unlike in an attribute filter in
 * OGR SQL. It is a {@linkplain Query#filter() filter}, so every layer applies it, and a store that
 * knows it can look the values up in an index. Predicates joined to it with {@link #and} keep it so.
 *
 * @param values by field name, the values of which the field must have one; no value of a field with
 *     an empty set will do
 * @param rest what else must hold, or null
 */
public record ValueFilter(Map<String, Set<String>> values, Predicate<Feature> rest)
    implements Predicate<Feature> {

  public ValueFilter {
    var copy = new LinkedHashMap<String, Set<String>>();
    values.forEach((k, v) -> copy.put(k, Collections.unmodifiableSet(new LinkedHashSet<>(v))));
    values = Collections.unmodifiableMap(copy);
  }

  @Override
  public boolean test(Feature f) {
    for (var e : values.entrySet()) {
      Object value = f.get(f.type().requireFieldIndex(e.getKey()));
      if (value == null || !e.getValue().contains(value.toString())) return false;
    }
    return rest == null || rest.test(f);
  }

  @Override
  public ValueFilter and(Predicate<? super Feature> other) {
    Predicate<Feature> next = other::test;
    return new ValueFilter(values, rest == null ? next : rest.and(next));
  }

  /**
   * The fields that have one value, as an attribute filter in OGR SQL, which accepts what this filter
   * accepts and more: other cases of the same texts, and anything in the other fields. Empty if no
   * field has just one value.
   */
  public String where() {
    return values.entrySet().stream()
        .filter(e -> e.getValue().size() == 1)
        .map(
            e ->
                "\""
                    + e.getKey().replace("\\", "\\\\").replace("\"", "\\\"")
                    + "\" = '"
                    + e.getValue().iterator().next().replace("'", "''")
                    + "'")
        .collect(Collectors.joining(" AND "));
  }
}
