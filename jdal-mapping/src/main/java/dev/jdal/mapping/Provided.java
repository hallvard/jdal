package dev.jdal.mapping;

import dev.jdal.feature.Feature;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** The values of one provided field of a layer. */
public interface Provided {

  /** The names of the source fields that the values are made from. */
  List<String> reads();

  /** The value for a feature of the source layer, or null if there is none. */
  Object value(Feature source);

  /**
   * The source field that every value is made from that field's value alone, one to one (as in
   * {@code {lokalId:unbrace}}), or empty. Then {@link #stored} may tell which values to look for.
   */
  default Optional<String> converts() {
    return Optional.empty();
  }

  /**
   * The values of the source field {@link #converts()} that can give {@code value}, at most those,
   * so that a source can preselect with them; empty if that is not known. The caller still checks
   * the features it gets.
   */
  default Optional<Set<String>> stored(String value) {
    return Optional.empty();
  }
}
