package dev.jdal.styling;

import dev.jdal.expr.EvalContext;
import dev.jdal.expr.EvalSettings;
import dev.jdal.expr.ExpressionEvaluator;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FeatureType;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** A layer style bound to a feature type: which rules draw a feature. */
public final class LayerMatcher {

  private final LayerStyle style;
  private final List<ExpressionEvaluator> filters = new ArrayList<>();

  private LayerMatcher(LayerStyle style) {
    this.style = style;
  }

  /**
   * @param problems told of what the settings let pass, such as fields {@code type} lacks
   */
  public static LayerMatcher of(
      LayerStyle style, FeatureType type, EvalSettings settings, Consumer<String> problems) {
    LayerMatcher matcher = new LayerMatcher(style);
    for (Rule rule : style.rules()) {
      matcher.filters.add(
          rule.filter() == null
              ? null
              : ExpressionEvaluator.compile(rule.filter(), type, settings, problems));
    }
    return matcher;
  }

  /** The rules drawing {@code feature} at the scale, in drawing order. */
  public List<Rule> rules(Feature feature, double scaleDenominator) {
    EvalContext context = EvalContext.atScale(scaleDenominator);
    List<Rule> matching = new ArrayList<>();
    List<Rule> otherwise = new ArrayList<>();
    for (int i = 0; i < filters.size(); i++) {
      Rule rule = style.rules().get(i);
      if (!rule.scales().contains(scaleDenominator)) continue;
      if (rule.isElse()) {
        otherwise.add(rule);
      } else if (filters.get(i) == null || filters.get(i).isTrue(feature, context)) {
        matching.add(rule);
        if (style.matching() == LayerStyle.Matching.FIRST) return matching;
      }
    }
    return matching.isEmpty() ? otherwise : matching;
  }
}
