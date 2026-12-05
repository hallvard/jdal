package dev.jdal.expr;

import dev.jdal.core.JdalException;
import dev.jdal.expr.EvalSettings.CaseRule;
import dev.jdal.expr.EvalSettings.FieldRule;
import dev.jdal.expr.EvalSettings.NullRule;
import dev.jdal.expr.EvalSettings.TypeRule;
import dev.jdal.expr.Expression.*;
import dev.jdal.expr.WhereFilter.Cmp;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldValues;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * An {@link Expression} bound to a feature type. Comparisons and arithmetic on properties and
 * literals are typed by the {@link Binder} and computed by {@link Eval}, as in attribute filters;
 * the {@link EvalSettings} apply where a style language differs from that.
 */
public final class ExpressionEvaluator {

  private interface Node {
    Val eval(Feature f, EvalContext context);
  }

  private static final Val UNKNOWN = new Val(SqlType.BOOLEAN, 0, 0, null, null, true);
  private static final Val NULL = Val.string(null);

  private final Node root;

  private ExpressionEvaluator(Node root) {
    this.root = root;
  }

  /**
   * Binds the expression to {@code type}.
   *
   * @param problems told of each missing field and type mismatch the settings let pass
   * @throws JdalException for those the settings do not let pass
   */
  public static ExpressionEvaluator compile(
      Expression expression,
      FeatureType type,
      EvalSettings settings,
      Consumer<String> problems) {
    return new ExpressionEvaluator(new Compiler(type, settings, problems).node(expression));
  }

  public static ExpressionEvaluator compile(
      Expression expression, FeatureType type, EvalSettings settings) {
    return compile(expression, type, settings, message -> {});
  }

  /** Whether the expression holds; unknown does not. */
  public boolean isTrue(Feature feature, EvalContext context) {
    return truth(root.eval(feature, context));
  }

  public boolean isTrue(Feature feature) {
    return isTrue(feature, EvalContext.NONE);
  }

  /** A String, Long, Double, Boolean or null. */
  public Object value(Feature feature, EvalContext context) {
    Val v = root.eval(feature, context);
    if (v.isNull()) return null;
    if (v.type() == SqlType.BOOLEAN) return v.i() != 0;
    if (v.type().isInteger()) return v.i();
    if (v.type() == SqlType.FLOAT) return v.f();
    return v.s();
  }

  private static boolean truth(Val v) {
    return !v.isNull() && Eval.isTrue(v);
  }

  private static final class Compiler {
    private final FeatureType type;
    private final EvalSettings settings;
    private final Consumer<String> problems;
    private final FieldList fields;

    Compiler(FeatureType type, EvalSettings settings, Consumer<String> problems) {
      this.type = type;
      this.settings = settings;
      this.problems = problems;
      this.fields = FieldList.forFilter(type);
    }

    Node node(Expression e) {
      return switch (e) {
        case Literal l -> constant(value(l.value()));
        case Property p -> property(p.name());
        case Variable v -> variable(v);
        case Compare c ->
            comparison(sqlOp(c.op()), List.of(c.left(), c.right()), c.strings(), (char) 0);
        case In i -> {
          List<Expression> args = new ArrayList<>();
          args.add(i.value());
          args.addAll(i.items());
          yield comparison(SqlOp.IN, args, i.strings(), (char) 0);
        }
        case Between b ->
            comparison(
                SqlOp.BETWEEN, List.of(b.value(), b.low(), b.high()), b.strings(), (char) 0);
        case Like l -> like(l);
        case IsNull n -> {
          Node v = node(n.value());
          yield (f, c) -> Val.bool(v.eval(f, c).isNull());
        }
        case And a -> logical(SqlOp.AND, a.parts());
        case Or o -> logical(SqlOp.OR, o.parts());
        case Not n -> logical(SqlOp.NOT, List.of(n.part()));
        case Arithmetic a -> arithmetic(a);
        case Concat c -> concat(c);
        case Match m -> match(m);
        case Step s -> step(s);
        case Interpolate i -> interpolate(i);
        case Choose c -> choose(c);
      };
    }

    private static Node constant(Val v) {
      return (f, c) -> v;
    }

    private static Val value(Object o) {
      return switch (o) {
        case null -> NULL;
        case Boolean b -> Val.bool(b);
        case Integer i -> Val.integer(i);
        case Long l -> Val.integer(l);
        case Double d -> Val.real(d);
        default -> Val.string(o.toString());
      };
    }

    private Node property(String name) {
      int index = fields.identify(null, name);
      if (index < 0) {
        String message = "\"" + name + "\" not recognised as an available field.";
        if (settings.missingField() == FieldRule.ERROR) throw new JdalException(message);
        problems.accept(message);
        return constant(NULL);
      }
      FieldList.Entry entry = fields.entries.get(index);
      Bound.BColumn column = new Bound.BColumn(0, entry.ref(), entry.type(), entry.name());
      return (f, c) -> Values.fetch(f, type, column);
    }

    private static Node variable(Variable v) {
      return (f, c) -> {
        double d = v == Variable.ZOOM ? c.zoom() : c.scaleDenominator();
        return Double.isNaN(d) ? NULL : Val.real(d);
      };
    }

    private static SqlOp sqlOp(Cmp op) {
      return switch (op) {
        case EQ -> SqlOp.EQ;
        case NE -> SqlOp.NE;
        case LT -> SqlOp.LT;
        case LE -> SqlOp.LE;
        case GT -> SqlOp.GT;
        case GE -> SqlOp.GE;
      };
    }

    /** The syntax tree the WHERE parser would build, or null if it has none for {@code e}. */
    private Ast.Expr syntax(Expression e) {
      switch (e) {
        case Literal l -> {
          return new Ast.Const(value(l.value()), null);
        }
        case Property p -> {
          return fields.identify(null, p.name()) < 0 ? null : new Ast.Col(null, p.name());
        }
        case Arithmetic a -> {
          Ast.Expr left = syntax(a.left()), right = syntax(a.right());
          if (left == null || right == null) return null;
          return new Ast.Op(SqlOp.valueOf(a.op().name()), List.of(left, right));
        }
        default -> {
          return null;
        }
      }
    }

    /** The operands as the binder types them, or null if it has no say; throws on mismatch. */
    private List<Bound> bind(SqlOp op, List<Expression> args) {
      List<Ast.Expr> syntax = new ArrayList<>();
      for (Expression a : args) {
        Ast.Expr s = syntax(a);
        if (s == null) return null;
        syntax.add(s);
      }
      Bound bound = new Binder(fields, false, false).bind(new Ast.Op(op, syntax));
      return ((Bound.BOp) bound).args();
    }

    private List<Node> operands(List<Bound> bound) {
      List<Node> nodes = new ArrayList<>();
      for (Bound b : bound) {
        nodes.add((f, c) -> Eval.eval(b, column -> Values.fetch(f, type, column)));
      }
      return nodes;
    }

    private List<Node> nodes(List<Expression> expressions) {
      return expressions.stream().map(this::node).toList();
    }

    private Node comparison(SqlOp op, List<Expression> args, CaseRule strings, char escape) {
      List<Node> operands = null;
      try {
        List<Bound> bound = bind(op, args);
        if (bound != null) operands = operands(bound);
      } catch (JdalException e) {
        if (settings.mismatch() == TypeRule.ERROR) throw e;
        problems.accept(e.getMessage() + " (" + String.join(", ", names(args)) + ")");
        if (settings.mismatch() == TypeRule.NO_MATCH) return constant(UNKNOWN);
      }
      boolean typed = operands != null;
      List<Node> nodes = typed ? operands : nodes(args);
      CaseRule rule = strings != null ? strings : settings.strings();
      return (f, c) -> {
        Val[] v = new Val[nodes.size()];
        for (int i = 0; i < v.length; i++) v[i] = nodes.get(i).eval(f, c);
        return compare(op, v, rule, typed, escape);
      };
    }

    private static List<String> names(List<Expression> args) {
      return args.stream().flatMap(a -> a.properties().stream()).toList();
    }

    private Val compare(SqlOp op, Val[] v, CaseRule rule, boolean typed, char escape) {
      boolean anyNull = false;
      for (Val x : v) anyNull |= x.isNull();
      if (anyNull && settings.nulls() == NullRule.VALUE) {
        return switch (op) {
          case EQ -> Val.bool(v[0].isNull() && v[1].isNull());
          case NE -> Val.bool(!(v[0].isNull() && v[1].isNull()));
          case IN -> {
            boolean found = false;
            for (int i = 1; i < v.length; i++) {
              found |=
                  v[0].isNull()
                      ? v[i].isNull()
                      : !v[i].isNull()
                          && holds(compare(SqlOp.EQ, new Val[] {v[0], v[i]}, rule, typed, escape));
            }
            yield Val.bool(found);
          }
          default -> Val.bool(false);
        };
      }
      // the engine knows how unknown results come about
      if (anyNull && typed) return Eval.apply(op, SqlType.BOOLEAN, v);
      if (anyNull) return UNKNOWN;
      // dates and times are not text here: they keep the engine's comparison
      boolean text = v[0].type() == SqlType.STRING && v[1].type() == SqlType.STRING;
      if (op == SqlOp.LIKE) {
        boolean ignore = rule == CaseRule.IGNORE;
        if (rule == CaseRule.OGR_SQL) {
          return Eval.apply(SqlOp.LIKE, SqlType.BOOLEAN, v);
        }
        return Val.bool(Text.like(text(v[0]), text(v[1]), escape, ignore));
      }
      if (typed && !(text && rule == CaseRule.MATCH)) return Eval.apply(op, SqlType.BOOLEAN, v);
      if (op == SqlOp.IN) {
        for (int i = 1; i < v.length; i++) {
          Integer c = order(v[0], v[i], rule);
          if (c != null && c == 0) return Val.bool(true);
        }
        return Val.bool(false);
      }
      Integer first = order(v[0], v[1], rule);
      if (first == null) return UNKNOWN;
      if (op == SqlOp.BETWEEN) {
        Integer second = order(v[0], v[2], rule);
        return second == null ? UNKNOWN : Val.bool(first >= 0 && second <= 0);
      }
      return Val.bool(
          switch (op) {
            case EQ -> first == 0;
            case NE -> first != 0;
            case LT -> first < 0;
            case LE -> first <= 0;
            case GT -> first > 0;
            case GE -> first >= 0;
            default -> throw new IllegalStateException(op.toString());
          });
    }

    private static boolean holds(Val v) {
      return truth(v);
    }

    private static boolean isText(Val v) {
      return !v.type().isInteger() && v.type() != SqlType.FLOAT && v.type() != SqlType.BOOLEAN;
    }

    /** The sign of a - b, or null if they cannot be compared. */
    private Integer order(Val a, Val b, CaseRule rule) {
      if (isText(a) && isText(b)) {
        return Integer.signum(
            rule == CaseRule.MATCH
                ? text(a).compareTo(text(b))
                : Text.compareIgnoreCase(text(a), text(b)));
      }
      if (isText(a) != isText(b) && settings.mismatch() != TypeRule.CONVERT) return null;
      Double x = number(a), y = number(b);
      return x == null || y == null ? null : Double.compare(x, y);
    }

    private static String text(Val v) {
      if (v.isNull()) return "";
      if (v.type().isInteger() || v.type() == SqlType.BOOLEAN) return Long.toString(v.i());
      if (v.type() == SqlType.FLOAT) {
        double d = v.f();
        return d == Math.rint(d) && Math.abs(d) < 1e15
            ? Long.toString((long) d)
            : Double.toString(d);
      }
      return v.s();
    }

    private static Double number(Val v) {
      if (v.isNull()) return null;
      return isText(v) ? CNum.parseWhole(v.s()) : Double.valueOf(v.asDouble());
    }

    private Node like(Like l) {
      List<Expression> args = new ArrayList<>(List.of(l.value(), new Literal(l.pattern())));
      if (l.escape() != 0) args.add(new Literal(String.valueOf(l.escape())));
      return comparison(SqlOp.LIKE, args, l.strings(), l.escape());
    }

    private Node logical(SqlOp op, List<Expression> parts) {
      if (parts.isEmpty()) return constant(Val.bool(op == SqlOp.AND));
      List<Node> nodes = nodes(parts);
      if (nodes.size() == 1 && op != SqlOp.NOT) return nodes.getFirst();
      return (f, c) -> {
        Val[] v = new Val[nodes.size()];
        for (int i = 0; i < v.length; i++) {
          Val x = nodes.get(i).eval(f, c);
          v[i] = x.type() == SqlType.BOOLEAN ? x : x.isNull() ? UNKNOWN : Val.bool(truth(x));
        }
        return Eval.apply(op, SqlType.BOOLEAN, v);
      };
    }

    private Node arithmetic(Arithmetic a) {
      SqlOp op = SqlOp.valueOf(a.op().name());
      try {
        Ast.Expr syntax = syntax(a);
        if (syntax != null) {
          Bound bound = new Binder(fields, false, false).bind(syntax);
          return (f, c) -> Eval.eval(bound, column -> Values.fetch(f, type, column));
        }
      } catch (JdalException e) {
        if (settings.mismatch() == TypeRule.ERROR) throw e;
        problems.accept(e.getMessage() + " (" + String.join(", ", a.properties()) + ")");
        if (settings.mismatch() == TypeRule.NO_MATCH) return constant(NULL);
      }
      Node left = node(a.left()), right = node(a.right());
      return (f, c) -> {
        Double x = number(left.eval(f, c)), y = number(right.eval(f, c));
        if (x == null || y == null) return NULL;
        return Val.real(
            switch (op) {
              case ADD -> x + y;
              case SUBTRACT -> x - y;
              case MULTIPLY -> x * y;
              case DIVIDE -> x / y;
              default -> x % y;
            });
      };
    }

    private Node concat(Concat concat) {
      List<Node> parts = new ArrayList<>();
      for (Expression e : concat.parts()) {
        // a field is written as the format writes it, not as the engine holds it
        if (e instanceof Property p && type.fieldIndex(p.name()).isPresent()) {
          int i = type.fieldIndex(p.name()).getAsInt();
          parts.add(
              (f, c) ->
                  f.get(i) == null
                      ? NULL
                      : Val.string(FieldValues.format(type.fields().get(i), f.get(i))));
        } else {
          parts.add(node(e));
        }
      }
      return (f, c) -> {
        StringBuilder text = new StringBuilder();
        for (Node part : parts) text.append(text(part.eval(f, c)));
        return Val.string(text.toString());
      };
    }

    private Node match(Match m) {
      Node input = node(m.input()), otherwise = node(m.otherwise());
      List<List<Val>> labels =
          m.branches().stream()
              .map(b -> b.labels().stream().map(Compiler::value).toList())
              .toList();
      List<Node> results = m.branches().stream().map(b -> node(b.result())).toList();
      CaseRule rule = settings.strings();
      return (f, c) -> {
        Val v = input.eval(f, c);
        if (!v.isNull()) {
          for (int i = 0; i < labels.size(); i++) {
            for (Val label : labels.get(i)) {
              Integer order = order(v, label, rule);
              if (order != null && order == 0) return results.get(i).eval(f, c);
            }
          }
        }
        return otherwise.eval(f, c);
      };
    }

    private Node step(Step s) {
      Node input = node(s.input()), below = node(s.below());
      List<Node> results = s.stops().stream().map(x -> node(x.result())).toList();
      return (f, c) -> {
        Double v = number(input.eval(f, c));
        Node result = below;
        for (int i = 0; v != null && i < results.size() && v >= s.stops().get(i).at(); i++) {
          result = results.get(i);
        }
        return result.eval(f, c);
      };
    }

    private Node interpolate(Interpolate in) {
      Node input = node(in.input());
      List<Node> results = in.stops().stream().map(x -> node(x.result())).toList();
      return (f, c) -> {
        Double v = number(input.eval(f, c));
        if (v == null || results.isEmpty()) return NULL;
        int i = 0;
        while (i < results.size() && v >= in.stops().get(i).at()) i++;
        if (i == 0) return results.getFirst().eval(f, c);
        if (i == results.size()) return results.getLast().eval(f, c);
        double from = in.stops().get(i - 1).at(), to = in.stops().get(i).at();
        double t =
            in.base() == 1
                ? (v - from) / (to - from)
                : (Math.pow(in.base(), v - from) - 1) / (Math.pow(in.base(), to - from) - 1);
        return blend(results.get(i - 1).eval(f, c), results.get(i).eval(f, c), t);
      };
    }

    private static Val blend(Val a, Val b, double t) {
      if (isText(a) && isText(b) && isColor(a.s()) && isColor(b.s())) {
        int x = Integer.parseInt(a.s().substring(1), 16);
        int y = Integer.parseInt(b.s().substring(1), 16);
        int mixed = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
          int from = (x >> shift) & 255, to = (y >> shift) & 255;
          mixed |= (int) Math.round(from + (to - from) * t) << shift;
        }
        return Val.string(String.format("#%06x", mixed));
      }
      Double x = number(a), y = number(b);
      return x == null || y == null ? a : Val.real(x + (y - x) * t);
    }

    private static boolean isColor(String s) {
      return s != null && s.matches("#[0-9a-fA-F]{6}");
    }

    private Node choose(Choose choose) {
      List<Node> conditions = choose.branches().stream().map(w -> node(w.condition())).toList();
      List<Node> results = choose.branches().stream().map(w -> node(w.result())).toList();
      Node otherwise = node(choose.otherwise());
      return (f, c) -> {
        for (int i = 0; i < conditions.size(); i++) {
          if (truth(conditions.get(i).eval(f, c))) return results.get(i).eval(f, c);
        }
        return otherwise.eval(f, c);
      };
    }
  }
}
