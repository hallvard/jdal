package dev.jdal.mapping;

import dev.jdal.core.Dataset;
import dev.jdal.core.Diagnostics;
import dev.jdal.core.Driver;
import dev.jdal.core.Jdal;
import dev.jdal.core.JdalException;
import dev.jdal.core.Layer;
import dev.jdal.feature.FeatureType;
import dev.jdal.vsi.Vsi;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.function.Supplier;

/**
 * Opens {@link Sources} again and again, for those who keep several datasets. The first time decides
 * which layers there are; later ones have the same, whether or not their source can be opened. Safe
 * to call from several threads.
 */
final class SourceOpener implements Supplier<Dataset> {

  private static final System.Logger LOG = System.getLogger(SourceOpener.class.getName());

  /** A layer as the first opening saw it. */
  private record Known(String name, FeatureType type, Optional<String> idField) {}

  /** What the first opening found: the layers per source, none for a source that was left out. */
  private record Found(List<List<Known>> layers, Driver driver) {}

  /** A source opened, and its layers as they are to be seen. */
  private record Opened(Dataset dataset, List<Layer> layers) {}

  private final List<Sources.Source> sources;
  private final long retryAfter; // nanoseconds
  private final AtomicLongArray failedAt; // System.nanoTime, 0 for no failure
  private volatile Found found;

  SourceOpener(List<Sources.Source> sources, Duration retryAfter) {
    this.sources = sources;
    this.retryAfter = retryAfter.toNanos();
    this.failedAt = new AtomicLongArray(sources.size());
  }

  @Override
  public Dataset get() {
    Found known = found;
    if (known != null) return again(known);
    synchronized (this) {
      return found != null ? again(found) : first();
    }
  }

  /** Every source that is not optional must open. */
  private Dataset first() {
    var datasets = new ArrayList<Dataset>();
    var layers = new ArrayList<Layer>();
    var perSource = new ArrayList<List<Known>>();
    var names = new TreeMap<String, Integer>(String.CASE_INSENSITIVE_ORDER);
    boolean done = false;
    try {
      for (int i = 0; i < sources.size(); i++) {
        Opened opened;
        try {
          opened = open(i);
        } catch (RuntimeException e) {
          if (!sources.get(i).optional()) throw e;
          Diagnostics.warn("Source " + (i + 1) + " is left out: " + e.getMessage());
          perSource.add(List.of());
          continue;
        }
        datasets.add(opened.dataset());
        var seen = new ArrayList<Known>();
        for (Layer layer : opened.layers()) {
          Integer other = names.put(layer.name(), i + 1);
          if (other != null) {
            throw Sources.error(
                String.format(
                    Locale.ROOT,
                    "sources %d and %d both have a layer '%s'; rename one with a mapping",
                    other,
                    i + 1,
                    layer.name()));
          }
          layers.add(layer);
          seen.add(new Known(layer.name(), layer.type(), layer.idField()));
        }
        perSource.add(List.copyOf(seen));
      }
      if (datasets.isEmpty()) throw Sources.error("no source can be opened");
      Found result = new Found(List.copyOf(perSource), datasets.getFirst().driver());
      Dataset combined =
          new CombinedDataset(datasets, layers, result.driver(), new AtomicBoolean());
      found = result;
      done = true;
      return combined;
    } finally {
      if (!done) CombinedDataset.close(datasets);
    }
  }

  /** The layers of the first time; those of a source that does not open cannot be read. */
  private Dataset again(Found known) {
    var datasets = new ArrayList<Dataset>();
    var layers = new ArrayList<Layer>();
    var stale = new AtomicBoolean();
    for (int i = 0; i < sources.size(); i++) {
      List<Known> expected = known.layers().get(i);
      if (expected.isEmpty()) continue;
      Opened opened = failedLately(i) ? null : tryOpen(i);
      if (opened != null) datasets.add(opened.dataset());
      for (Known k : expected) {
        Layer layer = opened == null ? null : find(opened.layers(), k.name());
        if (layer == null) {
          int source = i;
          layer =
              new UnavailableLayer(
                  k.name(), k.type(), k.idField(), () -> retry(source, k.name(), stale));
        }
        layers.add(layer);
      }
    }
    return new CombinedDataset(datasets, layers, known.driver(), stale);
  }

  /** Marks the dataset as out of date if the layer can be had again. */
  private void retry(int i, String layer, AtomicBoolean stale) {
    if (failedLately(i)) return;
    Opened opened = tryOpen(i);
    if (opened == null) return;
    if (find(opened.layers(), layer) != null) stale.set(true);
    else failedAt.set(i, now()); // the layer is gone: no use looking again at once
    opened.dataset().close();
  }

  private static Layer find(List<Layer> layers, String name) {
    return layers.stream().filter(l -> l.name().equalsIgnoreCase(name)).findFirst().orElse(null);
  }

  private boolean failedLately(int i) {
    long at = failedAt.get(i);
    return at != 0 && System.nanoTime() - at < retryAfter;
  }

  private static long now() {
    long now = System.nanoTime();
    return now == 0 ? 1 : now;
  }

  /** The source, or null (and a note in the log) if it cannot be opened. */
  private Opened tryOpen(int i) {
    try {
      Opened opened = open(i);
      failedAt.set(i, 0);
      return opened;
    } catch (RuntimeException e) {
      failedAt.set(i, now());
      LOG.log(System.Logger.Level.WARNING, "Source " + (i + 1) + " cannot be opened", e);
      return null;
    }
  }

  private Opened open(int i) {
    Sources.Source source = sources.get(i);
    String where = "source " + (i + 1);
    Dataset dataset;
    try {
      dataset = Jdal.open(Vsi.expandHome(source.location()), false, source.options());
    } catch (JdalException e) {
      throw new JdalException("Cannot open " + where + ": " + e.getMessage(), e);
    }
    boolean done = false;
    try {
      // a mapped dataset has the layers of its source, in the same order
      Dataset view = source.mapping() == null ? dataset : source.mapping().apply(dataset);
      List<Layer> all = dataset.layers();
      for (String name : source.layers()) {
        if (all.stream().noneMatch(l -> l.name().equalsIgnoreCase(name))) {
          throw Sources.error("no layer '" + name + "' in " + where);
        }
      }
      var layers = new ArrayList<Layer>();
      for (int j = 0; j < all.size(); j++) {
        String name = all.get(j).name();
        if (source.layers().isEmpty()
            || source.layers().stream().anyMatch(name::equalsIgnoreCase)) {
          layers.add(view.layers().get(j));
        }
      }
      done = true;
      return new Opened(dataset, layers);
    } finally {
      if (!done) dataset.close();
    }
  }
}
