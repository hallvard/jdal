package dev.jdal.styling;

import dev.jdal.expr.EvalSettings;
import java.util.List;

/**
 * Styles for a set of layers, independent of the format they were read from.
 *
 * @param settings how the expressions of the rules treat case, missing values and types; set by the
 *     reader to match the source format
 * @param layers in drawing order; a layer name may occur more than once, each being a pass of its
 *     own
 */
public record StyleSheet(
    String name, String title, EvalSettings settings, List<LayerStyle> layers) {

  public StyleSheet {
    layers = List.copyOf(layers);
  }
}
