package dev.jdal.mapping;

import dev.jdal.core.Dataset;
import dev.jdal.core.Driver;
import dev.jdal.core.Layer;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/** Layers of several datasets. SQL runs with the generic engine. */
final class CombinedDataset implements Dataset {

  /** A layer and the number of the source it comes from. */
  record Part(int source, Layer layer) {}

  private final List<Dataset> datasets;
  private final List<Layer> layers;

  /** Takes over the datasets once it is constructed. */
  CombinedDataset(List<Dataset> datasets, List<Part> parts) {
    var names = new TreeMap<String, Integer>(String.CASE_INSENSITIVE_ORDER);
    for (Part p : parts) {
      Integer other = names.put(p.layer().name(), p.source());
      if (other != null) {
        throw Sources.error(
            String.format(
                Locale.ROOT,
                "sources %d and %d both have a layer '%s'; rename one with a mapping",
                other,
                p.source(),
                p.layer().name()));
      }
    }
    this.datasets = List.copyOf(datasets);
    this.layers = parts.stream().map(Part::layer).toList();
  }

  @Override
  public String name() {
    return "combined sources";
  }

  /** That of the first source: a combination has no driver of its own. */
  @Override
  public Driver driver() {
    return datasets.getFirst().driver();
  }

  @Override
  public List<Layer> layers() {
    return layers;
  }

  @Override
  public boolean isUsable() {
    return datasets.stream().allMatch(Dataset::isUsable);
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
