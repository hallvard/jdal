package dev.jdal.mapping;

import dev.jdal.core.JdalException;

/** A layer of {@link Sources} cannot be read because its source could not be opened. */
public class SourceUnavailableException extends JdalException {

  private static final long serialVersionUID = 1L;

  private final String layer;

  SourceUnavailableException(String layer) {
    super("The source of layer '" + layer + "' is not available");
    this.layer = layer;
  }

  /** The name of the layer, which unlike the source's location can be told to anyone. */
  public String layer() {
    return layer;
  }
}
