package dev.jdal.feature;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The codes that a field's values come from, a codelist (GDAL's coded field domain).
 *
 * @param name the name of the codelist
 * @param description or null
 * @param codes the label of each code, in order; a label may be null
 */
public record FieldDomain(String name, String description, Map<String, String> codes) {

  public FieldDomain {
    Objects.requireNonNull(name, "name");
    codes = Collections.unmodifiableMap(new LinkedHashMap<>(codes));
  }
}
