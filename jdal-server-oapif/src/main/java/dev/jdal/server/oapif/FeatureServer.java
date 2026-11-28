package dev.jdal.server.oapif;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.jdal.core.Dataset;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * {@link FeatureApi} on the JDK's HTTP server, mounted at the root.
 *
 * <p>A dataset given to {@link #start(Dataset, ServerOptions)} stays the caller's: close it after
 * the server.
 */
public final class FeatureServer implements AutoCloseable {

  private static final System.Logger LOG = System.getLogger(FeatureServer.class.getName());
  private static final Pattern HOST =
      Pattern.compile("[A-Za-z0-9._-]+(:\\d+)?|\\[[0-9a-fA-F:.]+](:\\d+)?");

  private final HttpServer http;
  private final ExecutorService executor;
  private final ServerOptions options;
  private final FeatureApi api;

  private FeatureServer(HttpServer http, ServerOptions options, FeatureApi api) {
    this.http = http;
    this.options = options;
    this.api = api;
    this.executor = Executors.newVirtualThreadPerTaskExecutor();
  }

  /**
   * Starts serving the layers of {@code dataset}, see {@link FeatureApi}.
   *
   * @throws IOException if the address cannot be bound
   */
  public static FeatureServer start(Dataset dataset, ServerOptions options) throws IOException {
    return start(new FeatureApi(dataset, options), options);
  }

  /**
   * Starts serving datasets that are opened as needed, see {@link FeatureApi}.
   *
   * @throws IOException if the address cannot be bound
   */
  public static FeatureServer start(Supplier<Dataset> datasets, ServerOptions options)
      throws IOException {
    return start(new FeatureApi(datasets, options), options);
  }

  private static FeatureServer start(FeatureApi api, ServerOptions options) throws IOException {
    HttpServer http;
    try {
      http = HttpServer.create(new InetSocketAddress(options.host(), options.port()), 0);
    } catch (IOException e) {
      api.close();
      throw e;
    }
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
    return api.collections();
  }

  private void handle(HttpExchange exchange) {
    try (exchange) {
      String method = exchange.getRequestMethod();
      var headers = exchange.getResponseHeaders();
      if (options.cors()) {
        headers.set("Access-Control-Allow-Origin", "*");
        headers.set("Access-Control-Expose-Headers", "Content-Crs, Content-Disposition");
        if (method.equals("OPTIONS")) {
          headers.set("Access-Control-Allow-Methods", "GET, HEAD, POST, OPTIONS");
          headers.set("Access-Control-Allow-Headers", "Content-Type");
          exchange.sendResponseHeaders(204, -1);
          return;
        }
      }
      URI uri = exchange.getRequestURI();
      ApiRequest request =
          new ApiRequest(
              method,
              uri.getRawPath(),
              uri.getRawQuery(),
              baseUrl(exchange),
              exchange.getRequestBody());
      try (ApiResponse response = api.handle(request)) {
        response.headers().forEach(headers::set);
        boolean head = method.equals("HEAD");
        exchange.sendResponseHeaders(response.status(), head ? -1 : response.length());
        if (!head) {
          try (OutputStream out = exchange.getResponseBody()) {
            response.writeTo(out);
          }
        }
      }
    } catch (IOException | UncheckedIOException e) {
      LOG.log(System.Logger.Level.DEBUG, "Client went away", e);
    }
  }

  /** The address the client used, as far as it can be trusted. */
  private String baseUrl(HttpExchange exchange) {
    String host = exchange.getRequestHeaders().getFirst("Host");
    if (host != null && HOST.matcher(host).matches()) return "http://" + host;
    return uri().toString();
  }

  @Override
  public void close() {
    http.stop(0);
    executor.close();
    api.close();
  }
}
