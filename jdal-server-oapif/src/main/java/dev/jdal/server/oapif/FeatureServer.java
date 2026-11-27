package dev.jdal.server.oapif;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.jdal.core.Dataset;
import dev.jdal.json.Json;
import dev.jdal.json.JsonObject;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * A read only OGC API - Features (Part 1: Core, GeoJSON) service over the layers of a dataset, on
 * the JDK's HTTP server.
 *
 * <p>The dataset stays the caller's: close it after the server. Layers are not thread safe, so
 * requests take turns reading from it.
 */
public final class FeatureServer implements AutoCloseable {

  private static final System.Logger LOG = System.getLogger(FeatureServer.class.getName());
  private static final Pattern HOST = Pattern.compile("[A-Za-z0-9._-]+(:\\d+)?|\\[[0-9a-fA-F:.]+](:\\d+)?");

  private final HttpServer http;
  private final ExecutorService executor;
  private final ServerOptions options;
  private final Api api;

  private FeatureServer(HttpServer http, ServerOptions options, Api api) {
    this.http = http;
    this.options = options;
    this.api = api;
    this.executor = Executors.newVirtualThreadPerTaskExecutor();
  }

  /**
   * Starts serving the layers of {@code dataset}. Layers that cannot be served (unknown or
   * untransformable CRS) are left out with a warning.
   *
   * @throws IOException if the address cannot be bound
   */
  public static FeatureServer start(Dataset dataset, ServerOptions options) throws IOException {
    Api api = new Api(dataset, options);
    HttpServer http = HttpServer.create(new InetSocketAddress(options.host(), options.port()), 0);
    FeatureServer server = new FeatureServer(http, options, api);
    http.createContext("/", server::handle);
    http.setExecutor(server.executor);
    http.start();
    return server;
  }

  /** The address of the landing page, with the port actually bound. */
  public URI uri() {
    String host = options.host().contains(":") ? "[" + options.host() + "]" : options.host();
    return URI.create("http://" + host + ":" + http.getAddress().getPort() + "/");
  }

  /** Ids of the collections that are served. */
  public java.util.List<String> collections() {
    return api.collectionIds();
  }

  private void handle(HttpExchange exchange) {
    try (exchange) {
      Response r;
      String method = exchange.getRequestMethod();
      if (options.cors()) {
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
      }
      if (!method.equals("GET") && !method.equals("HEAD")) {
        exchange.getResponseHeaders().set("Allow", "GET, HEAD");
        r = Response.error(405, "MethodNotAllowed", "Only GET and HEAD are supported");
      } else {
        try {
          URI uri = exchange.getRequestURI();
          r = api.handle(uri.getRawPath(), uri.getRawQuery(), baseUrl(exchange));
        } catch (ApiException e) {
          r = Response.error(e.status, e.code, e.getMessage());
        } catch (RuntimeException e) {
          // the details may name files, tables or connection settings: log them, do not send them
          LOG.log(System.Logger.Level.ERROR, "Request failed: " + exchange.getRequestURI(), e);
          r = Response.error(500, "ServerError", "The request could not be processed");
        }
      }
      send(exchange, r, method.equals("HEAD"));
    } catch (IOException | UncheckedIOException e) {
      LOG.log(System.Logger.Level.DEBUG, "Client went away", e);
    }
  }

  private static void send(HttpExchange exchange, Response r, boolean head) throws IOException {
    byte[] body = Json.write(r.body()).getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", r.contentType());
    if (r.crs() != null) {
      exchange.getResponseHeaders().set("Content-Crs", "<" + r.crs() + ">");
    }
    exchange.sendResponseHeaders(r.status(), head ? -1 : body.length);
    if (!head) {
      try (OutputStream out = exchange.getResponseBody()) {
        out.write(body);
      }
    }
  }

  /** The URL that links start with, without a trailing slash. */
  private String baseUrl(HttpExchange exchange) {
    if (options.baseUrl() != null) return options.baseUrl().replaceAll("/+$", "");
    String host = exchange.getRequestHeaders().getFirst("Host");
    if (host != null && HOST.matcher(host).matches()) return "http://" + host;
    return uri().toString().replaceAll("/+$", "");
  }

  @Override
  public void close() {
    http.stop(0);
    executor.close();
  }

  /** {@code crs} is the URI of the CRS of the coordinates, or null if there are none. */
  record Response(int status, String contentType, JsonObject body, String crs) {
    static final String JSON = "application/json";
    static final String GEOJSON = "application/geo+json";

    static Response json(JsonObject body) {
      return new Response(200, JSON, body, null);
    }

    static Response error(int status, String code, String description) {
      return new Response(
          status,
          JSON,
          JsonObject.builder().put("code", code).put("description", description).build(),
          null);
    }
  }

  static final class ApiException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    final int status;
    final String code;

    ApiException(int status, String code, String message) {
      super(message);
      this.status = status;
      this.code = code;
    }

    static ApiException badParameter(String message) {
      return new ApiException(400, "InvalidParameterValue", message);
    }

    static ApiException notFound(String message) {
      return new ApiException(404, "NotFound", message);
    }
  }
}
