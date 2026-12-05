package dev.jdal.styling.maplibre;

import dev.jdal.expr.EvalSettings.CaseRule;
import dev.jdal.expr.Expression;
import dev.jdal.expr.WhereFilter.Cmp;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonBoolean;
import dev.jdal.json.JsonNull;
import dev.jdal.json.JsonNumber;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import dev.jdal.json.JsonValue;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/** MapLibre expressions, filters and the older "functions" with stops, as {@link Expression}s. */
final class ExpressionReader {

  /** jdal has no way to say it. */
  static final class Unsupported extends RuntimeException {
    private static final long serialVersionUID = 1;

    Unsupported(String message) {
      super(message);
    }
  }

  private static final Expression TRUE = Expression.literal(true);

  private final Consumer<String> notes;

  ExpressionReader(Consumer<String> notes) {
    this.notes = notes;
  }

  /** Null for a filter that lets everything through. */
  Expression filter(JsonValue json) {
    if (json.isNull()) return null;
    Expression e = isLegacy(json) ? legacy((JsonArray) json) : read(json);
    return e.equals(TRUE) ? null : e;
  }

  Expression read(JsonValue json) {
    return switch (json) {
      case JsonString s -> Expression.literal(s.value());
      case JsonBoolean b -> Expression.literal(b.value());
      case JsonNumber n -> Expression.literal(n.toNumber());
      case JsonNull n -> Expression.literal(null);
      case JsonArray a -> operation(a);
      case JsonObject o -> function(o);
    };
  }

  private Expression operation(JsonArray a) {
    if (a.size() == 0 || !(a.get(0) instanceof JsonString first)) {
      throw new Unsupported("a list where a value is expected");
    }
    String op = first.value();
    int n = a.size() - 1;
    return switch (op) {
      case "literal" -> {
        if (a.path(1) instanceof JsonArray || a.path(1) instanceof JsonObject) {
          throw new Unsupported("a list or object value");
        }
        yield read(a.path(1));
      }
      case "get" -> {
        if (n != 1) throw new Unsupported("get from an object");
        yield Expression.property(text(a.get(1)));
      }
      case "has" -> Expression.not(new Expression.IsNull(Expression.property(text(a.path(1)))));
      case "!has" -> new Expression.IsNull(Expression.property(text(a.path(1))));
      case "zoom" -> Expression.Variable.ZOOM;
      case "==" -> compare(Cmp.EQ, a);
      case "!=" -> compare(Cmp.NE, a);
      case "<" -> compare(Cmp.LT, a);
      case "<=" -> compare(Cmp.LE, a);
      case ">" -> compare(Cmp.GT, a);
      case ">=" -> compare(Cmp.GE, a);
      case "!" -> Expression.not(negatable(a.path(1)));
      case "all" -> all(rest(a, 1).stream().map(this::read).toList());
      case "any" -> new Expression.Or(rest(a, 1).stream().map(this::read).toList());
      case "none" ->
          Expression.not(
              new Expression.Or(rest(a, 1).stream().map(this::negatable).toList()));
      case "in" -> in(a);
      case "match" -> match(a);
      case "case" -> {
        List<Expression.When> branches = new ArrayList<>();
        for (int i = 1; i + 1 < a.size(); i += 2) {
          branches.add(new Expression.When(read(a.get(i)), read(a.get(i + 1))));
        }
        yield new Expression.Choose(branches, read(a.path(n)));
      }
      case "coalesce" -> {
        List<Expression.When> branches = new ArrayList<>();
        for (int i = 1; i < n; i++) {
          Expression e = read(a.get(i));
          branches.add(new Expression.When(Expression.not(new Expression.IsNull(e)), e));
        }
        Expression last = read(a.path(n));
        yield branches.isEmpty() ? last : new Expression.Choose(branches, last);
      }
      case "step" -> new Expression.Step(read(a.path(1)), read(a.path(2)), stops(a, 3));
      case "interpolate" -> interpolate(a);
      case "+" -> fold(Expression.ArithmeticOp.ADD, a);
      case "*" -> fold(Expression.ArithmeticOp.MULTIPLY, a);
      case "-" ->
          n == 1
              ? new Expression.Arithmetic(
                  Expression.ArithmeticOp.SUBTRACT, Expression.literal(0), read(a.get(1)))
              : fold(Expression.ArithmeticOp.SUBTRACT, a);
      case "/" -> fold(Expression.ArithmeticOp.DIVIDE, a);
      case "%" -> fold(Expression.ArithmeticOp.MODULUS, a);
      case "concat" -> new Expression.Concat(rest(a, 1).stream().map(this::read).toList());
      case "format" -> {
        List<Expression> parts = new ArrayList<>();
        for (int i = 1; i < a.size(); i++) {
          if (!(a.get(i) instanceof JsonObject)) parts.add(read(a.get(i)));
        }
        notes.accept("the formatting of parts of a label is left out");
        yield new Expression.Concat(parts);
      }
      // jdal converts where it needs to
      case "to-string", "to-number", "to-boolean", "string", "number", "boolean", "image" ->
          read(a.path(1));
      default -> throw new Unsupported("the operator \"" + op + "\"");
    };
  }

  private static String text(JsonValue v) {
    if (v instanceof JsonString s) return s.value();
    throw new Unsupported("a name that is not a text");
  }

  private static List<JsonValue> rest(JsonArray a, int from) {
    return a.elements().subList(from, a.size());
  }

  private static boolean mentionsGeometry(JsonValue v) {
    if (v instanceof JsonString s) {
      return s.value().equals("geometry-type") || s.value().equals("$type");
    }
    return v instanceof JsonArray a
        && a.elements().stream().anyMatch(ExpressionReader::mentionsGeometry);
  }

  /** A condition about to be negated; conditions on the geometry type are taken as true. */
  private Expression negatable(JsonValue v) {
    if (mentionsGeometry(v)) throw new Unsupported("a negated condition on the geometry type");
    return read(v);
  }

  private Expression geometryType() {
    notes.accept("a condition on the geometry type is taken to hold");
    return TRUE;
  }

  private static Expression all(List<Expression> parts) {
    List<Expression> kept = parts.stream().filter(p -> !p.equals(TRUE)).toList();
    return kept.isEmpty() ? TRUE : kept.size() == 1 ? kept.getFirst() : new Expression.And(kept);
  }

  /** The argument of downcase (and of to-string within it), or null if it is none. */
  private static JsonValue downcased(JsonValue v) {
    if (!(v instanceof JsonArray a && a.size() == 2 && "downcase".equals(a.path(0).asString(null)))) {
      return null;
    }
    JsonValue inner = a.get(1);
    return inner instanceof JsonArray t && t.size() == 2 && "to-string".equals(t.path(0).asString(null))
        ? t.get(1)
        : inner;
  }

  private Expression compare(Cmp op, JsonArray a) {
    if (a.size() != 3) throw new Unsupported("a comparison with a collator");
    JsonValue left = a.get(1), right = a.get(2);
    if (mentionsGeometry(a)) {
      if (op != Cmp.EQ) throw new Unsupported("a condition on the geometry type");
      return geometryType();
    }
    if ((left.isNull() || right.isNull()) && (op == Cmp.EQ || op == Cmp.NE)) {
      Expression missing = new Expression.IsNull(read(left.isNull() ? right : left));
      return op == Cmp.EQ ? missing : Expression.not(missing);
    }
    JsonValue x = downcased(left), y = downcased(right);
    if (x == null && y == null) return Expression.compare(op, read(left), read(right));
    // without regard to case, if the other side is also lower case
    for (JsonValue other : List.of(x == null ? left : JsonNull.INSTANCE, y == null ? right : JsonNull.INSTANCE)) {
      if (!other.isNull()
          && !(other instanceof JsonString s && s.value().equals(s.value().toLowerCase(Locale.ROOT)))) {
        throw new Unsupported("a comparison with only one side in lower case");
      }
    }
    return new Expression.Compare(
        op, read(x == null ? left : x), read(y == null ? right : y), CaseRule.IGNORE);
  }

  private Expression in(JsonArray a) {
    if (mentionsGeometry(a)) return geometryType();
    JsonValue needle = a.path(1), haystack = a.path(2);
    if (haystack instanceof JsonArray l
        && "literal".equals(l.path(0).asString(null))
        && l.path(1) instanceof JsonArray items) {
      return new Expression.In(read(needle), items.elements().stream().map(this::read).toList(), null);
    }
    if (needle instanceof JsonString part && !part.value().isEmpty()) {
      String pattern = part.value().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
      return new Expression.Like(read(haystack), "%" + pattern + "%", '\\', null);
    }
    throw new Unsupported("\"in\" with a computed list");
  }

  private static Object label(JsonValue v) {
    return switch (v) {
      case JsonString s -> s.value();
      case JsonNumber n -> n.toNumber();
      case JsonBoolean b -> b.value();
      default -> throw new Unsupported("a match label that is not a text or number");
    };
  }

  private Expression match(JsonArray a) {
    if (a.size() < 3) throw new Unsupported("a match without an otherwise value");
    if (mentionsGeometry(a.get(1))) return geometryType();
    Expression input = read(a.get(1));
    List<Expression.Branch> branches = new ArrayList<>();
    for (int i = 2; i + 1 < a.size(); i += 2) {
      List<Object> labels =
          a.get(i) instanceof JsonArray l
              ? l.elements().stream().map(ExpressionReader::label).toList()
              : List.of(label(a.get(i)));
      branches.add(new Expression.Branch(labels, read(a.get(i + 1))));
    }
    Expression otherwise = read(a.get(a.size() - 1));
    // a match giving true or false is a test of membership
    if (otherwise instanceof Expression.Literal o && o.value() instanceof Boolean no
        && branches.stream().allMatch(b -> b.result().equals(Expression.literal(!no)))) {
      Expression in =
          new Expression.In(
              input,
              branches.stream().flatMap(b -> b.labels().stream()).map(Expression::literal).toList(),
              null);
      return no ? Expression.not(in) : in;
    }
    return new Expression.Match(input, branches, otherwise);
  }

  private List<Expression.Stop> stops(JsonArray a, int from) {
    List<Expression.Stop> stops = new ArrayList<>();
    for (int i = from; i + 1 < a.size(); i += 2) {
      if (!(a.get(i) instanceof JsonNumber at)) throw new Unsupported("a stop that is no number");
      stops.add(new Expression.Stop(at.doubleValue(), read(a.get(i + 1))));
    }
    return stops;
  }

  private Expression interpolate(JsonArray a) {
    JsonValue curve = a.path(1);
    String kind = curve.path(0).asString("");
    double base;
    if (kind.equals("linear")) {
      base = 1;
    } else if (kind.equals("exponential") && curve.path(1) instanceof JsonNumber b) {
      base = b.doubleValue();
    } else {
      throw new Unsupported("interpolation of kind \"" + kind + "\"");
    }
    return new Expression.Interpolate(read(a.path(2)), base, stops(a, 3));
  }

  private Expression fold(Expression.ArithmeticOp op, JsonArray a) {
    if (a.size() < 3) throw new Unsupported("arithmetic with one operand");
    Expression result = read(a.get(1));
    for (int i = 2; i < a.size(); i++) {
      result = new Expression.Arithmetic(op, result, read(a.get(i)));
    }
    return result;
  }

  /** The older way of saying how a value depends on the zoom level or a property. */
  private Expression function(JsonObject o) {
    String property = o.path("property").asString(null);
    String type = o.path("type").asString(null);
    if ("identity".equals(type) && property != null) return Expression.property(property);
    if (!(o.path("stops") instanceof JsonArray stops) || stops.size() == 0) {
      throw new Unsupported("an object where a value is expected");
    }
    Expression input = property == null ? Expression.Variable.ZOOM : Expression.property(property);
    Expression fallback = o.has("default") ? read(o.path("default")) : null;
    if ("categorical".equals(type)) {
      List<Expression.Branch> branches = new ArrayList<>();
      for (JsonValue stop : stops) {
        branches.add(new Expression.Branch(List.of(label(stop.path(0))), read(stop.path(1))));
      }
      return new Expression.Match(
          input, branches, fallback != null ? fallback : Expression.literal(null));
    }
    List<Expression.Stop> list = new ArrayList<>();
    for (JsonValue stop : stops) {
      if (!(stop.path(0) instanceof JsonNumber at)) {
        throw new Unsupported("a function of both zoom and property");
      }
      list.add(new Expression.Stop(at.doubleValue(), read(stop.path(1))));
    }
    JsonValue first = stops.get(0).path(1);
    boolean blends =
        first instanceof JsonNumber
            || first instanceof JsonString s && Colors.parse(s.value()) != null;
    if (type == null && blends || "exponential".equals(type)) {
      double base = o.path("base") instanceof JsonNumber b ? b.doubleValue() : 1;
      return new Expression.Interpolate(input, base, list);
    }
    return new Expression.Step(input, list.getFirst().result(), list);
  }

  // ------------------------------------------------------------------ the older filters

  /** As the style specification tells them apart. */
  private static boolean isLegacy(JsonValue v) {
    if (!(v instanceof JsonArray a) || a.size() == 0) return false;
    return switch (a.path(0).asString("")) {
      case "has" -> a.size() == 2 && a.path(1).asString("").startsWith("$");
      case "in" -> a.size() >= 3 && a.get(1) instanceof JsonString && !(a.get(2) instanceof JsonArray);
      case "!in", "!has", "none" -> true;
      case "==", "!=", "<", "<=", ">", ">=" ->
          a.size() == 3 && a.get(1) instanceof JsonString && !(a.get(2) instanceof JsonArray);
      case "all", "any" ->
          a.elements().stream().skip(1).anyMatch(ExpressionReader::isLegacy);
      default -> false;
    };
  }

  private Expression legacy(JsonArray a) {
    String op = a.path(0).asString("");
    UnaryOperator<JsonValue> key =
        name -> {
          if (text(name).equals("$id")) throw new Unsupported("a filter on the feature id");
          return name;
        };
    return switch (op) {
      case "all", "any", "none" -> {
        List<Expression> parts = new ArrayList<>();
        for (JsonValue v : rest(a, 1)) {
          if (op.equals("none") && mentionsGeometry(v)) {
            throw new Unsupported("a negated condition on the geometry type");
          }
          parts.add(isLegacy(v) ? legacy((JsonArray) v) : read(v));
        }
        yield switch (op) {
          case "all" -> all(parts);
          case "any" -> new Expression.Or(parts);
          default -> Expression.not(new Expression.Or(parts));
        };
      }
      default -> {
        if (mentionsGeometry(a.path(1))) {
          if (!op.equals("==") && !op.equals("in")) {
            throw new Unsupported("a condition on the geometry type");
          }
          yield geometryType();
        }
        Expression property = Expression.property(text(key.apply(a.path(1))));
        List<Expression> values = rest(a, 2).stream().map(this::read).toList();
        yield switch (op) {
          case "has" -> Expression.not(new Expression.IsNull(property));
          case "!has" -> new Expression.IsNull(property);
          case "in" -> new Expression.In(property, values, null);
          case "!in" -> Expression.not(new Expression.In(property, values, null));
          default ->
              Expression.compare(
                  switch (op) {
                    case "==" -> Cmp.EQ;
                    case "!=" -> Cmp.NE;
                    case "<" -> Cmp.LT;
                    case "<=" -> Cmp.LE;
                    case ">" -> Cmp.GT;
                    default -> Cmp.GE;
                  },
                  property,
                  values.getFirst());
        };
      }
    };
  }
}
