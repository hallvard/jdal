package dev.jdal.styling;

import dev.jdal.expr.Expression;
import java.util.List;

/**
 * @param families in order of preference; empty for the default
 * @param style {@code normal}, {@code italic} or {@code oblique}
 * @param weight {@code normal} or {@code bold}
 */
public record Font(List<String> families, String style, String weight, Expression size) {

  public Font {
    families = List.copyOf(families);
  }
}
