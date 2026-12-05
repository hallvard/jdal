package dev.jdal.server.oapif;

import dev.jdal.core.Dataset;
import dev.jdal.core.Diagnostics;
import dev.jdal.geom.Envelope;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Datasets for requests to read from, one request at a time each, since layers are not thread safe.
 * They are opened when needed. One whose connection is lost is dropped, and the request tried again
 * with a new one.
 */
final class DatasetPool implements AutoCloseable {

  /** How long a request waits for a dataset before it is told that the server is busy. */
  private static final int WAIT_SECONDS = 30;

  private static final System.Logger LOG = System.getLogger(DatasetPool.class.getName());

  private record Entry(Dataset dataset, Api api) {}

  private final Supplier<Dataset> datasets;
  private final boolean owned; // false: the caller's one dataset, never closed or replaced
  private final Semaphore permits;
  private final Deque<Entry> idle = new ConcurrentLinkedDeque<>();
  private final Map<String, Optional<Envelope>> extents = new ConcurrentHashMap<>();
  private final ServerOptions options;
  private final Areas areas;
  private final Maps maps;
  private final List<String> collections;
  private volatile boolean closed;

  /** Opens the first dataset at once, so that mistakes show now. */
  DatasetPool(Supplier<Dataset> datasets, int size, boolean owned, ServerOptions options) {
    this.datasets = datasets;
    this.owned = owned;
    this.permits = new Semaphore(size, true);
    this.areas = new Areas(options.areas());
    this.maps = new Maps(options.maps());
    Dataset first = datasets.get();
    Api api;
    try {
      api = new Api(first, options, extents, areas, maps);
    } catch (RuntimeException e) {
      if (owned) close(first);
      throw e;
    }
    this.collections = api.collectionIds();
    // the others serve what the first one found it could serve
    this.options = options.withLayers(collections);
    idle.add(new Entry(first, api));
  }

  List<String> collections() {
    return collections;
  }

  /** Runs {@code action} with a dataset that nothing else uses meanwhile. */
  <T> T use(Function<Api, T> action) {
    acquire();
    try {
      Entry entry = idle.pollFirst();
      boolean fresh = entry == null;
      if (fresh) entry = open();
      try {
        return run(entry, action);
      } catch (Lost e) {
        drop();
        // an idle connection may have been lost long ago; a new one failing is no use repeating
        if (fresh) throw unavailable(e.getCause());
        try {
          return run(open(), action);
        } catch (Lost again) {
          throw unavailable(again.getCause());
        }
      }
    } finally {
      permits.release();
    }
  }

  /** The dataset of a failed action cannot be read any more. */
  private static final class Lost extends RuntimeException {
    private static final long serialVersionUID = 1L;

    Lost(RuntimeException cause) {
      super(cause);
    }
  }

  /** Puts the entry back afterwards, or closes it if it is lost. */
  private <T> T run(Entry entry, Function<Api, T> action) {
    boolean keep = false;
    try {
      T result = action.apply(entry.api());
      keep = true;
      return result;
    } catch (ApiException e) {
      keep = true; // the request was wrong, not the dataset
      throw e;
    } catch (RuntimeException e) {
      keep = !owned || entry.dataset().isUsable();
      if (keep) throw e;
      throw new Lost(e);
    } finally {
      if (keep) giveBack(entry);
      else if (owned) close(entry.dataset());
    }
  }

  private void acquire() {
    if (closed) throw new ApiException(503, "ServiceUnavailable", "The service is closing");
    try {
      if (permits.tryAcquire(WAIT_SECONDS, TimeUnit.SECONDS)) return;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    throw new ApiException(503, "ServiceUnavailable", "The server is busy");
  }

  private Entry open() {
    Dataset dataset = null;
    try {
      dataset = datasets.get();
      Dataset opened = dataset;
      Api[] api = new Api[1];
      // warnings about layers were given when the first one was opened
      Diagnostics.capture(() -> api[0] = new Api(opened, options, extents, areas, maps));
      return new Entry(dataset, api[0]);
    } catch (RuntimeException e) {
      if (dataset != null && owned) close(dataset);
      throw unavailable(e);
    }
  }

  private static ApiException unavailable(Throwable cause) {
    // the details may name connection settings: log them, do not send them
    LOG.log(System.Logger.Level.ERROR, "The data cannot be read", cause);
    return new ApiException(503, "ServiceUnavailable", "The data cannot be read at the moment");
  }

  private void giveBack(Entry entry) {
    idle.addFirst(entry);
    if (closed) drop();
  }

  /** Closes the datasets that are not in use. */
  private void drop() {
    List<Entry> dropped = new ArrayList<>();
    for (Entry e = idle.pollFirst(); e != null; e = idle.pollFirst()) dropped.add(e);
    if (owned) dropped.forEach(e -> close(e.dataset()));
  }

  private static void close(Dataset dataset) {
    try {
      dataset.close();
    } catch (RuntimeException e) {
      LOG.log(System.Logger.Level.DEBUG, "Closing a dataset failed", e);
    }
  }

  /** Closes the pool's datasets; those in use are closed when they come back. */
  @Override
  public void close() {
    closed = true;
    drop();
  }
}
