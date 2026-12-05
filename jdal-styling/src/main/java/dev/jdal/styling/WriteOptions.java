package dev.jdal.styling;

import dev.jdal.feature.FeatureType;
import java.util.Map;

/**
 * What a writer may need beyond the style sheet.
 *
 * @param types the feature types of the layers, by layer name, where known
 * @param latitude where maps are looked at, for formats whose zoom levels depend on it
 * @param source the address of a layer's data, with {@code {layer}} for its name; null for the
 *     writer's default
 */
public record WriteOptions(Map<String, FeatureType> types, double latitude, String source) {

  public static final WriteOptions DEFAULT = new WriteOptions(Map.of(), 0, null);

  public WriteOptions {
    types = Map.copyOf(types);
  }
}
