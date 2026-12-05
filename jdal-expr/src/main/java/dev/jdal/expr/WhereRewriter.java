package dev.jdal.expr;

import dev.jdal.expr.WhereFilter.Operand;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * Writes an attribute filter with other property names, for a source whose fields are called
 * something else. The result accepts every feature that the filter accepts, and possibly more: parts
 * that cannot be written are left out. The caller must still apply the original filter.
 */
public final class WhereRewriter {

  private final UnaryOperator<String> names;

  private WhereRewriter(UnaryOperator<String> names) {
    this.names = names;
  }

  /**
   * @param names the name that the source uses for a property of the filter, or null if it has none
   * @return the filter in OGR SQL for the source, or null if nothing of it can be written
   */
  public static String rename(String where, UnaryOperator<String> names) {
    Text t = new WhereRewriter(names).write(WhereFilter.parse(where));
    return t == null ? null : t.sql();
  }

  /**
   * @param exact false if parts were left out
   */
  private record Text(String sql, boolean exact) {}

  private Text write(WhereFilter filter) {
    return switch (filter) {
      case WhereFilter.And a -> join(a.parts(), " AND ", false);
      case WhereFilter.Or o -> join(o.parts(), " OR ", true);
      case WhereFilter.Not n -> {
        Text part = write(n.part());
        yield part == null || !part.exact() ? null : new Text("NOT (" + part.sql() + ")", true);
      }
      case WhereFilter.IsNull i -> of(operand(i.value()), " IS NULL");
      case WhereFilter.Compare c -> {
        String symbol =
            switch (c.op()) {
              case EQ -> " = ";
              case NE -> " <> ";
              case LT -> " < ";
              case LE -> " <= ";
              case GT -> " > ";
              case GE -> " >= ";
            };
        yield of(operand(c.left()), symbol, operand(c.right()));
      }
      case WhereFilter.Like l -> {
        String keyword = l.caseInsensitive() ? " ILIKE " : " LIKE ";
        yield l.escape() == null
            ? of(operand(l.value()), keyword, operand(l.pattern()))
            : of(operand(l.value()), keyword, operand(l.pattern()), " ESCAPE ", quote(l.escape()));
      }
      case WhereFilter.Between b ->
          of(operand(b.value()), " BETWEEN ", operand(b.low()), " AND ", operand(b.high()));
      case WhereFilter.In in -> {
        List<String> items = new ArrayList<>();
        for (Operand item : in.items()) items.add(operand(item));
        yield items.contains(null)
            ? null
            : of(operand(in.value()), " IN (", String.join(", ", items), ")");
      }
      case WhereFilter.Unsupported u -> null;
    };
  }

  private static Text of(String... pieces) {
    StringBuilder sb = new StringBuilder();
    for (String p : pieces) {
      if (p == null) return null;
      sb.append(p);
    }
    return new Text(sb.toString(), true);
  }

  private Text join(List<WhereFilter> parts, String operator, boolean needsAll) {
    List<String> sql = new ArrayList<>();
    boolean exact = true;
    for (WhereFilter part : parts) {
      Text t = write(part);
      if (t == null) {
        if (needsAll) return null;
        exact = false;
        continue;
      }
      exact &= t.exact();
      sql.add(t.sql());
    }
    return sql.isEmpty() ? null : new Text("(" + String.join(operator, sql) + ")", exact);
  }

  private String operand(Operand operand) {
    return switch (operand) {
      case Operand.Property p -> {
        String name = names.apply(p.name());
        yield name == null ? null : '"' + name.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
      }
      case Operand.Literal l ->
          switch (l.kind()) {
            case STRING -> quote(l.text());
            case INTEGER, REAL -> l.text();
            case BOOLEAN, NULL -> null;
          };
      case Operand.Other o -> null;
    };
  }

  private static String quote(String text) {
    return "'" + text.replace("'", "''") + "'";
  }
}
