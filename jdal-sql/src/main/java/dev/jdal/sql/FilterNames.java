package dev.jdal.sql;

import dev.jdal.feature.FeatureType;

/** How a name in an attribute filter is resolved against a feature type, as the evaluation does. */
public final class FilterNames {

  /** The name refers to the feature id. */
  public static final int FID = -2;

  /** The name refers to something else, or to nothing. */
  public static final int OTHER = -1;

  private FilterNames() {}

  /** The index of the field {@code name}, {@link #FID} or {@link #OTHER}. */
  public static int resolve(FeatureType type, String name) {
    for (int i = 0; i < type.fields().size(); i++) {
      if (type.fields().get(i).name().equals(name)) return i;
    }
    var ignoringCase = type.fieldIndex(name);
    if (ignoringCase.isPresent()) return ignoringCase.getAsInt();
    return name.equalsIgnoreCase("FID") ? FID : OTHER;
  }
}
