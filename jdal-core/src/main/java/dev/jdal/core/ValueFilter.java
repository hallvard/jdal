package dev.jdal.core;

import dev.jdal.feature.Feature;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Text fields that must have exactly these values, case included, unlike in an attribute filter in
 * OGR SQL. It is a {@linkplain Query#filter() filter}, so every layer applies it, and a store that
 * knows it can look the values up in an index. Predicates joined to it with {@link #and} keep it so.
 *
 * @param values the value by field name
 * @param rest what else must hold, or null
 */
public record ValueFilter(Map<String, String> values, Predicate<Feature> rest)
    implements Predicate<Feature> {

  public ValueFilter {
    values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
  }

  @Override
  public boolean test(Feature f) {
    for (var e : values.entrySet()) {
      Object value = f.get(f.type().requireFieldIndex(e.getKey()));
      if (value == null || !value.toString().equals(e.getValue())) return false;
    }
    return rest == null || rest.test(f);
  }

  @Override
  public ValueFilter and(Predicate<? super Feature> other) {
    Predicate<Feature> next = other::test;
    return new ValueFilter(values, rest == null ? next : rest.and(next));
  }

  /**
   * The values as an attribute filter in OGR SQL, which accepts what this filter accepts and also
   * other cases of the same texts.
   */
  public String where() {
    return values.entrySet().stream()
        .map(
            e ->
                "\""
                    + e.getKey().replace("\\", "\\\\").replace("\"", "\\\"")
                    + "\" = '"
                    + e.getValue().replace("'", "''")
                    + "'")
        .collect(Collectors.joining(" AND "));
  }
}
