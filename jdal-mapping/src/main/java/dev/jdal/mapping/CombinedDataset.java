package dev.jdal.mapping;

import dev.jdal.core.Dataset;
import dev.jdal.core.Driver;
import dev.jdal.core.Layer;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Layers of several datasets. SQL runs with the generic engine. */
final class CombinedDataset implements Dataset {

  private final List<Dataset> datasets;
  private final List<Layer> layers;
  private final Driver driver;
  private final AtomicBoolean stale;

  /**
   * @param datasets those that are open, which this one takes over
   * @param stale set when a source that was missing can be opened again
   */
  CombinedDataset(List<Dataset> datasets, List<Layer> layers, Driver driver, AtomicBoolean stale) {
    this.datasets = List.copyOf(datasets);
    this.layers = List.copyOf(layers);
    this.driver = driver;
    this.stale = stale;
  }

  @Override
  public String name() {
    return "combined sources";
  }

  /** That of the first source: a combination has no driver of its own. */
  @Override
  public Driver driver() {
    return driver;
  }

  @Override
  public List<Layer> layers() {
    return layers;
  }

  /** False if a connection is lost, or a better dataset can be had by opening again. */
  @Override
  public boolean isUsable() {
    return !stale.get() && datasets.stream().allMatch(Dataset::isUsable);
  }

  @Override
  public void close() {
    close(datasets);
  }

  /** Closes them all, even if one fails. */
  static void close(List<Dataset> datasets) {
    RuntimeException failure = null;
    for (Dataset d : datasets) {
      try {
        d.close();
      } catch (RuntimeException e) {
        if (failure == null) failure = e;
        else failure.addSuppressed(e);
      }
    }
    if (failure != null) throw failure;
  }
}
