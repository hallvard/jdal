package dev.jdal.sql;

import dev.jdal.core.JdalException;
import dev.jdal.expr.Ast.*;
import dev.jdal.expr.ExprParser;
import dev.jdal.expr.Lexer.Kind;
import dev.jdal.expr.Lexer.Token;
import dev.jdal.expr.SqlOp;
import dev.jdal.sql.Statements.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Parser of the OGR SQL SELECT grammar; the expressions in it are parsed by {@link ExprParser}. */
final class Parser extends ExprParser {

  private Parser(String sql) {
    super(sql);
  }

  /** Parses a SELECT statement (with UNION ALL). */
  static Select parseSelect(String text) {
    Parser p = new Parser(text);
    Select s = p.selectStatement();
    p.expectEof();
    return s;
  }

  // ------------------------------------------------------------------ select

  private Select selectStatement() {
    boolean paren = false;
    if (peek().isSymbol("(")) {
      paren = true;
      next();
    }
    Select core = selectCore();
    if (paren) expectSymbol(")");
    if (peek().isKeyword("UNION")) {
      next();
      expectKeyword("ALL");
      Select other = selectStatement();
      return new Select(
          core.distinct(),
          core.columns(),
          core.excludes(),
          core.tables(),
          core.joins(),
          core.where(),
          core.orderBy(),
          core.limit(),
          core.offset(),
          other);
    }
    return core;
  }

  private Select selectCore() {
    expectKeyword("SELECT");
    boolean distinct = acceptKeyword("DISTINCT");
    List<SelectColumn> columns = new ArrayList<>();
    Map<Integer, List<Col>> excludes = new LinkedHashMap<>();
    do {
      columns.add(columnSpec(columns.size(), excludes, distinct));
    } while (acceptSymbol(","));
    expectKeyword("FROM");
    List<TableRef> tables = new ArrayList<>();
    tables.add(tableDef());
    List<Join> joins = new ArrayList<>();
    while (peek().isKeyword("JOIN") || peek().isKeyword("LEFT")) {
      if (acceptKeyword("LEFT")) expectKeyword("JOIN");
      else next();
      tables.add(tableDef());
      expectKeyword("ON");
      joins.add(new Join(tables.size() - 1, orExpr()));
    }
    Expr where = null;
    if (acceptKeyword("WHERE")) where = orExpr();
    List<OrderBy> order = new ArrayList<>();
    if (acceptKeyword("ORDER")) {
      expectKeyword("BY");
      do {
        String first = identifier();
        String table = null, field = first;
        if (acceptSymbol(".")) {
          table = first;
          field = identifier();
        }
        boolean asc = true;
        if (acceptKeyword("DESC")) asc = false;
        else acceptKeyword("ASC");
        order.add(new OrderBy(table, field, asc));
      } while (acceptSymbol(","));
    }
    long limit = -1, offset = 0;
    if (acceptKeyword("LIMIT")) limit = integerLiteral();
    if (acceptKeyword("OFFSET")) offset = integerLiteral();
    return new Select(
        distinct, columns, excludes, tables, joins, where, order, limit, offset, null);
  }

  private long integerLiteral() {
    Token t = peek();
    if (t.kind() != Kind.INTEGER) throw error(t);
    next();
    return t.value().i();
  }

  private TableRef tableDef() {
    Token t = peek();
    String ds = null, name;
    if (t.kind() == Kind.STRING) {
      next();
      ds = t.text();
      expectSymbol(".");
      name = identifier();
    } else {
      name = identifier();
      if (acceptSymbol(".")) {
        ds = name;
        name = identifier();
      }
    }
    String alias = null;
    if (acceptKeyword("AS")) alias = identifier();
    else if (isIdentifier(peek())) alias = identifier();
    return new TableRef(ds, name, alias == null ? name : alias);
  }

  private SelectColumn columnSpec(
      int index, Map<Integer, List<Col>> excludes, boolean selectDistinct) {
    Token t = peek();
    if (t.isSymbol("*")) {
      next();
      if (peek().isKeyword("EXCEPT") || peek().isKeyword("EXCLUDE")) {
        next();
        expectSymbol("(");
        List<Col> list = new ArrayList<>();
        do {
          String first = identifier();
          if (acceptSymbol(".")) list.add(new Col(first, identifier()));
          else list.add(new Col(null, first));
        } while (acceptSymbol(","));
        expectSymbol(")");
        excludes.put(index, list);
      }
      return new SelectColumn(new Col(null, "*"), null, false, false);
    }
    if (isIdentifier(t) && peek(1).isSymbol(".") && peek(2).isSymbol("*")) {
      String table = identifier();
      next();
      next();
      return new SelectColumn(new Col(table, "*"), null, false, false);
    }
    if (isIdentifier(t) && peek(1).isSymbol("(") && peek(2).isSymbol("*")) {
      String fn = identifier();
      if (!fn.equalsIgnoreCase("COUNT"))
        throw new JdalException("Syntax Error with " + fn + "(*).");
      next();
      next();
      expectSymbol(")");
      Expr count = new Op(SqlOp.COUNT, List.of(new Col(null, "*")));
      return aliased(count, false);
    }
    if (isIdentifier(t) && peek(1).isSymbol("(") && peek(2).isKeyword("DISTINCT")) {
      String fn = identifier();
      if (!fn.equalsIgnoreCase("COUNT")) {
        throw new JdalException("DISTINCT keyword can only be used in COUNT() operator.");
      }
      next();
      next();
      String first = identifier();
      Col c = acceptSymbol(".") ? new Col(first, identifier()) : new Col(null, first);
      expectSymbol(")");
      return aliased(new Op(SqlOp.COUNT, List.of(c)), true);
    }
    Expr e = orExpr();
    return aliased(e, false);
  }

  private SelectColumn aliased(Expr e, boolean distinct) {
    String alias = null;
    boolean hidden = false;
    if (acceptKeyword("AS")) alias = identifier();
    else if (isIdentifier(peek())) alias = identifier();
    if (alias != null && peek().isKeyword("HIDDEN")) {
      next();
      hidden = true;
    }
    return new SelectColumn(e, alias, distinct, hidden);
  }
}
