package dev.jdal.styling;

import dev.jdal.expr.Expression;
import java.util.List;

/**
 * @param filter the features drawn; null for all
 * @param isElse draw the features no other rule of the layer style takes; {@code filter} is null
 */
public record Rule(
    String name,
    String title,
    Expression filter,
    ScaleRange scales,
    boolean isElse,
    List<Symbolizer> symbolizers) {

  public Rule {
    symbolizers = List.copyOf(symbolizers);
    if (scales == null) scales = ScaleRange.ALL;
  }
}
