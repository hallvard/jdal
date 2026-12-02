package dev.jdal.geoforge;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.JdalException;
import dev.jdal.geoforge.ServiceModel.Collection;
import dev.jdal.geoforge.ServiceModel.Link;
import dev.jdal.geoforge.ServiceModel.LinkKind;
import dev.jdal.geoforge.ServiceModel.Property;
import dev.jdal.json.Json;
import dev.jdal.json.JsonObject;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.NoSuchElementException;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The rules, on a small model with a type for each of them. */
class GeoForgeTest {

  private static Path model() throws URISyntaxException {
    return Path.of(GeoForgeTest.class.getResource("/mini/mini.geoforge.json").toURI());
  }

  private static ServiceModel bind(String scope) throws URISyntaxException {
    return GeoForge.bind(
        GeoForgeModel.read(model()),
        scope == null ? JsonObject.builder().build() : (JsonObject) Json.parse(scope));
  }

  private static Collection collection(ServiceModel m, String id) {
    return m.collections().stream()
        .filter(c -> c.id().equals(id))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no collection " + id + " in " + m.collections()));
  }

  private static Property property(Collection c, String name) {
    return c.properties().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow();
  }

  private static Link link(Collection c, String name) {
    return c.links().stream().filter(l -> l.name().equals(name)).findFirst().orElseThrow();
  }

  @Test
  void everyConcreteFeatureTypeAndDatatypeWithManyIsACollection() throws Exception {
    ServiceModel m = bind(null);
    assertEquals(
        List.of("area", "hole", "note", "probe", "reading", "sample", "sounding"),
        m.collections().stream().map(Collection::id).toList());
    // a tag off, on the type or on a namespace, and abstract types, give none
    assertThrows(AssertionError.class, () -> collection(m, "hidden"));
    assertThrows(AssertionError.class, () -> collection(m, "labtest"));
    assertThrows(AssertionError.class, () -> collection(m, "method"));
  }

  private static List<String> ids(String scope) throws URISyntaxException {
    return bind(scope).collections().stream().map(Collection::id).toList();
  }

  @Test
  void theScopeChoosesTheTypes() throws Exception {
    // root types limit the collections, and drop what leads to the others; the data table of a
    // served type is served with it
    assertEquals(List.of("area", "reading"), ids("{\"include\": {\"root-types\": \"t.mini.Area\"}}"));
    assertEquals(
        List.of("area", "hole", "reading"),
        ids("{\"include\": {\"root-types\": [\"t.mini.Area\", \"**.Hole\"]}}"));
    // * stays in a package, ** does not
    assertEquals(List.of(), ids("{\"include\": {\"root-types\": \"t.*\"}}"));
    assertEquals(
        ids(null), ids("{\"include\": {\"root-types\": \"t.**\"}}"));
    assertFalse(ids("{\"exclude\": {\"root-types\": \"**.Area\"}}").contains("area"));
    // types out of the scope are not used at all: a link to one is left out, not only the collection
    ServiceModel without = bind("{\"exclude\": {\"types\": \"**.Area\"}}");
    assertFalse(without.collections().stream().anyMatch(c -> c.id().equals("area")));
    assertTrue(
        without.collections().stream()
            .flatMap(c -> c.links().stream())
            .noneMatch(l -> l.to().equals("area")));
    // a root type must also be in the types
    assertEquals(
        List.of(),
        ids("{\"include\": {\"root-types\": \"**.Area\", \"types\": \"**.Hole\"}}"));
    var e =
        assertThrows(
            dev.jdal.core.JdalException.class,
            () -> bind("{\"include\": {\"root\": \"x\"}}"));
    assertTrue(e.getMessage().contains("unknown member 'root'"), e.getMessage());
    assertThrows(dev.jdal.core.JdalException.class, () -> bind("{\"include\": [\"area\"]}"));
  }

  @Test
  void namesAndWordsComeFromTheModel() throws Exception {
    Collection area = collection(bind(null), "area");
    assertEquals("Area", area.title());
    assertEquals("A surveyed area.", area.description(), "the first language, on one line");
    Property title = property(area, "title");
    assertEquals("navn", title.column(), "distdb.column");
    assertEquals("What it is called.", title.description());
    assertEquals("kind", property(area, "kind").column());
    assertThrows(NoSuchElementException.class, () -> property(area, "secret"));
  }

  @Test
  void datatypesAreObjects() throws Exception {
    Collection area = collection(bind(null), "area");
    Property ident = property(area, "ident");
    assertTrue(ident.isObject());
    assertEquals("Ident", ident.datatype());
    assertEquals(
        List.of("lokalId", "navnerom"), ident.members().stream().map(Property::name).toList());
    assertEquals("lokalid", ident.members().getFirst().column());
    assertEquals("method", property(area, "quality").members().getFirst().column());
    assertEquals("Integer", property(area, "quality").members().get(1).type());
  }

  @Test
  void theFirstGeometryIsTheOneTheCollectionIsKnownBy() throws Exception {
    Collection area = collection(bind(null), "area");
    assertEquals("outline", area.geometryColumn());
    assertTrue(area.severalGeometries());
    Collection hole = collection(bind(null), "hole");
    assertEquals("position", hole.geometryColumn());
    assertFalse(hole.severalGeometries());
    assertNull(collection(bind(null), "note").geometryColumn());
  }

  @Test
  void manyValuesOfADatatypeAreACollection() throws Exception {
    ServiceModel m = bind(null);
    Collection reading = collection(m, "reading");
    assertEquals(ServiceModel.CollectionKind.DATA, reading.kind());
    assertEquals("Reading", reading.title());
    assertEquals("Real", property(reading, "value").type(), "a quantity has its base type");
    Property outer = property(reading, "outer");
    assertEquals("inner", outer.members().get(1).name());
    assertTrue(outer.members().get(1).isObject(), "an object inside an object");

    Link in = link(collection(m, "area"), "readings");
    assertEquals(LinkKind.INVERSE_FIELD, in.kind());
    assertEquals("reading", in.to());
    assertEquals("area_fk", in.column());
    Link back = link(reading, "area");
    assertEquals(LinkKind.FIELD, back.kind());
    assertEquals("area_fk", back.column());
  }

  @Test
  void parentAndChildAreColumnsOrAPairTable() throws Exception {
    ServiceModel m = bind(null);
    // both to many: a table of pairs, named after the parent and the child property
    assertEquals(List.of("areas_holes"), m.pairTables());
    Link holes = link(collection(m, "area"), "holes");
    assertEquals(LinkKind.THROUGH, holes.kind());
    assertEquals(
        List.of("hole", "areas_holes", "areas_fk", "holes_fk"),
        List.of(holes.to(), holes.table(), holes.from(), holes.toColumn()));
    assertEquals("The holes", holes.description());
    Link areas = link(collection(m, "hole"), "areas");
    assertEquals(
        List.of("area", "areas_holes", "holes_fk", "areas_fk"),
        List.of(areas.to(), areas.table(), areas.from(), areas.toColumn()));

    // one parent: a column in the child's table, which a tag can name
    Link notes = link(collection(m, "area"), "notes");
    assertEquals(LinkKind.INVERSE_FIELD, notes.kind());
    assertEquals("area_ref", notes.column());
    Link about = link(collection(m, "note"), "about");
    assertEquals(LinkKind.FIELD, about.kind());
    assertEquals("area_ref", about.column());

    // declared on an abstract type: the column of each type that extends it
    assertEquals("hole_fk", link(collection(m, "sounding"), "hole").column());
    assertEquals("hole_fk", link(collection(m, "probe"), "hole").column());
  }

  @Test
  void leavesOutWhatItCannotBindAndSaysSo() throws Exception {
    ServiceModel m = bind(null);
    assertThrows(NoSuchElementException.class, () -> link(collection(m, "hole"), "methods"));
    String notes = String.join("\n", m.notes());
    assertTrue(notes.contains("Hole.methods leads to 2 collections"), notes);
    assertTrue(notes.contains("Sample.lab is a relation without child or parent"), notes);
  }

  @Test
  void writesTheConfigurationOfTheServer(@TempDir Path dir) throws Exception {
    Path template = dir.resolve("template.json");
    Files.writeString(
        template,
        """
        {"model": "%s", "title": "Mini", "crs": ["EPSG:25833"],
         "sources": [{"location": "PG:dbname=mini", "options": {"USER": "u"}}]}
        """
            .formatted(model().toString().replace("\\", "\\\\")));
    GeoForge.Result result = GeoForge.translate(template, null);
    JsonObject config = (JsonObject) Json.parse(result.config());
    assertEquals("Mini", text(config, "title"));
    assertFalse(config.has("model"));
    JsonObject source = (JsonObject) ((dev.jdal.json.JsonArray) config.get("sources")).get(0);
    assertEquals("PG:dbname=mini", text(source, "location"));
    assertEquals(
        "[\"area\",\"hole\",\"note\",\"probe\",\"reading\",\"sample\",\"sounding\",\"areas_holes\"]",
        source.get("layers").toString());

    JsonObject mapping = (JsonObject) source.get("mapping");
    JsonObject layers = (JsonObject) mapping.get("layers");
    JsonObject area = (JsonObject) layers.get("area");
    assertEquals("outline", text(area, "geometry"));
    assertEquals("[\"objtype\"]", area.get("drop").toString());
    assertEquals("{\"navn\":\"title\"}", area.get("fields").toString());
    assertEquals(
        "{\"type\":\"Ident\",\"from\":{\"lokalId\":\"lokalid\",\"navnerom\":\"navnerom\"}}",
        ((JsonObject) area.get("collect")).get("ident").toString());
    assertFalse(((JsonObject) layers.get("hole")).has("geometry"));
    JsonObject datatypes = (JsonObject) mapping.get("datatypes");
    assertEquals(
        "[\"label\",{\"name\":\"inner\",\"type\":\"Quality\"}]",
        datatypes.get("Outer").toString());
    assertTrue(datatypes.get("Quality").toString().contains("\"type\":\"Integer\""));
    assertEquals(
        "{\"type\":\"Outer\",\"from\":{\"label\":\"label\",\"inner.method\":\"method\","
            + "\"inner.accuracy\":\"accuracy\"}}",
        ((JsonObject) ((JsonObject) layers.get("reading")).get("collect")).get("outer").toString());

    JsonObject collections = (JsonObject) config.get("collections");
    JsonObject areaCollection = (JsonObject) collections.get("area");
    assertEquals("Area", text(areaCollection, "title"));
    assertEquals(
        "{\"to\":\"hole\",\"through\":{\"table\":\"areas_holes\",\"from\":\"areas_fk\","
            + "\"to\":\"holes_fk\"},\"description\":\"The holes\"}",
        ((JsonObject) areaCollection.get("links")).get("holes").toString());
    assertEquals(
        "{\"to\":\"note\",\"inverseField\":\"area_ref\"}",
        ((JsonObject) areaCollection.get("links")).get("notes").toString());
  }

  private static String text(JsonObject o, String name) {
    return ((dev.jdal.json.JsonString) o.get(name)).value();
  }

  @Test
  void refusesATemplateWithoutOneSource(@TempDir Path dir) throws Exception {
    Path template = dir.resolve("template.json");
    Files.writeString(template, "{\"sources\": []}");
    var e = assertThrows(JdalException.class, () -> GeoForge.translate(template, model()));
    assertTrue(e.getMessage().contains("exactly one source"), e.getMessage());
    Files.writeString(template, "{\"sources\": [{\"location\": \"a\"}]}");
    e = assertThrows(JdalException.class, () -> GeoForge.translate(template, null));
    assertTrue(e.getMessage().contains("names no model"), e.getMessage());
  }

  @Test
  void flagsTakeTrueFalseAndText() {
    var tags = List.of(new GeoForgeModel.Tag("a", false), new GeoForgeModel.Tag("b", "true"));
    assertEquals(Boolean.FALSE, GeoForgeModel.flag(tags, "a"));
    assertEquals(Boolean.TRUE, GeoForgeModel.flag(tags, "b"));
    assertNull(GeoForgeModel.flag(tags, "c"));
    assertNull(GeoForgeModel.text(tags, "a"));
    var bad = List.of(new GeoForgeModel.Tag("a", "maybe"));
    assertThrows(JdalException.class, () -> GeoForgeModel.flag(bad, "a"));
  }
}
