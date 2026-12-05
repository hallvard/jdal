package dev.jdal.server.oapif;

import dev.jdal.srs.SpatialReference;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * @param downloadLimit the most features in one download, {@link #UNLIMITED} (the default) for any
 *     number, or 0 for no downloads
 * @param connections the most datasets open at once, and so requests reading at once, when the API
 *     opens them itself
 * @param concurrentDownloads the most downloads being written at once
 * @param links the relations between collections: by collection, then by the name of the property
 *     that items give the link in
 * @param descriptions titles and descriptions of collections and their properties, by collection
 * @param areaSimplification how much the polygon of a download is simplified before the store is
 *     asked, see {@link dev.jdal.ops.Polygons#outerHull}: below 1 the fraction of vertices to keep, above 1
 *     the number to aim at, 0 (the default) or 1 not at all. What is downloaded does not depend on it
 * @param areas the kinds of areas that a download can name instead of giving a polygon, by the word
 *     that {@code area-name} starts with
 * @param maps styles and background of pictures and the HTML view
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
    int concurrentDownloads,
    Map<String, Map<String, LinkDefinition>> links,
    Map<String, CollectionDescription> descriptions,
    double areaSimplification,
    Map<String, AreaDefinition> areas,
    MapOptions maps) {

  /** A {@link #downloadLimit} that does not limit. */
  public static final long UNLIMITED = -1;
  public static final int DEFAULT_CONNECTIONS = 8;
  public static final int DEFAULT_CONCURRENT_DOWNLOADS = 2;

  public ServerOptions {
    if (downloadLimit < UNLIMITED) {
      throw new IllegalArgumentException("Negative download limit");
    }
    if (!(areaSimplification >= 0) || Double.isInfinite(areaSimplification)) {
      throw new IllegalArgumentException("areaSimplification must be a number, not negative");
    }
    if (connections < 1 || concurrentDownloads < 1) {
      throw new IllegalArgumentException("At least one connection and one download are needed");
    }
    Objects.requireNonNull(host, "host");
    Objects.requireNonNull(title, "title");
    Objects.requireNonNull(maps, "maps");
    layers = List.copyOf(layers);
    var copy = new LinkedHashMap<String, Map<String, LinkDefinition>>();
    links.forEach((k, v) -> copy.put(k, Collections.unmodifiableMap(new LinkedHashMap<>(v))));
    links = Collections.unmodifiableMap(copy);
    descriptions = Collections.unmodifiableMap(new LinkedHashMap<>(descriptions));
    areas = Collections.unmodifiableMap(new LinkedHashMap<>(areas));
    for (String type : areas.keySet()) {
      if (type.isBlank() || type.contains(":") || type.contains(",")) {
        throw new IllegalArgumentException("A kind of area needs a name without : and ,: " + type);
      }
    }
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
        UNLIMITED,
        DEFAULT_CONNECTIONS,
        DEFAULT_CONCURRENT_DOWNLOADS,
        Map.of(),
        Map.of(),
        0,
        Map.of(),
        MapOptions.DEFAULT);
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
        concurrentDownloads, links, descriptions, areaSimplification, areas, maps);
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
        concurrentDownloads, links, descriptions, areaSimplification, areas, maps);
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
        concurrentDownloads, links, descriptions, areaSimplification, areas, maps);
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
        concurrentDownloads, links, descriptions, areaSimplification, areas, maps);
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
        concurrentDownloads, links, descriptions, areaSimplification, areas, maps);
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
        concurrentDownloads, links, descriptions, areaSimplification, areas, maps);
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
        concurrentDownloads, links, descriptions, areaSimplification, areas, maps);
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
        concurrentDownloads, links, descriptions, areaSimplification, areas, maps);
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
        concurrentDownloads, links, descriptions, areaSimplification, areas, maps);
  }

  public ServerOptions withConnections(int value) {
    return new ServerOptions(
        host, port, baseUrl, cors, sourceSrs, layers, title, crs, downloadLimit, value,
        concurrentDownloads, links, descriptions, areaSimplification, areas, maps);
  }

  public ServerOptions withConcurrentDownloads(int value) {
    return new ServerOptions(
        host, port, baseUrl, cors, sourceSrs, layers, title, crs, downloadLimit, connections, value, links, descriptions, areaSimplification, areas, maps);
  }

  public ServerOptions withLinks(Map<String, Map<String, LinkDefinition>> value) {
    return new ServerOptions(
        host,
        port,
        baseUrl,
        cors,
        sourceSrs,
        layers,
        title,
        crs,
        downloadLimit,
        connections,
        concurrentDownloads,
        value, descriptions, areaSimplification, areas, maps);
  }

  public ServerOptions withDescriptions(Map<String, CollectionDescription> value) {
    return new ServerOptions(
        host,
        port,
        baseUrl,
        cors,
        sourceSrs,
        layers,
        title,
        crs,
        downloadLimit,
        connections,
        concurrentDownloads,
        links,
        value, areaSimplification, areas, maps);
  }

  public ServerOptions withAreaSimplification(double value) {
    return new ServerOptions(
        host,
        port,
        baseUrl,
        cors,
        sourceSrs,
        layers,
        title,
        crs,
        downloadLimit,
        connections,
        concurrentDownloads,
        links,
        descriptions,
        value,
        areas, maps);
  }

  public ServerOptions withAreas(Map<String, AreaDefinition> value) {
    return new ServerOptions(
        host,
        port,
        baseUrl,
        cors,
        sourceSrs,
        layers,
        title,
        crs,
        downloadLimit,
        connections,
        concurrentDownloads,
        links,
        descriptions,
        areaSimplification,
        value, maps);
  }

  public ServerOptions withMaps(MapOptions value) {
    return new ServerOptions(
        host,
        port,
        baseUrl,
        cors,
        sourceSrs,
        layers,
        title,
        crs,
        downloadLimit,
        connections,
        concurrentDownloads,
        links,
        descriptions,
        areaSimplification,
        areas,
        value);
  }
}
