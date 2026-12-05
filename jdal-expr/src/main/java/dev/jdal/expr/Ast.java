package dev.jdal.expr;

import java.util.List;

/** Syntax trees produced by the {@link ExprParser}. */
public final class Ast {

  private Ast() {}

  /** An expression. {@link #depth()} follows GDAL's rule: leaves have depth 1, errors at 128. */
  public sealed interface Expr permits Const, Col, Op, Cast {
    int depth();
  }

  public record Const(Val value, String text) implements Expr {
    @Override
    public int depth() {
      return 1;
    }
  }

  /** A column reference, optionally qualified; {@code name} is "*" in select lists. */
  public record Col(String table, String name) implements Expr {
    @Override
    public int depth() {
      return 1;
    }
  }

  public record Op(SqlOp op, List<Expr> args) implements Expr {
    @Override
    public int depth() {
      int d = 0;
      for (Expr e : args) d = Math.max(d, e.depth());
      return d + 1;
    }
  }

  /**
   * CAST(arg AS typeName[(width[,precision])]) or CAST(arg AS GEOMETRY[(type[,srid])]).
   *
   * @param width -1 if not given
   * @param precision -1 if not given
   * @param geomType geometry type name or null
   * @param srid 0 if not given
   */
  public record Cast(Expr arg, String typeName, int width, int precision, String geomType, int srid)
      implements Expr {
    @Override
    public int depth() {
      return Math.max(arg.depth(), 1) + 1;
    }
  }

  /** A column of the select list. {@code star} columns use a {@link Col} named "*". */
}
