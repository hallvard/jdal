package dev.jdal.server.oapif;

import java.io.InputStream;
import java.util.Objects;

/**
 * An HTTP request, as {@link FeatureApi} needs it from whatever received it.
 *
 * @param method {@code GET}, {@code HEAD}, {@code POST}, ...
 * @param path below the place where the API is mounted, still percent encoded, e.g. {@code
 *     /collections/roads/items}; empty or {@code /} for the landing page
 * @param query the query string without {@code ?}, still percent encoded, or null
 * @param baseUrl the public URL of the place where the API is mounted, which links start with; {@code
 *     ServerOptions.baseUrl} overrides it
 * @param body the request body, or null
 */
public record ApiRequest(
    String method, String path, String query, String baseUrl, InputStream body) {

  public ApiRequest {
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(path, "path");
    Objects.requireNonNull(baseUrl, "baseUrl");
  }

  public static ApiRequest get(String path, String query, String baseUrl) {
    return new ApiRequest("GET", path, query, baseUrl, null);
  }
}
