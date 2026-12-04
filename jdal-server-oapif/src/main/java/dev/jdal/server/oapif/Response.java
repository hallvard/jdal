package dev.jdal.server.oapif;

import dev.jdal.json.JsonObject;
import java.nio.file.Path;

/**
 * What a resource answers with.
 *
 * @param crs the URI of the CRS of the coordinates, or null if there are none
 * @param file sent instead of {@code body}, and then removed; or null
 */
record Response(int status, String contentType, JsonObject body, String crs, Path file) {
  static final String JSON = "application/json";
  static final String GEOJSON = "application/geo+json";

  Response(int status, String contentType, JsonObject body, String crs) {
    this(status, contentType, body, crs, null);
  }

  static Response file(String contentType, Path file, String crs) {
    return new Response(200, contentType, null, crs, file);
  }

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
