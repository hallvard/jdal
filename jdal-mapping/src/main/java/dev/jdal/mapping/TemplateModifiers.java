package dev.jdal.mapping;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.net.URLDecoder;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/** The modifiers that templates have from the start. */
public final class TemplateModifiers {

  private TemplateModifiers() {}

  /** Lower case. */
  public static final class Lower implements TemplateModifier {
    @Override
    public String name() {
      return "lower";
    }

    @Override
    public String apply(String value) {
      return value.toLowerCase(Locale.ROOT);
    }
  }

  /** Upper case. */
  public static final class Upper implements TemplateModifier {
    @Override
    public String name() {
      return "upper";
    }

    @Override
    public String apply(String value) {
      return value.toUpperCase(Locale.ROOT);
    }
  }

  /** Percent-encoding of what does not belong in a URL (UTF-8, a space is %20). */
  public static final class Url implements TemplateModifier {
    @Override
    public String name() {
      return "url";
    }

    @Override
    public String apply(String value) {
      return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    @Override
    public Optional<Set<String>> invert(String result) {
      try {
        String decoded = URLDecoder.decode(result, StandardCharsets.UTF_8);
        return Optional.of(apply(decoded).equals(result) ? Set.of(decoded) : Set.of());
      } catch (IllegalArgumentException e) {
        return Optional.of(Set.of()); // not a percent-encoded text
      }
    }
  }

  /**
   * Takes one pair of braces off a text that starts with { and ends with }, as in an identifier
   * stored as {@code {7bf4...}}; other texts stay as they are.
   */
  public static final class Unbrace implements TemplateModifier {
    @Override
    public String name() {
      return "unbrace";
    }

    @Override
    public String apply(String value) {
      return value.length() >= 2 && value.startsWith("{") && value.endsWith("}")
          ? value.substring(1, value.length() - 1)
          : value;
    }

    @Override
    public Optional<Set<String>> invert(String result) {
      return Optional.of(Set.of(result, "{" + result + "}"));
    }
  }
}
