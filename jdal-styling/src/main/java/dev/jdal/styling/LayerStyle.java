package dev.jdal.styling;

import java.util.List;

/** The rules for a layer, in drawing order. */
public record LayerStyle(
    String layer, String title, Matching matching, List<Rule> rules, Order order) {

  /** Which of the rules that apply to a feature are drawn. */
  public enum Matching {
    /** Every one (SLD). */
    ALL,
    /** The first one (categorized and class based renderers). */
    FIRST
  }

  /** What is drawn over what. */
  public enum Order {
    /** Each feature by all that applies to it, then the next (SLD). */
    BY_FEATURE,
    /** Each symbolizer for all features, then the next (MapLibre): outlines stay on top. */
    BY_SYMBOLIZER
  }

  public LayerStyle {
    rules = List.copyOf(rules);
  }

  /** Drawn feature by feature. */
  public LayerStyle(String layer, String title, Matching matching, List<Rule> rules) {
    this(layer, title, matching, rules, Order.BY_FEATURE);
  }
}
