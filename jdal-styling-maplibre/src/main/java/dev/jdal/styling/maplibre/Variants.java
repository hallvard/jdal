package dev.jdal.styling.maplibre;

import dev.jdal.expr.Expression;
import dev.jdal.styling.Graphic;
import dev.jdal.styling.Paint;
import dev.jdal.styling.Stroke;
import java.util.stream.Stream;

/**
 * An image cannot depend on the feature, so a mark that does is drawn once for each case. Values
 * that are matches or steps with the same input and cases as the first are taken together.
 */
final class Variants {

  private Variants() {}

  /** The first match or step on a property among the values of the mark, or null. */
  static Expression driver(Graphic.Mark mark) {
    Paint fill = mark.fill();
    Stroke stroke = mark.stroke();
    return Stream.of(
            fill == null ? null : fill.color(),
            fill == null ? null : fill.opacity(),
            stroke == null ? null : stroke.color(),
            stroke == null ? null : stroke.opacity(),
            stroke == null ? null : stroke.width())
        .filter(
            e ->
                e instanceof Expression.Match m && m.input() instanceof Expression.Property
                    || e instanceof Expression.Step s
                        && s.input() instanceof Expression.Property)
        .findFirst()
        .orElse(null);
  }

  /** The mark as drawn in case {@code index} of the driver; -1 for no match or below. */
  static Graphic.Mark of(Graphic.Mark mark, Expression driver, int index) {
    Paint fill = mark.fill();
    Stroke s = mark.stroke();
    return new Graphic.Mark(
        mark.shape(),
        fill == null
            ? null
            : new Paint(
                pick(fill.color(), driver, index),
                pick(fill.opacity(), driver, index),
                fill.pattern()),
        s == null
            ? null
            : new Stroke(
                pick(s.color(), driver, index),
                pick(s.opacity(), driver, index),
                pick(s.width(), driver, index),
                s.dashes(),
                s.dashOffset(),
                s.cap(),
                s.join(),
                s.pattern()));
  }

  /** The result of {@code e} in that case, if it has the driver's input and cases. */
  private static Expression pick(Expression e, Expression driver, int index) {
    if (e instanceof Expression.Match m
        && driver instanceof Expression.Match d
        && m.input().equals(d.input())
        && m.branches().stream()
            .map(Expression.Branch::labels)
            .toList()
            .equals(d.branches().stream().map(Expression.Branch::labels).toList())) {
      return index < 0 ? m.otherwise() : m.branches().get(index).result();
    }
    if (e instanceof Expression.Step t
        && driver instanceof Expression.Step d
        && t.input().equals(d.input())
        && t.stops().stream()
            .map(Expression.Stop::at)
            .toList()
            .equals(d.stops().stream().map(Expression.Stop::at).toList())) {
      return index < 0 ? t.below() : t.stops().get(index).result();
    }
    return e;
  }
}
