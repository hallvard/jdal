package dev.jdal.server.oapif;

import dev.jdal.mapping.Sources;
import java.util.List;
import java.util.Objects;

/**
 * A kind of area, such as a municipality, whose areas a download can name: a layer of polygons, each
 * with a number and perhaps names. Several features with the same number are parts of one area.
 *
 * <pre>
 * "areas": {"kommune": {"location": "grenser.gpkg", "layer": "kommune",
 *                       "id": "kommunenummer", "names": ["kommunenavn", "kommunenavnNorsk"]}}
 * </pre>
 *
 * With this, {@code area-name=kommune:5001} and {@code area-name=kommune:Trondheim} name an area.
 *
 * @param source where the layer is; it takes one layer, or has only one
 * @param id the field that identifies an area
 * @param names the fields that name it; names, unlike ids, may be shared
 */
public record AreaDefinition(Sources.Source source, String id, List<String> names) {
  public AreaDefinition {
    Objects.requireNonNull(source, "source");
    Objects.requireNonNull(id, "id");
    names = List.copyOf(names);
  }
}
