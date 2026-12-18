package dev.jdal.mapping;

import dev.jdal.feature.FeatureType;

/**
 * A way to provide the values of a field that the source does not have, chosen by its {@link
 * #key()} in a layer's {@code provide} (see {@link Mapping}). Providers are found with {@link
 * java.util.ServiceLoader}, so that others can be added.
 */
public interface ValueProvider {

  /** The name that a mapping uses for the provider, e.g. {@code template}. */
  String key();

  /**
   * Prepares the provider for a layer; the values come from {@link Provided#value}. Throws a {@link
   * dev.jdal.core.JdalException} if the argument is wrong or names a field that the layer does not
   * have: a mapping that cannot work must fail when it is opened, not give empty values.
   *
   * @param argument the provider's argument, e.g. the template
   * @param source the type of the source layer, whose field names the argument uses
   */
  Provided create(String argument, FeatureType source);
}
