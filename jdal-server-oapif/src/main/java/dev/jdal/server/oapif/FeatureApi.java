package dev.jdal.server.oapif;

import dev.jdal.core.Dataset;
import dev.jdal.mapping.SourceUnavailableException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

/**
 * A read only OGC API - Features service (and downloads of an area as GeoPackage or GeoJSON) over the layers of
 * a dataset, without a web server: whatever receives HTTP requests hands them to {@link #handle} and
 * sends back the response. {@link FeatureServer} does so with the JDK's server; the module {@code
 * jdal-server-oapif-jaxrs} does it in a Jakarta REST application.
 *
 * <p>Safe to call from several threads. Layers are not thread safe, so each request reads from a
 * dataset that no other uses meanwhile. Given a way to open datasets, requests run side by side, up
 * to {@code ServerOptions.connections}, and a dataset whose connection is lost is replaced. Given
 * one dataset, they take turns reading it.
 *
 * <p>Of the {@link ServerOptions}, the address ({@code host}, {@code port}) and {@code cors} concern
 * only {@link FeatureServer}.
 */
public final class FeatureApi implements AutoCloseable {

  /** Largest request body that is read. */
  private static final int MAX_BODY = 1_000_000;

  private static final System.Logger LOG = System.getLogger(FeatureApi.class.getName());

  /** Seconds a client is asked to wait when all downloads are taken. */
  private static final String RETRY_AFTER = "10";

  private final DatasetPool pool;
  private final ServerOptions options;
  private final Semaphore downloads;

  /**
   * Serves a dataset that stays the caller's: close it when the API is no longer used. Requests take
   * turns reading it. Layers that cannot be served (unknown or untransformable CRS) are left out with
   * a warning.
   *
   * @throws dev.jdal.core.JdalException if no layer can be served
   */
  public FeatureApi(Dataset dataset, ServerOptions options) {
    this(new DatasetPool(() -> dataset, 1, false, options), options);
  }

  /**
   * Serves datasets that the API opens as it needs them and closes itself, e.g. {@code () ->
   * Jdal.open(url)}. They must all have the same data; the first is opened at once.
   *
   * @throws dev.jdal.core.JdalException if no layer can be served
   */
  public FeatureApi(Supplier<Dataset> datasets, ServerOptions options) {
    this(new DatasetPool(datasets, options.connections(), true, options), options);
  }

  private FeatureApi(DatasetPool pool, ServerOptions options) {
    this.pool = pool;
    this.options = options;
    this.downloads = new Semaphore(options.concurrentDownloads(), true);
  }

  /** Ids of the collections that are served. */
  public List<String> collections() {
    return pool.collections();
  }

  /** Closes the datasets that the API opened. */
  @Override
  public void close() {
    pool.close();
  }

  /** Answers a request; errors are responses too. Close the response. */
  public ApiResponse handle(ApiRequest request) {
    String path = request.path().isEmpty() ? "/" : request.path();
    if (!path.startsWith("/")) path = "/" + path;
    boolean download = path.equals("/download");
    String method = request.method();
    boolean read = method.equals("GET") || method.equals("HEAD") && !download;
    if (!read && !(download && method.equals("POST"))) {
      String allowed = download ? "GET, POST" : "GET, HEAD";
      return new ApiResponse(
          Response.error(405, "MethodNotAllowed", "Allowed: " + allowed),
          Map.of("Allow", allowed));
    }
    // the files of the HTML view need no data
    if (path.startsWith("/assets/")) {
      String name = path.substring("/assets/".length());
      Response asset = MapPage.asset(name);
      // our own files may change with the next version, at the same address
      String keep = name.startsWith("leaflet/") ? "max-age=86400" : "no-cache";
      return asset != null
          ? new ApiResponse(asset, Map.of("Cache-Control", keep))
          : new ApiResponse(Response.error(404, "NotFound", "No such resource"), Map.of());
    }
    Response r;
    // a download keeps a dataset for long: leave some for other requests
    boolean limited = download && options.downloadLimit() != 0;
    if (limited && !downloads.tryAcquire()) {
      return new ApiResponse(
          Response.error(503, "ServiceUnavailable", "Too many downloads at the moment"),
          Map.of("Retry-After", RETRY_AFTER));
    }
    try {
      if (method.equals("POST")) {
        String text = body(request); // read before a dataset is taken
        String base = base(request);
        r = pool.use(api -> api.download(text, base));
      } else {
        String resource = path, base = base(request);
        r = pool.use(api -> api.handle(resource, request.query(), base));
      }
    } catch (ApiException e) {
      r = Response.error(e.status, e.code, e.getMessage());
    } catch (SourceUnavailableException e) {
      // the source's failure is logged where it is opened
      return new ApiResponse(
          Response.error(
              503,
              "ServiceUnavailable",
              "The data of " + e.layer() + " cannot be read at the moment"),
          Map.of("Retry-After", RETRY_AFTER));
    } catch (RuntimeException e) {
      // the details may name files, tables or connection settings: log them, do not send them
      LOG.log(System.Logger.Level.ERROR, "Request failed: " + path, e);
      r = Response.error(500, "ServerError", "The request could not be processed");
    } finally {
      if (limited) downloads.release();
    }
    return new ApiResponse(r, Map.of());
  }

  /** The URL that links start with, without a trailing slash. */
  private String base(ApiRequest request) {
    String base = options.baseUrl() != null ? options.baseUrl() : request.baseUrl();
    return base.replaceAll("/+$", "");
  }

  private static String body(ApiRequest request) {
    if (request.body() == null) return "";
    try {
      byte[] bytes = request.body().readNBytes(MAX_BODY + 1);
      if (bytes.length > MAX_BODY) {
        throw new ApiException(413, "ContentTooLarge", "The request body is too large");
      }
      return new String(bytes, StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
