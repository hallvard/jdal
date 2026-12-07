package dev.jdal.server.oapif;

import dev.jdal.core.Dataset;
import dev.jdal.core.Diagnostics;
import dev.jdal.core.JdalException;
import dev.jdal.core.Layer;
import dev.jdal.core.Query;
import dev.jdal.driver.geojson.GeoJson;
import dev.jdal.feature.Feature;
import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.GeomFieldDefn;
import dev.jdal.geom.Envelope;
import dev.jdal.geom.Geometry;
import dev.jdal.json.Json;
import dev.jdal.json.JsonArray;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonValue;
import dev.jdal.srs.SpatialReference;
import dev.jdal.srs.TransformException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** The resources of the API, independent of the HTTP server. */
final class Api {

  static final int DEFAULT_LIMIT = 10;
  static final int MAX_LIMIT = 10_000;

  private static final String CONF = "http://www.opengis.net/spec/ogcapi-features-1/1.0/conf/";
  private static final String CONF_CRS =
      "http://www.opengis.net/spec/ogcapi-features-2/1.0/conf/crs";
  static final Set<String> ITEMS_PARAMETERS =
      Set.of("f", "limit", "offset", "bbox", "bbox-crs", "datetime", "crs");
  private static final String CONF_FILTER =
      "http://www.opengis.net/spec/ogcapi-features-3/1.0/conf/";
  private static final String QUERYABLES_REL =
      "http://www.opengis.net/def/rel/ogc/1.0/queryables";
  private static final String SCHEMA_REL = "http://www.opengis.net/def/rel/ogc/1.0/schema";
  private static final String SCHEMA = "application/schema+json";
  private static final String OPENAPI = "application/vnd.oai.openapi+json;version=3.0";

  private final Dataset dataset;
  private final ServerOptions options;
  private final Areas areas;
  private final Maps maps;
  private final Map<String, Collection> collections = new LinkedHashMap<>();
  private final Map<String, Optional<Envelope>> extents;

  /**
   * @param extents the collections' extents, shared between those who read the same data
   */
  Api(
      Dataset dataset,
      ServerOptions options,
      Map<String, Optional<Envelope>> extents,
      Areas areas,
      Maps maps) {
    this.areas = areas;
    this.maps = maps;
    this.extents = extents;
    this.dataset = dataset;
    this.options = options;
    List<Layer> layers =
        options.layers().isEmpty()
            ? dataset.layers()
            : options.layers().stream().map(dataset::requireLayer).toList();
    for (Layer layer : layers) {
      // a table that only pairs ids is no collection
      if (pairsIds(layer.name())) continue;
      try {
        Collection c = collection(layer);
        collections.put(c.id(), c);
      } catch (RuntimeException e) {
        Diagnostics.warn("Layer " + layer.name() + " is not served: " + e.getMessage());
      }
    }
    if (collections.isEmpty()) throw new JdalException("No layer can be served");
    Links.resolve(dataset, options.links(), collections);
    describe(options.descriptions());
    // read now, so that mistakes show at the start
    options
        .maps()
        .styles()
        .keySet()
        .forEach(
            id -> {
              Collection c = collections.get(id);
              if (c != null) maps.styles(c);
              else Diagnostics.warn("The styles of " + id + " are left out: no such collection");
            });
  }

  /** Gives the collections their titles and descriptions; what does not exist is left out. */
  private void describe(Map<String, CollectionDescription> descriptions) {
    descriptions.forEach(
        (id, description) -> {
          Collection c = collections.get(id);
          if (c == null) {
            Diagnostics.warn("The description of " + id + " is left out: there is no such collection");
            return;
          }
          Set<String> names = Schemas.propertyNames(c);
          for (String name : description.properties().keySet()) {
            if (!names.contains(name)) {
              Diagnostics.warn(
                  "The description of property " + name + " of " + id
                      + " is left out: there is no such property");
            }
          }
          c.description(description);
        });
  }

  private boolean pairsIds(String layer) {
    return options.links().values().stream()
        .flatMap(links -> links.values().stream())
        .anyMatch(l -> l.through() != null && l.through().table().equalsIgnoreCase(layer));
  }

  private Collection collection(Layer layer) {
    if (layer.type().geomFields().isEmpty()) return new Collection(layer, null, options.crs(), extents);
    SpatialReference srs =
        options.sourceSrs() != null ? options.sourceSrs() : layer.type().srs();
    if (srs != null) {
      Collection c = new Collection(layer, srs, options.crs(), extents);
      c.extent(); // fails now, not on a request, if the extent cannot be transformed
      return c;
    }
    Envelope e = layer.extent().orElse(Envelope.EMPTY);
    if (!e.isEmpty()
        && (e.minX() < -180 || e.maxX() > 180 || e.minY() < -90 || e.maxY() > 90)) {
      throw new JdalException(
          "it has no CRS and its coordinates are not longitude/latitude; give the source CRS");
    }
    Diagnostics.warn(
        "Layer " + layer.name() + " has no CRS: its coordinates are served as longitude/latitude");
    return new Collection(layer, null, options.crs(), extents);
  }

  List<String> collectionIds() {
    return List.copyOf(collections.keySet());
  }

  /** One request at a time: layers are not thread safe. */
  Response handle(String rawPath, String rawQuery, String base) {
    List<String> path = new ArrayList<>();
    for (String s : rawPath.split("/")) {
      if (!s.isEmpty()) path.add(decode(s.replace("+", "%2B")));
    }
    Map<String, String> params = parameters(rawQuery);
    boolean features =
        path.size() >= 3 && path.getFirst().equals("collections") && path.get(2).equals("items");
    // the items and download resources know which parameters they take
    boolean download = path.size() == 1 && path.getFirst().equals("download") && downloads();
    // a download has formats of its own
    String f = params.get("f");
    // features can also be drawn, and shown on a map
    boolean picture = features && "svg".equals(f) && path.size() <= 4;
    boolean page = features && "html".equals(f) && path.size() == 3;
    // the map of several collections is only a page
    boolean map = path.size() == 1 && path.getFirst().equals("map");
    if (map && f != null && !f.equals("html")) {
      throw ApiException.badParameter("Unsupported format: " + f);
    }
    if (!download && !map && f != null && !f.equals("json") && !f.equals("geojson")
        && !picture && !page) {
      throw ApiException.badParameter("Unsupported format: " + f);
    }
    boolean legend =
        path.size() == 3 && path.getFirst().equals("collections") && path.get(2).equals("legend");
    if (!features && !download && !legend && !map) allow(params, Set.of("f"));
    if (download) return download(Download.of(params, collections, areas), base);

    if (path.isEmpty()) return landingPage(base);
    if (map) return map(params, base);
    switch (path.getFirst()) {
      case "conformance" -> {
        if (path.size() == 1) return conformance();
      }
      case "api" -> {
        if (path.size() == 1) return new Response(200, OPENAPI, openApi(base), null);
      }
      case "collections" -> {
        if (path.size() == 1) return collections(base);
        Collection c = collections.get(path.get(1));
        if (c == null) throw ApiException.notFound("No collection " + path.get(1));
        if (path.size() == 2) return Response.json(describe(c, base));
        if (path.size() == 3 && path.get(2).equals("queryables")) {
          return new Response(200, SCHEMA, queryables(c, base), null);
        }
        if (path.size() == 3 && path.get(2).equals("schema")) {
          return new Response(
              200,
              SCHEMA,
              Schemas.collection(c, collectionUrl(c, base) + "/schema"),
              null);
        }
        if (legend) return legend(c, params);
        if (path.get(2).equals("items")) {
          if (picture) {
            if (!c.hasGeometry()) {
              throw ApiException.badParameter(c.id() + " has no geometry to draw");
            }
            // ids in the document must differ from those of others in the same page
            String prefix = "m" + Integer.toHexString(Objects.hash(rawPath, rawQuery)) + "-";
            return path.size() == 3
                ? picture(c, params, prefix)
                : picture(c, path.get(3), params, prefix);
          }
          if (page) return page(c, params, base);
          if (path.size() == 3) return items(c, params, rawQuery, base);
          if (path.size() == 4) return item(c, path.get(3), params, base);
        }
      }
      default -> {}
    }
    throw ApiException.notFound("No such resource");
  }

  /** A download described by the body of a POST request. */
  Response download(String body, String base) {
    if (!downloads()) throw ApiException.notFound("No such resource");
    JsonValue json;
    try {
      json = Json.parse(body);
    } catch (dev.jdal.json.JsonException e) {
      throw ApiException.badParameter("The request body is not JSON");
    }
    if (!(json instanceof JsonObject o)) {
      throw ApiException.badParameter("The request body must be a JSON object");
    }
    return download(Download.of(o, collections, areas), base);
  }

  private boolean downloads() {
    return options.downloadLimit() != 0 && dev.jdal.core.Jdal.driver("GPKG").isPresent();
  }

  private Response download(Download download, String base) {
    Path file = download.write(dataset, options, options.downloadLimit(), base);
    String crs = null;
    if (download.format() == Download.Format.GEOJSON) {
      crs = download.target() != null ? download.target().uri() : Crs.CRS84.uri();
    }
    return Response.file(download.format().mediaType, file, crs);
  }

  // ------------------------------------------------------------------ metadata

  private Response landingPage(String base) {
    List<JsonValue> links =
        new ArrayList<>(
            List.of(
                link(base + "/", "self", Response.JSON),
                link(base + "/api", "service-desc", OPENAPI),
                link(base + "/conformance", "conformance", Response.JSON),
                link(base + "/collections", "data", Response.JSON)));
    if (!styled().isEmpty()) links.add(link(base + "/map", "alternate", Response.HTML));
    if (downloads()) links.add(link(base + "/download", "enclosure", Download.MEDIA_TYPE));
    return Response.json(
        JsonObject.builder()
            .put("title", options.title())
            .put("links", new JsonArray(links))
            .build());
  }

  private static Response conformance() {
    return Response.json(
        JsonObject.builder()
            .put(
                "conformsTo",
                Json.of(
                    List.of(
                        CONF + "core",
                        CONF + "geojson",
                        CONF + "oas30",
                        CONF_CRS,
                        CONF_FILTER + "queryables",
                        CONF_FILTER + "queryables-query-parameters")))
            .build());
  }

  private Response collections(String base) {
    List<JsonValue> list = new ArrayList<>();
    for (Collection c : collections.values()) list.add(describe(c, base));
    return Response.json(
        JsonObject.builder()
            .put("links", array(link(base + "/collections", "self", Response.JSON)))
            .put("collections", new JsonArray(list))
            .build());
  }

  private JsonObject describe(Collection c, String base) {
    String url = collectionUrl(c, base);
    List<JsonValue> links =
        new ArrayList<>(
            List.of(
                link(url, "self", Response.JSON),
                link(url + "/items", "items", Response.GEOJSON),
                link(url + "/queryables", QUERYABLES_REL, SCHEMA),
                link(url + "/schema", SCHEMA_REL, SCHEMA)));
    if (c.hasGeometry()) links.add(link(url + "/items?f=html", "items", Response.HTML));
    JsonObject.Builder o =
        JsonObject.builder()
            .put("id", c.id())
            .put("title", c.title())
            .put("itemType", "feature")
            .put("links", new JsonArray(links))
            .put("crs", Json.of(c.crsUris()));
    if (c.description().description() != null) o.put("description", c.description().description());
    if (c.storageCrs() != null) o.put("storageCrs", c.storageCrs().uri());
    c.extent()
        .ifPresent(
            e ->
                o.put(
                    "extent",
                    Json.of(
                        Map.of(
                            "spatial",
                            Map.of(
                                "bbox",
                                List.of(List.of(e.minX(), e.minY(), e.maxX(), e.maxY())),
                                "crs",
                                Crs.CRS84.uri())))));
    return o.build();
  }

  /** The JSON Schema of what can be filtered on (OGC API - Features Part 3). */
  private static JsonObject queryables(Collection c, String base) {
    Map<String, Object> properties = new LinkedHashMap<>();
    for (FieldDefn field : c.queryables()) {
      Map<String, Object> schema = Schemas.property(field, field.name());
      Schemas.describe(schema, c.description().property(field.name()));
      properties.put(field.name(), schema);
    }
    for (Links.Link link : c.links()) {
      if (link.parameter()) {
        properties.put(link.name(), Map.of("title", link.name(), "type", "string"));
      }
    }
    // the geometry is queried with bbox; the schema describes it by format only, without a type
    if (c.hasGeometry()) {
      GeomFieldDefn g = c.layer().type().geomFields().getFirst();
      properties.putIfAbsent(
          g.name().isEmpty() ? "geometry" : g.name(),
          Map.of("x-ogc-role", "primary-geometry", "format", Schemas.geometryFormat(g.type())));
    }
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("$schema", "https://json-schema.org/draft/2020-12/schema");
    document.put("$id", collectionUrl(c, base) + "/queryables");
    document.put("type", "object");
    document.put("title", c.title());
    if (c.description().description() != null) {
      document.put("description", c.description().description());
    }
    document.put("properties", properties);
    document.put("additionalProperties", false);
    return (JsonObject) Json.of(document);
  }

  private JsonObject openApi(String base) {
    Map<String, Object> paths = new LinkedHashMap<>();
    paths.put("/", operation("Landing page"));
    paths.put("/conformance", operation("Conformance classes"));
    paths.put("/collections", operation("Collections"));
    paths.put("/collections/{collectionId}", operation("A collection", path("collectionId")));
    paths.put(
        "/collections/{collectionId}/queryables",
        operation("Queryables of a collection", path("collectionId")));
    paths.put(
        "/collections/{collectionId}/schema",
        operation("Schema of a collection's features", path("collectionId")));
    for (Collection c : collections.values()) {
      paths.put("/collections/" + encodeSegment(c.id()) + "/items", itemsOperation(c));
    }
    paths.put(
        "/collections/{collectionId}/items/{featureId}",
        operation(
            "A feature",
            path("collectionId"),
            path("featureId"),
            query("crs", Map.of("type", "string", "format", "uri"))));
    paths.put(
        "/collections/{collectionId}/legend",
        operation(
            "Legend of a collection's style (SVG)",
            path("collectionId"),
            query("style", Map.of("type", "string")),
            query("scale-denominator", Map.of("type", "number"))));
    paths.put(
        "/map",
        operation(
            "Map page of several collections (HTML)",
            query("collections", Map.of("type", "array", "items", Map.of("type", "string"))),
            query("bbox", Map.of("type", "array", "items", Map.of("type", "number")))));
    if (downloads()) paths.put("/download", downloadOperations());
    return (JsonObject)
        Json.of(
            Map.of(
                "openapi", "3.0.3",
                "info", Map.of("title", options.title(), "version", "1.0.0"),
                "servers", List.of(Map.of("url", base)),
                "paths", paths));
  }

  private Map<String, Object> downloadOperations() {
    long limit = options.downloadLimit();
    String summary =
        "Features within an area as a GeoPackage or GeoJSON"
            + (limit == ServerOptions.UNLIMITED ? "" : ", at most " + limit);
    Map<String, Object> responses =
        Map.of(
            "200",
            Map.of(
                "description",
                summary,
                "content",
                Map.of(
                    Download.MEDIA_TYPE,
                    Map.of("schema", Map.of("type", "string", "format", "binary")),
                    Response.GEOJSON,
                    Map.of("schema", Map.of("type", "object")))));
    Map<String, Object> uri = Map.of("type", "string", "format", "uri");
    Map<String, Object> names = Map.of("type", "array", "items", Map.of("type", "string"));
    Map<String, Object> box =
        Map.of("type", "array", "minItems", 4, "maxItems", 4, "items", Map.of("type", "number"));
    Map<String, Object> format = Map.of("type", "string", "enum", List.of("gpkg", "geojson"));
    var properties = new LinkedHashMap<String, Object>();
    properties.put("collections", names);
    properties.put("bbox", box);
    properties.put("bbox-crs", uri);
    properties.put("area", Map.of("type", "object", "description", "GeoJSON (Multi)Polygon"));
    properties.put("area-crs", uri);
    properties.put("crs", uri);
    properties.put("expand", names);
    properties.put("f", format);
    var parameters = new ArrayList<Object>();
    parameters.add(query("collections", names));
    parameters.add(query("bbox", box));
    parameters.add(query("bbox-crs", uri));
    parameters.add(query("crs", uri));
    parameters.add(query("expand", names));
    parameters.add(query("f", format));
    if (!options.areas().isEmpty()) {
      Map<String, Object> areaNames = new LinkedHashMap<>(names);
      areaNames.put(
          "description",
          "Instead of bbox or area: areas as type:number or type:name, where type is "
              + String.join(" or ", options.areas().keySet()));
      properties.put("area-name", areaNames);
      parameters.add(query("area-name", areaNames));
    }
    Map<String, Object> body =
        Map.of("type", "object", "additionalProperties", false, "properties", properties);
    return Map.of(
        "get",
        Map.of(
            "summary",
            summary,
            "parameters",
            parameters,
            "responses",
            responses),
        "post",
        Map.of(
            "summary",
            summary,
            "requestBody",
            Map.of(
                "required", true,
                "content", Map.of(Response.JSON, Map.of("schema", body))),
            "responses",
            responses));
  }

  private static Map<String, Object> itemsOperation(Collection c) {
    List<Object> parameters = new ArrayList<>();
    parameters.add(
        query(
            "limit",
            Map.of(
                "type", "integer", "minimum", 1, "maximum", MAX_LIMIT, "default", DEFAULT_LIMIT)));
    parameters.add(query("offset", Map.of("type", "integer", "minimum", 0, "default", 0)));
    parameters.add(
        query(
            "bbox",
            Map.of(
                "type", "array", "minItems", 4, "maxItems", 6, "items",
                Map.of("type", "number"))));
    parameters.add(query("bbox-crs", Map.of("type", "string", "format", "uri")));
    parameters.add(query("crs", Map.of("type", "string", "format", "uri")));
    parameters.add(query("datetime", Map.of("type", "string")));
    if (c.hasGeometry()) {
      parameters.add(
          query("f", Map.of("type", "string", "enum", List.of("json", "html", "svg"))));
    }
    for (FieldDefn field : c.queryables()) {
      parameters.add(query(field.name(), Map.of("type", Schemas.type(field))));
    }
    for (Links.Link link : c.links()) {
      if (link.parameter()) parameters.add(query(link.name(), Map.of("type", "string")));
    }
    return operation("Features of " + c.id(), parameters.toArray());
  }

  private static Map<String, Object> operation(String summary, Object... parameters) {
    return Map.of(
        "get",
        Map.of(
            "summary",
            summary,
            "parameters",
            List.of(parameters),
            "responses",
            Map.of("200", Map.of("description", summary))));
  }

  private static Map<String, Object> path(String name) {
    return Map.of(
        "name", name, "in", "path", "required", true, "schema", Map.of("type", "string"));
  }

  private static Map<String, Object> query(String name, Map<String, Object> schema) {
    return Map.of(
        "name", name, "in", "query", "required", false, "style", "form", "explode", false,
        "schema", schema);
  }

  // ------------------------------------------------------------------ features

  /**
   * The features that the filtering parameters ask for.
   *
   * @param own the parameters of the resource, which are no filters
   */
  private Query filtered(Collection c, Map<String, String> params, Set<String> own) {
    Map<String, String> properties = new LinkedHashMap<>();
    Map<Links.Link, String> followed = new LinkedHashMap<>();
    for (var p : params.entrySet()) {
      if (own.contains(p.getKey())) continue;
      Optional<Links.Link> link = c.linkParameter(p.getKey());
      if (link.isPresent()) {
        followed.put(link.get(), p.getValue());
        continue;
      }
      if (c.queryable(p.getKey()).isEmpty()) {
        throw ApiException.badParameter("Unknown parameter: " + p.getKey());
      }
      properties.put(p.getKey(), p.getValue());
    }
    Query query = Query.ALL;
    String where = PropertyFilter.where(c.layer().type(), properties);
    if (where != null) query = query.withWhere(where);
    String datetime = params.get("datetime");
    if (datetime != null) {
      Predicate<Feature> p = Datetime.filter(datetime, c.layer().type());
      if (p != null) query = query.withFilter(p);
    }
    // texts must match exactly; the attribute filter above is for sources that preselect with it
    query = query.withValues(PropertyFilter.texts(c.layer().type(), properties));
    for (var link : followed.entrySet()) {
      String id = c.layer().idField().orElseThrow();
      query = query.withAnyOf(Map.of(id, link.getKey().related(link.getValue())));
    }
    return query;
  }

  private Response items(
      Collection c, Map<String, String> params, String rawQuery, String base) {
    int limit = (int) Math.min(integer(params, "limit", DEFAULT_LIMIT, 1), MAX_LIMIT);
    long offset = integer(params, "offset", 0, 0);
    Crs crs = crs(c, params, "crs");
    Crs bboxCrs = crs(c, params, "bbox-crs");
    Query query = filtered(c, params, ITEMS_PARAMETERS);
    String bbox = params.get("bbox");
    if (bbox != null) query = bbox(c, query, bbox, bboxCrs);

    // one feature more than asked for tells whether there is a next page
    List<Feature> page;
    try (Stream<Feature> s = c.layer().features(query.withLimit(limit + 1L), offset)) {
      page = s.toList();
    }
    boolean more = page.size() > limit;
    if (more) page = page.subList(0, limit);
    long matched = query.isUnrestricted() ? c.layer().count() : c.layer().count(query);

    String url = collectionUrl(c, base) + "/items";
    List<JsonValue> links = new ArrayList<>();
    links.add(link(url + (rawQuery == null ? "" : "?" + rawQuery), "self", Response.GEOJSON));
    links.add(link(collectionUrl(c, base), "collection", Response.JSON));
    if (more) links.add(link(pageUrl(url, params, limit, offset + limit), "next", Response.GEOJSON));
    if (offset > 0) {
      links.add(
          link(pageUrl(url, params, limit, Math.max(0, offset - limit)), "prev", Response.GEOJSON));
    }
    List<JsonValue> features = new ArrayList<>(page.size());
    for (Feature f : page) features.add(encode(c, f, crs, base));
    return new Response(
        200,
        Response.GEOJSON,
        JsonObject.builder()
            .put("type", "FeatureCollection")
            .put("features", new JsonArray(features))
            .put("links", new JsonArray(links))
            .put("timeStamp", Instant.now().truncatedTo(ChronoUnit.SECONDS).toString())
            .put("numberMatched", matched)
            .put("numberReturned", page.size())
            .build(),
        crs.uri());
  }

  private static final Set<String> PICTURE_PARAMETERS =
      Set.of("f", "limit", "bbox", "bbox-crs", "datetime", "width", "style");

  /** The features within a box, drawn. */
  private Response picture(Collection c, Map<String, String> params, String prefix) {
    // there are no pages of a picture, and it is always in Web Mercator
    for (String refused : List.of("offset", "crs")) {
      if (params.containsKey(refused)) {
        throw ApiException.badParameter(refused + " cannot be used with f=svg");
      }
    }
    int limit = (int) Math.min(integer(params, "limit", MAX_LIMIT, 1), MAX_LIMIT);
    int width = width(params, Maps.DEFAULT_WIDTH);
    Query query = filtered(c, params, PICTURE_PARAMETERS);
    Maps.View view = view(c, params, width);
    if (params.containsKey("bbox")) {
      Envelope reach = view.reach();
      query =
          restrict(
              c, query, Maps.MERCATOR_CRS, reach.minX(), reach.minY(), reach.maxX(), reach.maxY());
    }
    return Response.text(
        Response.SVG, maps.draw(c, query, view, limit, params.get("style"), prefix));
  }

  /** One feature, drawn. */
  private Response picture(
      Collection c, String id, Map<String, String> params, String prefix) {
    allow(params, Set.of("f", "bbox", "bbox-crs", "width", "style"));
    Feature feature = find(c, id).orElseThrow(() -> ApiException.notFound("No feature " + id));
    int width = width(params, Maps.ITEM_WIDTH);
    Maps.View view =
        params.containsKey("bbox") ? view(c, params, width) : Maps.around(c, feature, width);
    return Response.text(
        Response.SVG, maps.draw(c, feature, view, params.get("style"), prefix));
  }

  private static int width(Map<String, String> params, int fallback) {
    long width = integer(params, "width", fallback, 1);
    if (width > Maps.MAX_SIZE) {
      throw ApiException.badParameter("The width can be at most " + Maps.MAX_SIZE);
    }
    return (int) width;
  }

  /** What bbox says is to be seen; without it, where the data is. */
  private static Maps.View view(Collection c, Map<String, String> params, int width) {
    String text = params.get("bbox");
    Envelope box;
    SpatialReference srs;
    if (text != null) {
      Crs crs = crs(c, params, "bbox-crs");
      double[] v = box(text, crs);
      if (v[0] >= v[2]) {
        throw ApiException.badParameter("A picture cannot cross the antimeridian: " + text);
      }
      box = new Envelope(v[0], v[1], v[2], v[3]);
      srs = crs.srs();
    } else {
      box =
          c.extent()
              .filter(e -> !e.isEmpty())
              .orElse(new Envelope(-180, -85, 180, 85));
      // a single point has no size
      double pad = box.width() == 0 || box.height() == 0 ? 0.001 : 0;
      box =
          new Envelope(
              box.minX() - pad, box.minY() - pad, box.maxX() + pad, box.maxY() + pad);
      srs = SpatialReference.WGS84;
    }
    return Maps.View.of(Maps.mercator(box, srs), width);
  }

  private Response legend(Collection c, Map<String, String> params) {
    allow(params, Set.of("style", "scale-denominator"));
    double scale = Double.NaN;
    String text = params.get("scale-denominator");
    if (text != null) {
      try {
        scale = Double.parseDouble(text);
      } catch (NumberFormatException e) {
        throw ApiException.badParameter("scale-denominator must be a number: " + text);
      }
    }
    return Response.text(Response.SVG, maps.legend(c, params.get("style"), scale));
  }

  /** The map page of a collection. Its filters apply to what the page shows. */
  private Response page(Collection c, Map<String, String> params, String base) {
    if (!c.hasGeometry()) throw ApiException.badParameter(c.id() + " has no geometry to show");
    Set<String> own = Set.of("f", "limit", "offset", "bbox", "bbox-crs", "crs", "width", "style");
    // refuses what is no filter now, not in the page
    filtered(c, params, own);
    List<List<String>> filters = new ArrayList<>();
    params.forEach(
        (name, value) -> {
          if (!own.contains(name)) filters.add(List.of(name, value));
        });
    return mapPage(c.title(), List.of(c), filters, params, base);
  }

  /** The map page of several collections, those named drawn over each other in that order. */
  private Response map(Map<String, String> params, String base) {
    allow(params, Set.of("f", "collections", "bbox", "bbox-crs"));
    List<Collection> shown = new ArrayList<>();
    String names = params.get("collections");
    if (names == null) {
      shown.addAll(styled());
      if (shown.isEmpty()) {
        throw ApiException.badParameter("Say which collections to show: collections=a,b");
      }
    } else {
      for (String name : new LinkedHashSet<>(List.of(names.split(",")))) {
        Collection c = collections.get(name);
        if (c == null) throw ApiException.notFound("No collection " + name);
        if (!c.hasGeometry()) throw ApiException.badParameter(name + " has no geometry to show");
        shown.add(c);
      }
    }
    return mapPage(options.title(), shown, List.of(), params, base);
  }

  /** The collections with styles of their own, fills lowest and points on top, so as to be seen. */
  private List<Collection> styled() {
    return options.maps().styles().keySet().stream()
        .map(collections::get)
        .filter(c -> c != null && c.hasGeometry())
        .sorted(Comparator.comparingInt(maps::depth).reversed().thenComparing(Collection::id))
        .toList();
  }

  /**
   * @param shown the collections, the lowest first
   * @param filters field filters, applied to each of them
   */
  private Response mapPage(
      String title,
      List<Collection> shown,
      List<List<String>> filters,
      Map<String, String> params,
      String base) {
    String style = params.get("style");
    List<Map<String, Object>> layers = new ArrayList<>();
    for (Collection c : shown) {
      String url = collectionUrl(c, base);
      List<String> styles = new ArrayList<>(maps.styles(c).keySet());
      if (style != null && styles.remove(style)) styles.addFirst(style);
      Map<String, Object> layer = new LinkedHashMap<>();
      layer.put("title", c.title());
      layer.put("items", url + "/items");
      layer.put("legend", url + "/legend");
      layer.put("styles", styles);
      layer.put("filters", filters);
      layers.add(layer);
    }
    Envelope box = null;
    String text = params.get("bbox");
    if (text != null) {
      Crs crs = crs(shown.getFirst(), params, "bbox-crs");
      double[] v = box(text, crs);
      try {
        box =
            Collection.project(
                new Envelope(v[0], v[1], v[2], v[3]), crs.srs(), SpatialReference.WGS84);
      } catch (TransformException | IllegalArgumentException e) {
        throw ApiException.badParameter("bbox cannot be shown: " + text);
      }
    } else {
      for (Collection c : shown) {
        Envelope e = c.extent().orElse(Envelope.EMPTY);
        if (e.isEmpty()) continue;
        box = box == null ? e : box.union(e);
      }
    }
    Map<String, Object> config = new LinkedHashMap<>();
    config.put("layers", layers);
    config.put("background", maps.options().background());
    config.put("attribution", maps.options().attribution());
    config.put(
        "bbox",
        box == null ? null : List.of(box.minX(), box.minY(), box.maxX(), box.maxY()));
    return Response.text(Response.HTML, MapPage.page(base, title, config));
  }

  private Response item(Collection c, String id, Map<String, String> params, String base) {
    allow(params, Set.of("f", "crs"));
    Crs crs = crs(c, params, "crs");
    Feature f = find(c, id).orElseThrow(() -> ApiException.notFound("No feature " + id));
    String url = collectionUrl(c, base);
    JsonObject.Builder o = JsonObject.builder();
    encode(c, f, crs, base).members().forEach(o::put);
    o.put(
        "links",
        array(
            link(url + "/items/" + encodeSegment(id), "self", Response.GEOJSON),
            link(url, "collection", Response.JSON)));
    return new Response(200, Response.GEOJSON, o.build(), crs.uri());
  }

  /** The feature that an id in a URL names. */
  private static Optional<Feature> find(Collection c, String id) {
    Optional<String> field = c.layer().idField();
    if (field.isPresent()) return c.layer().featureByValue(field.get(), id);
    try {
      return c.layer().feature(Long.parseLong(id));
    } catch (NumberFormatException e) {
      return Optional.empty();
    }
  }

  private static Crs crs(Collection c, Map<String, String> params, String name) {
    String uri = params.get(name);
    if (uri == null) return Crs.CRS84;
    return c.crs(uri)
        .orElseThrow(() -> ApiException.badParameter("Unsupported " + name + ": " + uri));
  }

  /** A feature as items give it, with its links. */
  static JsonObject encode(Collection c, Feature f, Crs crs, String base) {
    Geometry g;
    try {
      g = c.geometry(f, crs);
    } catch (TransformException e) {
      throw outside(crs);
    }
    if (g != null && !g.isEmpty()) {
      Envelope e = g.envelope();
      if (!Double.isFinite(e.minX() + e.minY() + e.maxX() + e.maxY())) throw outside(crs);
    }
    Feature out = g == f.geometry() ? f : f.withGeometry(g);
    JsonObject json = GeoJson.feature(out);
    Optional<String> field = c.layer().idField();
    if (field.isEmpty() && c.links().isEmpty()) return json;
    Object id = field.map(name -> out.get(out.type().requireFieldIndex(name))).orElse(null);
    var members = new LinkedHashMap<>(json.members());
    if (field.isPresent()) {
      if (id == null) members.remove("id");
      else members.put("id", id instanceof Number n ? Json.of(n) : Json.of(id.toString()));
    } else if (out.hasFid()) {
      id = out.fid();
    }
    if (!c.links().isEmpty()) members.put("properties", links(c, out, id, members, base));
    return new JsonObject(members);
  }

  /** The properties of a feature, with its links after them. */
  private static JsonObject links(
      Collection c, Feature f, Object id, Map<String, JsonValue> members, String base) {
    var properties = new LinkedHashMap<String, JsonValue>();
    if (members.get("properties") instanceof JsonObject o) properties.putAll(o.members());
    for (Links.Link link : c.links()) {
      if (link.several()) continue; // one href cannot give it
      LinkDefinition definition = link.definition();
      Object value =
          definition.field() == null
              ? id
              : f.get(f.type().requireFieldIndex(definition.field()));
      if (value == null) continue;
      String items = collectionUrl(link.target(), base) + "/items";
      String href;
      if (definition.field() != null) {
        href = items + "/" + encodeSegment(value.toString());
      } else {
        String parameter =
            definition.inverseField() != null
                ? link.target().queryable(definition.inverseField()).orElseThrow().name()
                : Links.back(c, link);
        href = items + "?" + encodeSegment(parameter) + "=" + encodeSegment(value.toString());
      }
      String title = definition.title();
      if (title == null) {
        title = definition.field() != null ? value.toString() : link.target().id();
      }
      properties.put(
          link.name(), JsonObject.builder().put("title", title).put("href", href).build());
    }
    return new JsonObject(properties);
  }

  private static ApiException outside(Crs crs) {
    return ApiException.badParameter("The features cannot be expressed in " + crs.uri());
  }

  private static Query bbox(Collection c, Query query, String text, Crs crs) {
    double[] v = box(text, crs);
    try {
      return restrict(c, query, crs, v[0], v[1], v[2], v[3]);
    } catch (ApiException e) {
      throw ApiException.badParameter("bbox cannot be transformed: " + text);
    }
  }

  private static Query restrict(
      Collection c, Query query, Crs crs, double minX, double minY, double maxX, double maxY) {
    try {
      return c.restrict(query, crs.srs(), minX, minY, maxX, maxY);
    } catch (TransformException e) {
      throw ApiException.badParameter("The box cannot be transformed");
    }
  }

  /** The minimum and maximum x and y of a bbox parameter. */
  private static double[] box(String text, Crs crs) {
    String[] parts = text.split(",", -1);
    if (parts.length != 4 && parts.length != 6) {
      throw ApiException.badParameter("bbox needs 4 or 6 numbers: " + text);
    }
    double[] v = new double[parts.length];
    for (int i = 0; i < v.length; i++) {
      try {
        v[i] = Double.parseDouble(parts[i].strip());
      } catch (NumberFormatException e) {
        throw ApiException.badParameter("bbox needs numbers: " + text);
      }
      if (!Double.isFinite(v[i])) throw ApiException.badParameter("bbox needs numbers: " + text);
    }
    // with six numbers the third and sixth are elevations, which are not used
    int upper = v.length / 2;
    int x = crs.swap() ? 1 : 0;
    int y = 1 - x;
    double minX = v[x];
    double minY = v[y];
    double maxX = v[upper + x];
    double maxY = v[upper + y];
    if (minY > maxY) {
      throw ApiException.badParameter("bbox has its minimum above its maximum: " + text);
    }
    // only a box in longitude and latitude can cross the antimeridian
    if (minX > maxX && !crs.srs().isGeographic()) {
      throw ApiException.badParameter("bbox has its minimum above its maximum: " + text);
    }
    return new double[] {minX, minY, maxX, maxY};
  }

  // ------------------------------------------------------------------ helpers

  private static String collectionUrl(Collection c, String base) {
    return base + "/collections/" + encodeSegment(c.id());
  }

  private static String pageUrl(String url, Map<String, String> params, int limit, long offset) {
    Map<String, String> p = new LinkedHashMap<>(params);
    p.put("limit", Integer.toString(limit));
    p.put("offset", Long.toString(offset));
    List<String> parts = new ArrayList<>();
    p.forEach((k, v) -> parts.add(encodeSegment(k) + "=" + encodeSegment(v)));
    return url + "?" + String.join("&", parts);
  }

  private static String encodeSegment(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
  }

  private static String decode(String s) {
    try {
      return URLDecoder.decode(s, StandardCharsets.UTF_8);
    } catch (IllegalArgumentException e) {
      throw ApiException.badParameter("Invalid URL encoding: " + s);
    }
  }

  private static Map<String, String> parameters(String rawQuery) {
    Map<String, String> m = new LinkedHashMap<>();
    if (rawQuery == null) return m;
    for (String pair : rawQuery.split("&")) {
      if (pair.isEmpty()) continue;
      int eq = pair.indexOf('=');
      String name = decode(eq < 0 ? pair : pair.substring(0, eq));
      if (m.put(name, eq < 0 ? "" : decode(pair.substring(eq + 1))) != null) {
        throw ApiException.badParameter("Parameter given twice: " + name);
      }
    }
    return m;
  }

  /** The standard requires unknown parameters to be refused. */
  private static void allow(Map<String, String> params, Set<String> known) {
    for (String name : params.keySet()) {
      if (!known.contains(name)) throw ApiException.badParameter("Unknown parameter: " + name);
    }
  }

  private static long integer(Map<String, String> params, String name, long fallback, long min) {
    String v = params.get(name);
    if (v == null) return fallback;
    try {
      long n = Long.parseLong(v);
      if (n >= min) return n;
    } catch (NumberFormatException e) {
      // reported below
    }
    throw ApiException.badParameter(name + " must be an integer of at least " + min + ": " + v);
  }

  private static JsonObject link(String href, String rel, String type) {
    return JsonObject.builder().put("href", href).put("rel", rel).put("type", type).build();
  }

  private static JsonArray array(JsonValue... values) {
    return new JsonArray(List.of(values));
  }
}
