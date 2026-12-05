package dev.jdal.sql;

import dev.jdal.config.Config;
import dev.jdal.expr.WhereFilter;
import dev.jdal.expr.WhereFilter.Cmp;
import dev.jdal.expr.WhereFilter.Operand;
import dev.jdal.feature.FieldValues;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Translates an attribute filter to a condition in a database's SQL that <em>preselects</em>: it
 * accepts every row that the OGR SQL filter accepts, and possibly more. The caller must apply the
 * OGR SQL filter to the rows it gets. What cannot be translated with that guarantee is left out, so
 * that the condition only gets wider.
 */
public final class DatabaseFilter {

  /** What a column holds, as far as comparisons are concerned. */
  public enum Kind {
    INTEGER,
    REAL,
    TEXT,
    UUID,
    DATE,
    DATETIME,
    /** Only tested for null. */
    OTHER
  }

  /**
   * @param sql the column as written in SQL, i.e. quoted
   */
  public record Column(String sql, Kind kind) {}

  /** The database's way of writing things. */
  public interface Dialect {

    /** An expression that maps texts which OGR SQL finds equal to the same value. */
    String fold(String expression);

    /** Whether {@link #fold} is reliable for comparing with this literal. */
    boolean canFold(String literal);

    /**
     * A condition with one parameter that matches at least what OGR SQL's case-sensitive LIKE
     * without escape character matches, or null if there is none.
     */
    String like(String column);

    /** The parameter marker for a value compared with a column of this kind. */
    default String placeholder(Kind kind) {
      return "?";
    }
  }

  /** A condition and the values of its parameters, in order. */
  public record Condition(String sql, List<Object> parameters) {}

  private static final Pattern UUID =
      Pattern.compile("\\p{XDigit}{8}-\\p{XDigit}{4}-\\p{XDigit}{4}-\\p{XDigit}{4}-\\p{XDigit}{12}");

  private final Function<String, Column> columns;
  private final Dialect dialect;

  private DatabaseFilter(Function<String, Column> columns, Dialect dialect) {
    this.columns = columns;
    this.dialect = dialect;
  }

  /**
   * @param columns the column of a property name of the filter, or null if it has none
   * @return the preselecting condition, or null if nothing of the filter can be translated
   */
  public static Condition translate(
      String where, Function<String, Column> columns, Dialect dialect) {
    return new DatabaseFilter(columns, dialect).condition(WhereFilter.parse(where));
  }

  private Condition condition(WhereFilter filter) {
    return switch (filter) {
      case WhereFilter.And a -> join(a.parts(), " AND ", false);
      case WhereFilter.Or o -> join(o.parts(), " OR ", true);
      // negating a wider condition would make it narrower, so only IS NOT NULL is translated
      case WhereFilter.Not n when n.part() instanceof WhereFilter.IsNull i ->
          nullTest(i.value(), " IS NOT NULL");
      case WhereFilter.IsNull i -> nullTest(i.value(), " IS NULL");
      case WhereFilter.Compare c -> compare(c);
      case WhereFilter.In in -> in(in);
      case WhereFilter.Between b -> between(b);
      case WhereFilter.Like l -> like(l);
      default -> null;
    };
  }

  private Condition join(List<WhereFilter> parts, String operator, boolean needsAll) {
    List<String> sql = new ArrayList<>();
    List<Object> parameters = new ArrayList<>();
    for (WhereFilter part : parts) {
      Condition c = condition(part);
      if (c == null) {
        if (needsAll) return null;
        continue;
      }
      sql.add(c.sql());
      parameters.addAll(c.parameters());
    }
    return sql.isEmpty() ? null : new Condition("(" + String.join(operator, sql) + ")", parameters);
  }

  private Column column(Operand operand) {
    return operand instanceof Operand.Property p ? columns.apply(p.name()) : null;
  }

  private Condition nullTest(Operand value, String test) {
    Column c = column(value);
    return c == null ? null : new Condition(c.sql() + test, List.of());
  }

  private Condition compare(WhereFilter.Compare compare) {
    Cmp op = compare.op();
    Column c = column(compare.left());
    Operand other = compare.right();
    if (c == null) {
      c = column(compare.right());
      other = compare.left();
      op =
          switch (op) {
            case LT -> Cmp.GT;
            case LE -> Cmp.GE;
            case GT -> Cmp.LT;
            case GE -> Cmp.LE;
            default -> op;
          };
    }
    if (c == null || !(other instanceof Operand.Literal literal)) return null;
    String symbol =
        switch (op) {
          case EQ -> "=";
          case NE -> "<>";
          case LT -> "<";
          case LE -> "<=";
          case GT -> ">";
          case GE -> ">=";
        };
    return switch (c.kind()) {
      case INTEGER, REAL -> {
        Object v = number(c.kind(), literal);
        yield v == null
            ? null
            : new Condition(c.sql() + " " + symbol + " ?", List.of(v));
      }
      case TEXT, UUID -> op == Cmp.EQ ? anyOf(c, List.of(literal)) : null;
      case DATE, DATETIME ->
          switch (op) {
            case EQ -> range(c, literal, literal);
            case GT, GE -> range(c, literal, null);
            case LT, LE -> range(c, null, literal);
            case NE -> null;
          };
      case OTHER -> null;
    };
  }

  private Condition in(WhereFilter.In in) {
    Column c = column(in.value());
    if (c == null) return null;
    List<Operand.Literal> literals = new ArrayList<>();
    for (Operand item : in.items()) {
      if (!(item instanceof Operand.Literal l)) return null;
      if (l.kind() != Operand.Kind.NULL) literals.add(l);
    }
    if (literals.isEmpty()) return null;
    return switch (c.kind()) {
      case INTEGER, REAL -> {
        List<Object> values = new ArrayList<>();
        for (Operand.Literal l : literals) {
          Object v = number(c.kind(), l);
          if (v == null) yield null;
          values.add(v);
        }
        yield new Condition(c.sql() + " IN (" + markers("?", values.size()) + ")", values);
      }
      case TEXT, UUID -> anyOf(c, literals);
      default -> null;
    };
  }

  private Condition between(WhereFilter.Between b) {
    Column c = column(b.value());
    if (c == null
        || !(b.low() instanceof Operand.Literal low)
        || !(b.high() instanceof Operand.Literal high)) return null;
    return switch (c.kind()) {
      case INTEGER, REAL -> {
        Object from = number(c.kind(), low), to = number(c.kind(), high);
        yield from == null || to == null
            ? null
            : new Condition(c.sql() + " BETWEEN ? AND ?", List.of(from, to));
      }
      case DATE, DATETIME -> range(c, low, high);
      default -> null;
    };
  }

  private Condition like(WhereFilter.Like like) {
    Column c = column(like.value());
    if (c == null
        || c.kind() != Kind.TEXT
        || like.caseInsensitive()
        || like.escape() != null
        || "YES".equalsIgnoreCase(Config.global().get("OGR_SQL_LIKE_AS_ILIKE", "NO"))
        || !(like.pattern() instanceof Operand.Literal pattern)
        || pattern.kind() != Operand.Kind.STRING) return null;
    String sql = dialect.like(c.sql());
    return sql == null ? null : new Condition(sql, List.of(pattern.text()));
  }

  private static Object number(Kind column, Operand.Literal literal) {
    try {
      if (column == Kind.INTEGER) {
        return literal.kind() == Operand.Kind.INTEGER ? Long.valueOf(literal.text()) : null;
      }
      return literal.kind() == Operand.Kind.INTEGER || literal.kind() == Operand.Kind.REAL
          ? Double.valueOf(literal.text())
          : null;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  /** Equality with one of several texts, ignoring case. */
  private Condition anyOf(Column c, List<Operand.Literal> literals) {
    boolean uuid = c.kind() == Kind.UUID;
    List<Object> values = new ArrayList<>();
    for (Operand.Literal l : literals) {
      if (l.kind() != Operand.Kind.STRING) return null;
      String text = l.text();
      if (uuid) {
        if (!UUID.matcher(text).matches()) return null;
      } else if (looksZoned(text) || !dialect.canFold(text)) {
        return null;
      }
      values.add(text);
    }
    String left = uuid ? c.sql() : dialect.fold(c.sql());
    String marker = dialect.placeholder(c.kind());
    if (!uuid) marker = dialect.fold(marker);
    return new Condition(
        values.size() == 1
            ? left + " = " + marker
            : left + " IN (" + markers(marker, values.size()) + ")",
        values);
  }

  /**
   * OGR SQL equality has a special rule for texts that end like date times with a time zone, under
   * which texts of different length can be equal.
   */
  private static boolean looksZoned(String text) {
    int n = text.length();
    return n > 3 && (text.endsWith("+00") || text.charAt(n - 3) == ':');
  }

  private static String markers(String marker, int n) {
    return String.join(", ", Collections.nCopies(n, marker));
  }

  /**
   * A range of dates, a day wider at both ends than asked for, so that time zones and the precision
   * of the stored values cannot exclude anything.
   */
  private Condition range(Column c, Operand.Literal from, Operand.Literal to) {
    List<String> sql = new ArrayList<>();
    List<Object> parameters = new ArrayList<>();
    String marker = dialect.placeholder(c.kind());
    if (from != null) {
      LocalDateTime t = dateTime(from);
      if (t == null) return null;
      sql.add(c.sql() + " >= " + marker);
      parameters.add(text(c.kind(), t.minusDays(1)));
    }
    if (to != null) {
      LocalDateTime t = dateTime(to);
      if (t == null) return null;
      sql.add(c.sql() + " <= " + marker);
      parameters.add(text(c.kind(), t.plusDays(1)));
    }
    return new Condition("(" + String.join(" AND ", sql) + ")", parameters);
  }

  private static LocalDateTime dateTime(Operand.Literal literal) {
    if (literal.kind() != Operand.Kind.STRING) return null;
    try {
      Object t = FieldValues.parseDateTime(literal.text());
      LocalDateTime local =
          t instanceof OffsetDateTime o ? o.toLocalDateTime() : (LocalDateTime) t;
      return local.getYear() > 1 && local.getYear() < 9999 ? local : null;
    } catch (java.time.DateTimeException | NumberFormatException e) {
      return null;
    }
  }

  private static String text(Kind kind, LocalDateTime t) {
    return kind == Kind.DATE
        ? t.toLocalDate().toString()
        : DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(t);
  }
}
