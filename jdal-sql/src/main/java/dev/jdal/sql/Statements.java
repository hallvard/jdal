package dev.jdal.sql;

import dev.jdal.expr.Ast.Col;
import dev.jdal.expr.Ast.Expr;
import java.util.List;
import java.util.Map;

/** Syntax trees of statements, produced by the {@link Parser}. */
final class Statements {

  private Statements() {}

  record SelectColumn(Expr expr, String alias, boolean distinct, boolean hidden) {}

  record TableRef(String dataSource, String name, String alias) {}

  record Join(int secondaryTable, Expr on) {}

  record OrderBy(String table, String field, boolean ascending) {}

  /**
   * A SELECT.
   *
   * @param excludes fields excluded by {@code * EXCLUDE (...)}, by the index of the star column
   * @param limit -1 for none
   * @param union the select after UNION ALL, or null
   */
  record Select(
      boolean distinct,
      List<SelectColumn> columns,
      Map<Integer, List<Col>> excludes,
      List<TableRef> tables,
      List<Join> joins,
      Expr where,
      List<OrderBy> orderBy,
      long limit,
      long offset,
      Select union) {}
}
