package dev.jdal.server.oapif;

import dev.jdal.core.Dataset;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * A read only OGC API - Features service (and downloads of an area as GeoPackage) over the layers of
 * a dataset, without a web server: whatever receives HTTP requests hands them to {@link #handle} and
 * sends back the response. {@link FeatureServer} does so with the JDK's server; the module {@code
 * jdal-server-oapif-jaxrs} does it in a Jakarta REST application.
 *
 * <p>Safe to call from several threads. Layers are not thread safe, so requests take turns reading
 * from the dataset, which stays the caller's: close it when the API is no longer used.
 *
 * <p>Of the {@link ServerOptions}, the address ({@code host}, {@code port}) and {@code cors} concern
 * only {@link FeatureServer}.
 */
public final class FeatureApi {

  /** Largest request body that is read. */
  private static final int MAX_BODY = 1_000_000;

  private static final System.Logger LOG = System.getLogger(FeatureApi.class.getName());

  private final Api api;
  private final ServerOptions options;

  /**
   * Layers that cannot be served (unknown or untransformable CRS) are left out with a warning.
   *
   * @throws dev.jdal.core.JdalException if no layer can be served
   */
  public FeatureApi(Dataset dataset, ServerOptions options) {
    this.api = new Api(dataset, options);
    this.options = options;
  }

  /** Ids of the collections that are served. */
  public List<String> collections() {
    return api.collectionIds();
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
    Response r;
    try {
      r =
          method.equals("POST")
              ? api.download(body(request))
              : api.handle(path, request.query(), base(request));
    } catch (ApiException e) {
      r = Response.error(e.status, e.code, e.getMessage());
    } catch (RuntimeException e) {
      // the details may name files, tables or connection settings: log them, do not send them
      LOG.log(System.Logger.Level.ERROR, "Request failed: " + path, e);
      r = Response.error(500, "ServerError", "The request could not be processed");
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
