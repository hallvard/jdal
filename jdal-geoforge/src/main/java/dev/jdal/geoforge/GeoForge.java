package dev.jdal.geoforge;

import dev.jdal.core.JdalException;
import dev.jdal.json.Json;
import dev.jdal.json.JsonObject;
import dev.jdal.json.JsonString;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Translates a GeoForge model into the configuration of a service over the database that is made
 * from the same model. The template says what the model cannot: where the database is, and how the
 * service is run.
 *
 * <pre>
 * {"model": "nadag.geoforge.json",
 *  "include": {"root-types": "no.ngu.nadag.**"},
 *  "exclude": {"types": "no.ngu.nadag.lab.**"},
 *  "title": "NADAG",
 *  "sources": [{"location": "${db.url}", "options": {"ACTIVE_SCHEMA": "grunnundersokelser"}}]}
 * </pre>
 *
 * {@code model} (relative to the template) can be given by the caller instead; {@code include} and
 * {@code exclude} limit the types (see {@link Scope}). The other members are copied.
 */
public final class GeoForge {

  private GeoForge() {}

  /**
   * @param config the configuration, as JSON text for people to read
   * @param notes what the model asks for that the configuration leaves out
   */
  public record Result(String config, List<String> notes) {}

  /**
   * @param template the template file
   * @param model the compiled model ({@code .geoforge.json}), or null for the one the template names
   */
  public static Result translate(Path template, Path model) {
    JsonObject t;
    try {
      t = (JsonObject) Json.parse(Files.readString(template, StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new JdalException("Cannot read the template " + template + ": " + e.getMessage());
    } catch (ClassCastException e) {
      throw new JdalException("The template " + template + " must be an object");
    }
    if (model == null) {
      if (!(t.path("model") instanceof JsonString m)) {
        throw new JdalException("The template names no model, and none was given");
      }
      Path parent = template.toAbsolutePath().getParent();
      model = parent == null ? Path.of(m.value()) : parent.resolve(m.value());
    }
    return translate(t, GeoForgeModel.read(model));
  }

  /** As {@link #translate(Path, Path)}, for a model and template that are already read. */
  public static Result translate(JsonObject template, GeoForgeModel model) {
    ServiceModel service = new Binder(model, Scope.read(template)).bind();
    return new Result(JdalConfig.pretty(JdalConfig.write(service, template)), service.notes());
  }

  /** What the model says about the service, for writers of other configurations. */
  public static ServiceModel bind(GeoForgeModel model, JsonObject scope) {
    return new Binder(model, Scope.read(scope)).bind();
  }
}
