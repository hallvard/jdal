package dev.jdal.expr;

import dev.jdal.expr.EvalSettings.CaseRule;
import dev.jdal.expr.WhereFilter.Cmp;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * An expression over a feature, built from code (for instance by a style reader) and evaluated with
 * {@link ExpressionEvaluator}. Unlike {@link WhereFilter}, which is a reduced view of a parsed
 * WHERE clause for translation to query languages, it is complete.
 *
 * <p>Where a node has a {@code strings} component, null means the rule of the {@link EvalSettings}.
 */
public sealed interface Expression {

  /** A String, Long, Integer, Double, Boolean or null. */
  record Literal(Object value) implements Expression {
    public Literal {
      if (!(value == null
          || value instanceof String
          || value instanceof Long
          || value instanceof Integer
          || value instanceof Double
          || value instanceof Boolean)) {
        throw new IllegalArgumentException("Not a literal: " + value.getClass().getName());
      }
    }
  }

  record Property(String name) implements Expression {}

  record Compare(Cmp op, Expression left, Expression right, CaseRule strings)
      implements Expression {}

  record And(List<Expression> parts) implements Expression {}

  record Or(List<Expression> parts) implements Expression {}

  record Not(Expression part) implements Expression {}

  record IsNull(Expression value) implements Expression {}

  record In(Expression value, List<Expression> items, CaseRule strings) implements Expression {}

  record Between(Expression value, Expression low, Expression high, CaseRule strings)
      implements Expression {}

  /** {@code pattern} uses {@code %} and {@code _}; {@code escape} is 0 for none. */
  record Like(Expression value, String pattern, char escape, CaseRule strings)
      implements Expression {}

  enum ArithmeticOp {
    ADD,
    SUBTRACT,
    MULTIPLY,
    DIVIDE,
    MODULUS
  }

  record Arithmetic(ArithmeticOp op, Expression left, Expression right) implements Expression {}

  /** The parts as text, one after the other; missing values are empty. */
  record Concat(List<Expression> parts) implements Expression {}

  // ------------------------------------------------------------------ for styling

  /** The result of the branch with a label equal to the input. */
  record Match(Expression input, List<Branch> branches, Expression otherwise)
      implements Expression {}

  record Branch(List<Object> labels, Expression result) {}

  /** {@code below} under the first stop, else the result of the last stop at or under the input. */
  record Step(Expression input, Expression below, List<Stop> stops) implements Expression {}

  /**
   * Interpolation between stops, of numbers or {@code #rrggbb} colours; constant outside them.
   *
   * @param base 1 for linear, otherwise the base of an exponential curve
   */
  record Interpolate(Expression input, double base, List<Stop> stops) implements Expression {}

  /** Stops are in increasing order of {@code at}. */
  record Stop(double at, Expression result) {}

  /** The result of the first branch whose condition holds. */
  record Choose(List<When> branches, Expression otherwise) implements Expression {}

  record When(Expression condition, Expression result) {}

  /** A value of the context of drawing rather than of the feature. */
  enum Variable implements Expression {
    SCALE_DENOMINATOR,
    ZOOM
  }

  // ------------------------------------------------------------------ construction

  static Expression literal(Object value) {
    return new Literal(value);
  }

  static Expression property(String name) {
    return new Property(name);
  }

  static Expression compare(Cmp op, Expression left, Expression right) {
    return new Compare(op, left, right, null);
  }

  static Expression and(Expression... parts) {
    return new And(Arrays.asList(parts));
  }

  static Expression or(Expression... parts) {
    return new Or(Arrays.asList(parts));
  }

  static Expression not(Expression part) {
    return new Not(part);
  }

  // ------------------------------------------------------------------ inspection

  /** The expressions this one is made of. */
  default List<Expression> children() {
    return switch (this) {
      case Literal l -> List.of();
      case Property p -> List.of();
      case Variable v -> List.of();
      case Compare c -> List.of(c.left(), c.right());
      case And a -> a.parts();
      case Or o -> o.parts();
      case Not n -> List.of(n.part());
      case IsNull n -> List.of(n.value());
      case In i -> Stream.concat(Stream.of(i.value()), i.items().stream()).toList();
      case Between b -> List.of(b.value(), b.low(), b.high());
      case Like l -> List.of(l.value());
      case Arithmetic a -> List.of(a.left(), a.right());
      case Concat c -> c.parts();
      case Match m ->
          Stream.concat(
                  Stream.of(m.input(), m.otherwise()), m.branches().stream().map(Branch::result))
              .toList();
      case Step s ->
          Stream.concat(Stream.of(s.input(), s.below()), s.stops().stream().map(Stop::result))
              .toList();
      case Interpolate i ->
          Stream.concat(Stream.of(i.input()), i.stops().stream().map(Stop::result)).toList();
      case Choose c ->
          Stream.concat(
                  c.branches().stream().flatMap(w -> Stream.of(w.condition(), w.result())),
                  Stream.of(c.otherwise()))
              .toList();
    };
  }

  /** The names of the properties used, in order of appearance. */
  default Set<String> properties() {
    Set<String> names = new LinkedHashSet<>();
    if (this instanceof Property p) names.add(p.name());
    for (Expression e : children()) names.addAll(e.properties());
    return names;
  }
}
