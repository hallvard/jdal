package dev.jdal.server.oapif;

import dev.jdal.srs.SpatialReference;
import java.util.List;
import java.util.Objects;

/**
 * How a {@link FeatureServer} listens and what it serves.
 *
 * @param host address to listen on; the default is the loopback address, so only this machine
 *     reaches the server
 * @param port port, or 0 for any free one
 * @param baseUrl public URL used in links (behind a proxy), or null to follow the request
 * @param cors whether web pages from other origins may read the responses
 * @param sourceSrs CRS of the data, overriding what the layers say, or null
 * @param layers names of the layers to serve; empty for all
 * @param title title of the service
 * @param crs EPSG reference systems offered in addition to the standard ones and the data's own
 * @param downloadLimit the most features in one download as GeoPackage; 0 for no downloads
 * @param connections the most datasets open at once, and so requests reading at once, when the API
 *     opens them itself
 * @param concurrentDownloads the most downloads being written at once
 */
public record ServerOptions(
    String host,
    int port,
    String baseUrl,
    boolean cors,
    SpatialReference sourceSrs,
    List<String> layers,
    String title,
    List<SpatialReference> crs,
    long downloadLimit,
    int connections,
    int concurrentDownloads) {

  public static final long DEFAULT_DOWNLOAD_LIMIT = 100_000;
  public static final int DEFAULT_CONNECTIONS = 8;
  public static final int DEFAULT_CONCURRENT_DOWNLOADS = 2;

  public ServerOptions {
    if (downloadLimit < 0) throw new IllegalArgumentException("Negative download limit");
    if (connections < 1 || concurrentDownloads < 1) {
      throw new IllegalArgumentException("At least one connection and one download are needed");
    }
    Objects.requireNonNull(host, "host");
    Objects.requireNonNull(title, "title");
    layers = List.copyOf(layers);
    crs = List.copyOf(crs);
    for (SpatialReference s : crs) {
      if (s.epsg() <= 0) throw new IllegalArgumentException("A served CRS needs an EPSG code: " + s);
    }
  }

  public static ServerOptions defaults() {
    return new ServerOptions(
        "127.0.0.1",
        8080,
        null,
        false,
        null,
        List.of(),
        "jdal features",
        List.of(),
        DEFAULT_DOWNLOAD_LIMIT,
        DEFAULT_CONNECTIONS,
        DEFAULT_CONCURRENT_DOWNLOADS);
  }

  public ServerOptions withHost(String value) {
    return new ServerOptions(
        value,
        port,
        baseUrl,
        cors,
        sourceSrs,
        layers,
        title,
        crs,
        downloadLimit,
        connections,
        concurrentDownloads);
  }

  public ServerOptions withPort(int value) {
    return new ServerOptions(
        host,
        value,
        baseUrl,
        cors,
        sourceSrs,
        layers,
        title,
        crs,
        downloadLimit,
        connections,
        concurrentDownloads);
  }

  public ServerOptions withBaseUrl(String value) {
    return new ServerOptions(
        host,
        port,
        value,
        cors,
        sourceSrs,
        layers,
        title,
        crs,
        downloadLimit,
        connections,
        concurrentDownloads);
  }

  public ServerOptions withCors(boolean value) {
    return new ServerOptions(
        host,
        port,
        baseUrl,
        value,
        sourceSrs,
        layers,
        title,
        crs,
        downloadLimit,
        connections,
        concurrentDownloads);
  }

  public ServerOptions withSourceSrs(SpatialReference value) {
    return new ServerOptions(
        host,
        port,
        baseUrl,
        cors,
        value,
        layers,
        title,
        crs,
        downloadLimit,
        connections,
        concurrentDownloads);
  }

  public ServerOptions withLayers(List<String> value) {
    return new ServerOptions(
        host,
        port,
        baseUrl,
        cors,
        sourceSrs,
        value,
        title,
        crs,
        downloadLimit,
        connections,
        concurrentDownloads);
  }

  public ServerOptions withTitle(String value) {
    return new ServerOptions(
        host,
        port,
        baseUrl,
        cors,
        sourceSrs,
        layers,
        value,
        crs,
        downloadLimit,
        connections,
        concurrentDownloads);
  }

  public ServerOptions withCrs(List<SpatialReference> value) {
    return new ServerOptions(
        host,
        port,
        baseUrl,
        cors,
        sourceSrs,
        layers,
        title,
        value,
        downloadLimit,
        connections,
        concurrentDownloads);
  }

  public ServerOptions withDownloadLimit(long value) {
    return new ServerOptions(
        host,
        port,
        baseUrl,
        cors,
        sourceSrs,
        layers,
        title,
        crs,
        value,
        connections,
        concurrentDownloads);
  }

  public ServerOptions withConnections(int value) {
    return new ServerOptions(
        host, port, baseUrl, cors, sourceSrs, layers, title, crs, downloadLimit, value,
        concurrentDownloads);
  }

  public ServerOptions withConcurrentDownloads(int value) {
    return new ServerOptions(
        host, port, baseUrl, cors, sourceSrs, layers, title, crs, downloadLimit, connections, value);
  }
}
