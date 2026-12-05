package dev.jdal.server.oapif;

import dev.jdal.json.JsonObject;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * What a resource answers with.
 *
 * @param crs the URI of the CRS of the coordinates, or null if there are none
 * @param file sent instead of {@code body}, and then removed; or null
 * @param bytes sent instead of {@code body}, or null
 */
record Response(
    int status, String contentType, JsonObject body, String crs, Path file, byte[] bytes) {
  static final String JSON = "application/json";
  static final String GEOJSON = "application/geo+json";
  static final String SVG = "image/svg+xml";
  static final String HTML = "text/html";

  Response(int status, String contentType, JsonObject body, String crs) {
    this(status, contentType, body, crs, null, null);
  }

  static Response file(String contentType, Path file, String crs) {
    return new Response(200, contentType, null, crs, file, null);
  }

  static Response bytes(String contentType, byte[] bytes) {
    return new Response(200, contentType, null, null, null, bytes);
  }

  static Response text(String contentType, String text) {
    return bytes(contentType + ";charset=utf-8", text.getBytes(StandardCharsets.UTF_8));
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
