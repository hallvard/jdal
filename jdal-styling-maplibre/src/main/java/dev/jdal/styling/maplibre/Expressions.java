package dev.jdal.styling.maplibre;

import dev.jdal.expr.EvalSettings;
import dev.jdal.expr.EvalSettings.CaseRule;
import dev.jdal.expr.EvalSettings.NullRule;
import dev.jdal.expr.EvalSettings.TypeRule;
import dev.jdal.expr.Expression;
import dev.jdal.expr.WhereFilter.Cmp;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * Expressions as MapLibre expressions. A condition is translated for being true or for being false
 * separately, since with missing values it may be neither.
 */
final class Expressions {

  /** MapLibre has no way to say it. */
  static final class Unsupported extends RuntimeException {
    private static final long serialVersionUID = 1;

    Unsupported(String message) {
      super(message);
    }
  }

  private enum Type {
    NUMBER,
    TEXT,
    UNKNOWN
  }

  private final EvalSettings settings;
  private final FeatureType type;
  private final Consumer<String> notes;

  Expressions(EvalSettings settings, FeatureType type, Consumer<String> notes) {
    this.settings = settings;
    this.type = type;
    this.notes = notes;
  }

  static List<Object> list(Object... parts) {
    return new ArrayList<>(Arrays.asList(parts));
  }

  /** The operator followed by each of the arguments (list() would nest them). */
  static List<Object> call(String operator, List<?> arguments) {
    List<Object> all = list((Object) operator);
    all.addAll(arguments);
    return all;
  }

  private static Object all(List<?> parts) {
    if (parts.contains(false)) return false;
    List<?> kept = parts.stream().filter(p -> !Boolean.TRUE.equals(p)).toList();
    return kept.isEmpty() ? true : kept.size() == 1 ? kept.getFirst() : call("all", kept);
  }

  private static Object any(List<?> parts) {
    if (parts.contains(true)) return true;
    List<?> kept = parts.stream().filter(p -> !Boolean.FALSE.equals(p)).toList();
    return kept.isEmpty() ? false : kept.size() == 1 ? kept.getFirst() : call("any", kept);
  }

  /** True in MapLibre exactly where {@code e} is true, or with {@code wanted} false, false. */
  Object condition(Expression e, boolean wanted) {
    return switch (e) {
      case Expression.And a -> {
        var parts = a.parts().stream().map(p -> condition(p, wanted)).toList();
        yield wanted ? all(parts) : any(parts);
      }
      case Expression.Or o -> {
        var parts = o.parts().stream().map(p -> condition(p, wanted)).toList();
        yield wanted ? any(parts) : all(parts);
      }
      case Expression.Not n -> condition(n.part(), !wanted);
      case Expression.Compare c ->
          compare(c.op(), c.left(), c.right(), c.strings(), wanted);
      case Expression.IsNull n -> list(wanted ? "==" : "!=", value(n.value(), null), null);
      case Expression.Between b -> {
        Object low = compare(Cmp.GE, b.value(), b.low(), b.strings(), wanted);
        Object high = compare(Cmp.LE, b.value(), b.high(), b.strings(), wanted);
        yield wanted ? all(List.of(low, high)) : any(List.of(low, high));
      }
      case Expression.In in -> {
        var parts =
            in.items().stream()
                .map(i -> compare(Cmp.EQ, in.value(), i, in.strings(), wanted))
                .toList();
        yield wanted ? any(parts) : all(parts);
      }
      case Expression.Like l -> like(l, wanted);
      case Expression.Literal l when l.value() instanceof Boolean b -> b == wanted;
      default ->
          throw new Unsupported("a condition of kind " + e.getClass().getSimpleName());
    };
  }

  private Type typeOf(Expression e) {
    if (e instanceof Expression.Property p && type != null) {
      var index = type.fieldIndex(p.name());
      if (index.isPresent()) {
        FieldType t = type.fields().get(index.getAsInt()).type();
        return switch (t) {
          case INTEGER, INTEGER64, REAL -> Type.NUMBER;
          default -> Type.TEXT;
        };
      }
    }
    if (e instanceof Expression.Literal l) {
      return l.value() instanceof Number
          ? Type.NUMBER
          : l.value() instanceof String ? Type.TEXT : Type.UNKNOWN;
    }
    return e instanceof Expression.Arithmetic ? Type.NUMBER : Type.UNKNOWN;
  }

  private static Double number(Expression e) {
    if (!(e instanceof Expression.Literal l)) return null;
    if (l.value() instanceof Number n) return n.doubleValue();
    try {
      return l.value() instanceof String s ? Double.valueOf(s.strip()) : null;
    } catch (NumberFormatException x) {
      return null;
    }
  }

  private static Cmp negation(Cmp op) {
    return switch (op) {
      case EQ -> Cmp.NE;
      case NE -> Cmp.EQ;
      case LT -> Cmp.GE;
      case GE -> Cmp.LT;
      case LE -> Cmp.GT;
      case GT -> Cmp.LE;
    };
  }

  private static String symbol(Cmp op) {
    return switch (op) {
      case EQ -> "==";
      case NE -> "!=";
      case LT -> "<";
      case LE -> "<=";
      case GT -> ">";
      case GE -> ">=";
    };
  }

  private Object compare(
      Cmp op, Expression left, Expression right, CaseRule strings, boolean wanted) {
    Type a = typeOf(left), b = typeOf(right);
    Object x = value(left, null), y = value(right, null);
    Boolean numeric = null;
    if (a == Type.NUMBER && b != Type.NUMBER && number(right) != null) {
      y = number(right);
      numeric = true;
    } else if (b == Type.NUMBER && a != Type.NUMBER && number(left) != null) {
      x = number(left);
      numeric = true;
    } else if (a == Type.NUMBER && b == Type.NUMBER) {
      numeric = true;
    } else if ((a == Type.NUMBER && b == Type.TEXT) || (a == Type.TEXT && b == Type.NUMBER)) {
      if (settings.mismatch() == TypeRule.NO_MATCH) return false;
      x = list("to-number", x);
      y = list("to-number", y);
      numeric = true;
    } else if (a == Type.UNKNOWN && number(right) != null) {
      notes.accept(
          "the type of "
              + left.properties()
              + " is unknown; compared with "
              + y
              + " as written in the style (give the feature type to avoid this)");
      if (op == Cmp.EQ || op == Cmp.NE) {
        x = list("to-string", x);
      } else {
        x = list("to-number", x);
        y = number(right);
        numeric = true;
      }
    }
    boolean ignoreCase =
        numeric == null
            && (strings != null ? strings : settings.strings()) != CaseRule.MATCH;
    if (ignoreCase) {
      x = list("downcase", list("to-string", x));
      y = list("downcase", list("to-string", y));
    }
    Cmp effective = wanted ? op : negation(op);
    Object test = list(symbol(effective), x, y);
    List<Object> present = new ArrayList<>();
    List<Object> absent = new ArrayList<>();
    for (Expression operand : List.of(left, right)) {
      if (operand instanceof Expression.Property p) {
        present.add(list("!=", list("get", p.name()), null));
        absent.add(list("==", list("get", p.name()), null));
      }
    }
    boolean ordering = op != Cmp.EQ && op != Cmp.NE;
    if (settings.nulls() == NullRule.VALUE) {
      if (!ordering) return test;
      // an ordering with a missing value is false
      List<Object> either = new ArrayList<>(absent);
      either.add(all(append(present, test)));
      return wanted ? all(append(present, test)) : any(either);
    }
    // equality with a value cannot hold for null, so needs no guard
    boolean converted = x instanceof List<?> l && "to-string".equals(l.getFirst());
    boolean literal = left instanceof Expression.Literal || right instanceof Expression.Literal;
    if (effective == Cmp.EQ && literal && !ignoreCase && !converted) {
      return test;
    }
    return all(append(present, test));
  }

  private static List<Object> append(List<Object> list, Object last) {
    List<Object> all = new ArrayList<>(list);
    all.add(last);
    return all;
  }

  private Object like(Expression.Like like, boolean wanted) {
    StringBuilder text = new StringBuilder();
    boolean before = false, after = false;
    String p = like.pattern();
    for (int i = 0; i < p.length(); i++) {
      char c = p.charAt(i);
      if (like.escape() != 0 && c == like.escape() && i + 1 < p.length()) {
        text.append(p.charAt(++i));
      } else if (c == '%' && i == 0) {
        before = true;
      } else if (c == '%' && i == p.length() - 1) {
        after = true;
      } else if (c == '%' || c == '_') {
        throw new Unsupported("the pattern " + p);
      } else {
        text.append(c);
      }
    }
    CaseRule rule = like.strings() != null ? like.strings() : settings.strings();
    Object subject = list("to-string", value(like.value(), null));
    String part = text.toString();
    if (rule == CaseRule.IGNORE) {
      subject = list("downcase", subject);
      part = part.toLowerCase(java.util.Locale.ROOT);
    }
    Object test;
    if (before && after) {
      test = list("in", part, subject);
    } else if (after) {
      test = list("==", list("slice", subject, 0, part.length()), part);
    } else if (before) {
      Object from = list("-", list("length", subject), part.length());
      test = list("==", list("slice", subject, from), part);
    } else {
      test = list("==", subject, part);
    }
    if (!wanted) test = list("!", test);
    if (!(like.value() instanceof Expression.Property property)) return test;
    Object present = list("!=", list("get", property.name()), null);
    if (settings.nulls() == NullRule.VALUE && !wanted) {
      return any(List.of(list("==", list("get", property.name()), null), test));
    }
    return all(List.of(present, test));
  }

  /**
   * @param fallback used where a branch has no result
   */
  Object value(Expression e, Object fallback) {
    return switch (e) {
      case Expression.Literal l -> l.value() == null ? fallback : l.value();
      case Expression.Property p -> list("get", p.name());
      case Expression.Variable v -> {
        if (v == Expression.Variable.ZOOM) yield list("zoom");
        throw new Unsupported("an expression of the scale denominator");
      }
      case Expression.Arithmetic a -> {
        String op =
            switch (a.op()) {
              case ADD -> "+";
              case SUBTRACT -> "-";
              case MULTIPLY -> "*";
              case DIVIDE -> "/";
              case MODULUS -> "%";
            };
        yield list(op, value(a.left(), 0), value(a.right(), 0));
      }
      case Expression.Concat c ->
          call("concat", c.parts().stream().map(p -> value(p, "")).toList());
      case Expression.Match m -> {
        List<Object> match = list("match", value(m.input(), ""));
        for (Expression.Branch b : m.branches()) {
          match.add(b.labels().size() == 1 ? b.labels().getFirst() : b.labels());
          match.add(value(b.result(), fallback));
        }
        match.add(value(m.otherwise(), fallback));
        yield match;
      }
      case Expression.Step s -> {
        List<Object> step = list("step", value(s.input(), 0), value(s.below(), fallback));
        for (Expression.Stop stop : s.stops()) {
          step.add(stop.at());
          step.add(value(stop.result(), fallback));
        }
        yield step;
      }
      case Expression.Interpolate i -> {
        Object curve = i.base() == 1 ? list("linear") : list("exponential", i.base());
        List<Object> ramp = list("interpolate", curve, value(i.input(), 0));
        for (Expression.Stop stop : i.stops()) {
          ramp.add(stop.at());
          ramp.add(value(stop.result(), fallback));
        }
        yield ramp;
      }
      case Expression.Choose c -> {
        List<Object> choice = list((Object) "case");
        for (Expression.When w : c.branches()) {
          choice.add(condition(w.condition(), true));
          choice.add(value(w.result(), fallback));
        }
        choice.add(value(c.otherwise(), fallback));
        yield choice;
      }
      default -> condition(e, true);
    };
  }
}
