package dev.jdal.sql;

import static dev.jdal.expr.Expression.*;
import static dev.jdal.expr.WhereFilter.Cmp.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.JdalException;
import dev.jdal.core.SqlEngine;
import dev.jdal.expr.EvalContext;
import dev.jdal.expr.EvalSettings;
import dev.jdal.expr.EvalSettings.CaseRule;
import dev.jdal.expr.EvalSettings.FieldRule;
import dev.jdal.expr.EvalSettings.NullRule;
import dev.jdal.expr.EvalSettings.TypeRule;
import dev.jdal.expr.Expression;
import dev.jdal.expr.ExpressionEvaluator;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Here rather than in jdal-expr, to compare with attribute filters. */
class ExpressionTest {

  static final FeatureType TYPE =
      FeatureType.of(
          "t",
          List.of(
              FieldDefn.of("name", FieldType.STRING),
              FieldDefn.of("depth", FieldType.REAL),
              FieldDefn.of("code", FieldType.STRING),
              FieldDefn.of("n", FieldType.INTEGER)));

  static final Feature F =
      Feature.builder(TYPE).set("name", "Total").set("code", "10").set("n", 3).build();

  static final EvalSettings STYLE =
      new EvalSettings(CaseRule.MATCH, NullRule.VALUE, FieldRule.AS_NULL, TypeRule.NO_MATCH);

  static final Expression NAME = property("name"), DEPTH = property("depth"), N = property("n");

  static boolean test(Expression e, EvalSettings s) {
    return ExpressionEvaluator.compile(e, TYPE, s).isTrue(F);
  }

  @Test
  void agreesWithAttributeFilters() {
    Map<String, Expression> cases =
        Map.of(
            "name = 'total'", compare(EQ, NAME, literal("total")),
            "depth > 5", compare(GT, DEPTH, literal(5)),
            "NOT (depth > 5)", not(compare(GT, DEPTH, literal(5))),
            "depth <> 5", compare(NE, DEPTH, literal(5)),
            "n BETWEEN 1 AND 3", new Between(N, literal(1), literal(3), null),
            "n = '3'", compare(EQ, N, literal("3")),
            "n + 1 > 3", compare(GT, new Arithmetic(ArithmeticOp.ADD, N, literal(1)), literal(3)),
            "name LIKE 'tot%'", new Like(NAME, "tot%", (char) 0, null),
            "name IN ('a', 'TOTAL')", new In(NAME, List.of(literal("a"), literal("TOTAL")), null),
            "depth IS NULL OR n > 5",
                or(new IsNull(DEPTH), compare(GT, N, literal(5))));
    cases.forEach(
        (where, expression) ->
            assertEquals(
                SqlEngine.require().compileFilter(TYPE, where).test(F),
                test(expression, EvalSettings.OGR_SQL),
                where));
  }

  @Test
  void caseOfStrings() {
    Expression e = compare(EQ, NAME, literal("total"));
    assertTrue(test(e, EvalSettings.OGR_SQL));
    assertFalse(test(e, STYLE));
    assertTrue(test(new Compare(EQ, NAME, literal("total"), CaseRule.IGNORE), STYLE));
    assertFalse(test(new In(NAME, List.of(literal("total")), null), STYLE));
    assertTrue(test(new Like(NAME, "Tot%", (char) 0, null), STYLE));
    assertFalse(test(new Like(NAME, "tot%", (char) 0, null), STYLE));
    assertTrue(test(new Like(NAME, "tot%", (char) 0, CaseRule.IGNORE), STYLE));
  }

  @Test
  void missingValues() {
    Expression differs = compare(NE, DEPTH, literal(5));
    assertTrue(test(differs, STYLE));
    assertTrue(test(not(compare(GT, DEPTH, literal(5))), STYLE));
    EvalSettings sql = STYLE.withNulls(NullRule.UNKNOWN);
    assertFalse(test(differs, sql));
    assertFalse(test(not(compare(GT, DEPTH, literal(5))), sql));
  }

  @Test
  void missingFields() {
    Expression e = compare(EQ, property("gone"), literal(1));
    JdalException error = assertThrows(JdalException.class, () -> test(e, EvalSettings.OGR_SQL));
    assertEquals("\"gone\" not recognised as an available field.", error.getMessage());
    List<String> problems = new ArrayList<>();
    assertFalse(ExpressionEvaluator.compile(e, TYPE, STYLE, problems::add).isTrue(F));
    assertEquals(List.of(error.getMessage()), problems);
    assertTrue(test(compare(NE, property("gone"), literal(1)), STYLE));
  }

  @Test
  void unlikeTypes() {
    Expression e = compare(EQ, property("code"), literal(10));
    assertThrows(JdalException.class, () -> test(e, EvalSettings.OGR_SQL));
    assertFalse(test(e, STYLE));
    assertFalse(test(not(e), STYLE));
    EvalSettings convert = STYLE.withMismatch(TypeRule.CONVERT);
    assertTrue(test(e, convert));
    assertFalse(test(compare(GT, NAME, literal(5)), convert));
  }

  static Object value(Expression e, EvalContext context) {
    return ExpressionEvaluator.compile(e, TYPE, STYLE).value(F, context);
  }

  @Test
  void stylingExpressions() {
    Expression match =
        new Match(
            NAME, List.of(new Branch(List.of("Total", "Dreie"), literal("red"))), literal("grey"));
    assertEquals("red", value(match, EvalContext.NONE));
    Expression step =
        new Step(N, literal(1), List.of(new Stop(2, literal(4)), new Stop(5, literal(8))));
    assertEquals(4L, value(step, EvalContext.NONE));
    Expression ramp =
        new Interpolate(
            N, 1, List.of(new Stop(1, literal("#000000")), new Stop(5, literal("#ff0000"))));
    assertEquals("#800000", value(ramp, EvalContext.NONE));
    Expression scaled =
        new Choose(
            List.of(
                new When(
                    compare(LT, Variable.SCALE_DENOMINATOR, literal(1000)), literal("near"))),
            literal("far"));
    assertEquals("near", value(scaled, EvalContext.atScale(500)));
    assertEquals("far", value(scaled, EvalContext.atScale(5000)));
    assertEquals(
        "Total (3)",
        value(
            new Concat(List.of(NAME, literal(" ("), N, literal(")"))), EvalContext.NONE));
  }
}
