package dev.jdal.mapping;

import java.util.Optional;
import java.util.Set;

/**
 * Changes a value that is put into a template, as in {@code {name:lower}}. Found with {@link
 * java.util.ServiceLoader}, so that others can be added; a modifier knows nothing about the field
 * that the text comes from.
 */
public interface TemplateModifier {

  /** The name after the colon, e.g. {@code lower}. */
  String name();

  String apply(String value);

  /**
   * The values that {@link #apply} turns into {@code result}, at most those: a superset is fine,
   * since the features found with them are checked again. Empty means not known, as for a modifier
   * that loses information; a set without members means that no value gives the result. It lets a
   * filter on a converted field look for the stored values instead of reading everything.
   */
  default Optional<Set<String>> invert(String result) {
    return Optional.empty();
  }
}
