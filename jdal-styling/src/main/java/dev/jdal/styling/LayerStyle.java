package dev.jdal.styling;

import java.util.List;

/** The rules for a layer, in drawing order. */
public record LayerStyle(String layer, String title, Matching matching, List<Rule> rules) {

  /** Which of the rules that apply to a feature are drawn. */
  public enum Matching {
    /** Every one (SLD). */
    ALL,
    /** The first one (categorized and class based renderers). */
    FIRST
  }

  public LayerStyle {
    rules = List.copyOf(rules);
  }
}
