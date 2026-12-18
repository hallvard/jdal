package dev.jdal.mapping;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.*;
import dev.jdal.srs.SpatialReference;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MappingTest {

  private static final String ROADS =
      """
      {"layers": {"VEG": {"name": "roads", "fields": {"navn": "name", "Lengde": "length"}}}}
      """;

  @TempDir Path dir;

  private Dataset source() {
    String path = dir.resolve("veg.gpkg").toString();
    try (Dataset ds = Jdal.create("GPKG", path, Map.of())) {
      for (String layerName : List.of("veg", "other")) {
        Layer l =
            ds.createLayer(
                FeatureType.of(
                    layerName,
                    GeometryType.POINT,
                    SpatialReference.fromEpsg(4326),
                    List.of(
                        FieldDefn.of("navn", FieldType.STRING),
                        FieldDefn.of("lengde", FieldType.INTEGER))),
                Map.of("SPATIAL_INDEX", "NO"));
        for (int i = 1; i <= 5; i++) {
          l.insert(
              Feature.builder(l.type())
                  .set("navn", "v" + i)
                  .set("lengde", i * 10)
                  .geometry(Point.xy(i, 60))
                  .build());
        }
      }
    }
    return Jdal.open(path);
  }

  private static List<Object> names(Stream<Feature> features) {
    try (features) {
      return features.map(f -> f.get("name")).toList();
    }
  }

  @Test
  void renamesLayersAndFields() {
    try (Dataset ds = Mapping.parse(ROADS).apply(source())) {
      assertEquals(List.of("roads", "other"), ds.layers().stream().map(Layer::name).toList());
      Layer roads = ds.requireLayer("roads");
      assertEquals("roads", roads.type().name());
      assertEquals(
          List.of("name", "length"), roads.type().fields().stream().map(FieldDefn::name).toList());
      assertEquals(30, roads.feature(3).orElseThrow().get("length"));
      assertEquals(5, roads.count());
      assertTrue(ds.layer("veg").isEmpty());
      assertEquals("navn", ds.requireLayer("other").type().fields().getFirst().name());
      assertFalse(roads.can(Capability.SEQUENTIAL_WRITE));
    }
  }

  @Test
  void filtersUseTheNewNames() {
    try (Dataset ds = Mapping.parse(ROADS).apply(source())) {
      Layer roads = ds.requireLayer("roads");
      Query q = Query.sql("length > 10 AND name <> 'v4'");
      assertEquals(List.of("v2", "v3", "v5"), names(roads.features(q)));
      assertEquals(List.of("v2", "v3"), names(roads.features(q.withLimit(2))));
      assertEquals(List.of("v3", "v5"), names(roads.features(q, 1)));
      assertEquals(3, roads.count(q));
      assertEquals(List.of("v2", "v3"), names(roads.features(q.withBbox(box(1.5, 3.5)))));
      Query predicate = Query.where(f -> f.get("name").equals("v2"));
      assertEquals(List.of("v2"), names(roads.features(predicate)));
      assertEquals(List.of("v4", "v5"), names(roads.features(Query.ALL, 3)));
      try (Stream<Feature> s =
          ds.executeSql("SELECT name FROM roads WHERE length = 50").features()) {
        assertEquals(List.of("v5"), names(s));
      }
    }
  }

  private static Envelope box(double minX, double maxX) {
    return new Envelope(minX, 59, maxX, 61);
  }

  @Test
  void namesCanBeSwapped() {
    Mapping swap =
        Mapping.parse(
            """
            {"layers": {"veg": {"name": "other", "fields": {"navn": "lengde", "lengde": "navn"}},
                        "other": {"name": "veg"}}}
            """);
    try (Dataset ds = swap.apply(source())) {
      Feature f = ds.requireLayer("other").features(Query.sql("navn = 20")).findFirst().orElseThrow();
      assertEquals("v2", f.get("lengde"));
    }
  }

  @Test
  void droppedFieldsCannotBeSeenOrQueried() {
    Mapping mapping =
        Mapping.parse(
            """
            {"layers": {"veg": {"drop": ["NAVN"], "fields": {"lengde": "navn"}}}}
            """);
    try (Dataset ds = mapping.apply(source())) {
      Layer veg = ds.requireLayer("veg");
      assertEquals(List.of("navn"), veg.type().fields().stream().map(FieldDefn::name).toList());
      assertEquals(List.of(30), veg.feature(3).orElseThrow().values());
      // "navn" is now the length, and the dropped names are gone from filters and SQL
      assertEquals(1, veg.count(Query.sql("navn = 30")));
      assertThrows(RuntimeException.class, () -> veg.count(Query.sql("lengde = 30")));
    }
    try (Dataset ds = Mapping.parse("{\"layers\": {\"veg\": {\"drop\": [\"navn\"]}}}")
        .apply(Jdal.open(sourcePath()))) {
      Layer veg = ds.requireLayer("veg");
      assertThrows(RuntimeException.class, () -> veg.count(Query.sql("navn = 'v1'")));
      assertThrows(
          RuntimeException.class, () -> ds.executeSql("SELECT navn FROM veg").features().toList());
      try (Stream<Feature> s = veg.features(Query.sql("lengde = 20"))) {
        assertEquals(List.of(List.of(20)), s.map(Feature::values).toList());
      }
    }
  }

  @Test
  void onlyKeptFieldsAreSeenIncludingNoneAddedLater() {
    Mapping mapping =
        Mapping.parse(
            "{\"layers\": {\"veg\": {\"keep\": [\"LENGDE\"], \"fields\": {\"lengde\": \"length\"}}}}");
    source().close();
    try (Dataset ds = Jdal.open(sourcePath(), true, Map.of())) {
      ds.requireLayer("veg").addField(FieldDefn.of("secret", FieldType.STRING));
    }
    try (Dataset ds = mapping.apply(Jdal.open(sourcePath()))) {
      Layer veg = ds.requireLayer("veg");
      assertEquals(List.of("length"), veg.type().fields().stream().map(FieldDefn::name).toList());
      assertEquals(List.of(30), veg.feature(3).orElseThrow().values());
      assertEquals(1, veg.count(Query.sql("length = 30")));
      assertThrows(RuntimeException.class, () -> veg.count(Query.sql("navn = 'v1'")));
      assertThrows(RuntimeException.class, () -> veg.count(Query.sql("secret IS NULL")));
    }
    try (Dataset ds =
        Mapping.parse("{\"layers\": {\"veg\": {\"keep\": []}}}").apply(Jdal.open(sourcePath()))) {
      Feature f = ds.requireLayer("veg").feature(3).orElseThrow();
      assertEquals(List.of(), f.values());
      assertNotNull(f.geometry());
    }
  }

  @Test
  void theSourceGetsTheFilterWithItsOwnNames() throws Exception {
    source().close();
    try (var c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + sourcePath());
        var st = c.createStatement()) {
      // a geometry that cannot be decoded: reading this row fails
      st.execute("UPDATE veg SET geom = x'00' WHERE navn = 'v5'");
    }
    try (Dataset ds = Mapping.parse(ROADS).apply(Jdal.open(sourcePath()))) {
      Layer roads = ds.requireLayer("roads");
      assertThrows(JdalException.class, () -> names(roads.features()));
      assertEquals(List.of("v2"), names(roads.features(Query.sql("name = 'V2'"))));
      // the arithmetic stays here, the comparison goes to the source
      assertEquals(
          List.of("v3"), names(roads.features(Query.sql("length = 30 AND length + 1 = 31"))));
      assertEquals(
          List.of("v1", "v2"), names(roads.features(Query.sql("NOT (length > 20) AND fid < 4"))));
    }
  }

  private static final String COLLECT =
      """
      {"datatypes": {"Ident": ["lokalId", "navneRom", {"name": "versjon", "type": "Versjon"}],
                     "Versjon": ["id"]},
       "layers": {"t": {"collect": {"ident": {"type": "Ident", "prefix": "id_",
                                              "from": {"navneRom": "ns"}}}}}}
      """;

  private Dataset identified() {
    String path = dir.resolve("ident.gpkg").toString();
    try (Dataset ds = Jdal.create("GPKG", path, Map.of())) {
      Layer l =
          ds.createLayer(
              FeatureType.of(
                  "t",
                  GeometryType.NONE,
                  null,
                  List.of(
                      FieldDefn.of("ns", FieldType.STRING),
                      FieldDefn.of("name", FieldType.STRING),
                      FieldDefn.of("ID_LOKALID", FieldType.STRING),
                      FieldDefn.of("id_versjon_id", FieldType.INTEGER))),
              Map.of());
      l.insert(
          Feature.builder(l.type())
              .set("ns", "no")
              .set("name", "a")
              .set("ID_LOKALID", "x1")
              .set("id_versjon_id", 2)
              .build());
      l.insert(Feature.builder(l.type()).set("name", "b").build());
    }
    return Jdal.open(path);
  }

  @Test
  void collectsFieldsIntoAnObject() {
    try (Dataset ds = Mapping.parse(COLLECT).apply(identified())) {
      FeatureType type = ds.requireLayer("t").type();
      // the object is where its first field was, with its members in the datatype's order
      assertEquals(
          List.of("ident.lokalId", "ident.navneRom", "ident.versjon.id", "name"),
          type.fields().stream().map(FieldDefn::name).toList());
      assertEquals(
          List.of(
              new ObjectDefn(
                  "ident",
                  "Ident",
                  List.of(
                      new ObjectDefn.Member("lokalId", "ident.lokalId"),
                      new ObjectDefn.Member("navneRom", "ident.navneRom"),
                      new ObjectDefn(
                          "versjon",
                          "Versjon",
                          List.of(new ObjectDefn.Member("id", "ident.versjon.id")))))),
          type.objects());
      Layer l = ds.requireLayer("t");
      assertEquals(List.of("x1", "no", 2, "a"), l.features().findFirst().orElseThrow().values());
      assertEquals(
          List.of("ident_lokalId", "ident_navneRom", "ident_versjon_id", "name"),
          type.flatten().fields().stream().map(FieldDefn::name).toList());
      assertEquals(1, l.count(Query.sql("\"ident.lokalId\" = 'X1'")));
      assertEquals(1, l.count(Query.sql("\"ident.versjon.id\" = 2 AND name = 'a'")));
      assertEquals(1, l.count(Query.sql("\"ident.lokalId\" IS NULL")));
    }
  }

  @Test
  void collectsNamedFieldsWithoutADatatype() {
    String json =
        """
        {"layers": {"t": {"collect": {"o": {"from": {"who": "name", "where": "ns"}}}}}}
        """;
    try (Dataset ds = Mapping.parse(json).apply(identified())) {
      Layer l = ds.requireLayer("t");
      assertNull(l.type().objects().getFirst().datatype());
      assertEquals(
          List.of("o.who", "o.where", "ID_LOKALID", "id_versjon_id"),
          l.type().fields().stream().map(FieldDefn::name).toList());
    }
  }

  @Test
  void mistakesInCollecting() {
    String types = "\"datatypes\": {\"D\": [\"lokalId\"]}, ";
    String layer = "\"layers\": {\"t\": {\"collect\": {\"p\": ";
    assertCollect("no datatype 'E'", "{" + types + layer + "{\"type\": \"E\"}}}}}");
    assertCollect("needs a type or from", "{" + layer + "{}}}}}");
    assertCollect(
        "contains itself",
        "{\"datatypes\": {\"D\": [{\"name\": \"d\", \"type\": \"D\"}]}}");
    assertCollect("no field 'p_lokalId'", "{" + types + layer + "{\"type\": \"D\"}}}}}");
    assertCollect(
        "has no member 'other'",
        "{" + types + layer + "{\"type\": \"D\", \"from\": {\"lokalId\": \"ns\", \"other\": \"ns\"}}}}}}");
    assertCollect(
        "collected twice", "{" + layer + "{\"from\": {\"a\": \"ns\", \"b\": \"NS\"}}}}}}");
    assertCollect(
        "would be called 'name'", "{" + layer.replace("\"p\"", "\"name\"") + "{\"from\": {\"a\": \"ns\"}}}}}}");
    assertCollect(
        "collected but left out",
        "{\"layers\": {\"t\": {\"drop\": [\"ns\"], \"collect\": {\"p\": {\"from\": {\"a\": \"ns\"}}}}}}");
    assertCollect(
        "both renamed and collected",
        "{\"layers\": {\"t\": {\"fields\": {\"ns\": \"n\"}, \"collect\": {\"p\": {\"from\": {\"a\": \"ns\"}}}}}}");
    assertCollect("cannot contain a dot", "{" + layer.replace("\"p\"", "\"p.q\"") + "{}}}}}");
  }

  private void assertCollect(String expected, String json) {
    Path path = dir.resolve("ident.gpkg");
    if (!java.nio.file.Files.exists(path)) identified().close();
    try (Dataset ds = Jdal.open(path.toString())) {
      var e = assertThrows(JdalException.class, () -> Mapping.parse(json).apply(ds));
      assertTrue(e.getMessage().contains(expected), e.getMessage());
    }
  }

  private static final String SPLIT_TYPES =
      """
      "datatypes": {"D": ["id", {"name": "n", "type": "Integer"},
                          {"name": "ok", "type": "Boolean"}, {"name": "at", "type": "Date"},
                          {"name": "tags", "type": "StringList"}, {"name": "sub", "type": "S"}],
                    "S": [{"name": "x", "type": "Real"}]}
      """;

  private Dataset json(String... values) {
    String path = dir.resolve("json" + values.length + ".gpkg").toString();
    try (Dataset ds = Jdal.create("GPKG", path, Map.of())) {
      Layer l =
          ds.createLayer(
              FeatureType.of(
                  "t",
                  GeometryType.NONE,
                  null,
                  List.of(
                      FieldDefn.of("o", FieldType.STRING, FieldSubType.JSON),
                      FieldDefn.of("k", FieldType.INTEGER))),
              Map.of());
      for (String v : values) l.insert(Feature.builder(l.type()).set("o", v).set("k", 1).build());
    }
    return Jdal.open(path);
  }

  private static final String FULL =
      """
      {"ID": "a", "n": 5, "ok": true, "at": "2020-02-03", "tags": ["x", "y"],
       "sub": {"x": 1.5}, "unknown": 9}
      """;

  @Test
  void flattensAnObjectHeldAsJson() {
    Mapping mapping =
        Mapping.parse(
            "{" + SPLIT_TYPES + ", \"layers\": {\"t\": {\"flatten\": {\"o\": {\"type\": \"D\"}}}}}");
    try (Dataset ds = mapping.apply(json(FULL, "{\"id\": \"b\"}", null))) {
      Layer l = ds.requireLayer("t");
      assertEquals(
          List.of("o_id", "o_n", "o_ok", "o_at", "o_tags", "o_sub_x", "k"),
          l.type().fields().stream().map(FieldDefn::name).toList());
      assertEquals(List.of(), l.type().objects());
      List<Feature> all = l.features().toList();
      assertEquals(
          java.util.Arrays.asList(
              "a", 5, 1, java.time.LocalDate.of(2020, 2, 3), List.of("x", "y"), 1.5, 1),
          all.get(0).values());
      assertEquals(java.util.Arrays.asList("b", null, null, null, null, null, 1), all.get(1).values());
      assertEquals(
          java.util.Arrays.asList(null, null, null, null, null, null, 1), all.get(2).values());
      assertEquals(1, l.count(Query.sql("o_n = 5 AND k = 1")));
    }
  }

  @Test
  void takesNestedJsonAsAnObject() {
    Mapping mapping =
        Mapping.parse(
            "{" + SPLIT_TYPES + ", \"layers\": {\"t\": {\"nested\": {\"o\": \"D\"}, \"fields\": {\"o\": \"p\"}}}}");
    try (Dataset ds = mapping.apply(json(FULL))) {
      Layer l = ds.requireLayer("t");
      assertEquals("p", l.type().objects().getFirst().name());
      assertEquals("D", l.type().objects().getFirst().datatype());
      assertEquals("p.sub.x", l.type().fields().get(5).name());
      assertEquals("p_sub_x", l.type().flatten().fields().get(5).name());
      assertEquals(1, l.count(Query.sql("\"p.sub.x\" > 1")));
    }
  }

  @Test
  void valuesThatDoNotFitAreErrors() {
    String json =
        "{" + SPLIT_TYPES + ", \"layers\": {\"t\": {\"nested\": {\"o\": \"D\"}}}}";
    int i = 0;
    for (String bad :
        List.of(
            "{\"n\": \"5\"}", "{\"n\": 1.5}", "{\"ok\": 1}", "{\"at\": \"soon\"}",
            "{\"tags\": \"x\"}", "{\"sub\": 3}", "[1]", "text")) {
      String[] values = new String[++i];
      java.util.Arrays.fill(values, bad);
      try (Dataset ds = Mapping.parse(json).apply(json(values))) {
        var e =
            assertThrows(
                JdalException.class, () -> ds.requireLayer("t").features().toList(), bad);
        assertTrue(e.getMessage().contains("field 'o' of feature 1"), e.getMessage());
      }
    }
    try (Dataset ds = json("{}")) {
      String number = "{" + SPLIT_TYPES + ", \"layers\": {\"t\": {\"nested\": {\"k\": \"D\"}}}}";
      var e = assertThrows(JdalException.class, () -> Mapping.parse(number).apply(ds));
      assertTrue(e.getMessage().contains("holds no object"), e.getMessage());
    }
  }

  private static final String CODES =
      """
      {"codelists": {"Navnerom": {"no": "Norge", "se": null}, "Nummer": [1, 2, 3]},
       "datatypes": {"Ident": ["lokalId", {"name": "navneRom", "type": "Navnerom"}]},
       "layers": {"t": {"codelists": {"ID_VERSJON_ID": "Nummer", "name": "Navnerom"},
                        "fields": {"name": "navn"},
                        "collect": {"ident": {"type": "Ident", "from":
                            {"lokalId": "id_lokalid", "navneRom": "ns"}}}}}}
      """;

  @Test
  void codelistsDescribeFields() {
    try (Dataset ds = Mapping.parse(CODES).apply(identified())) {
      Layer l = ds.requireLayer("t");
      var domains = new java.util.LinkedHashMap<String, String>();
      for (FieldDefn f : l.type().fields()) {
        domains.put(f.name(), f.domain() == null ? "" : f.domain().name());
      }
      assertEquals(
          Map.of("ident.lokalId", "", "ident.navneRom", "Navnerom", "navn", "Navnerom",
              "id_versjon_id", "Nummer"),
          domains);
      assertEquals("Norge", l.type().fields().get(1).domain().codes().get("no"));
      // values are not changed or checked: "a" is no code of Navnerom
      assertEquals(1, l.count(Query.sql("navn = 'a'")));
    }
  }

  @Test
  void membersReadFromJsonHaveTheirCodelists() {
    String json =
        """
        {"codelists": {"K": ["a", "b"]}, "datatypes": {"D": [{"name": "id", "type": "K"}]},
         "layers": {"t": {"nested": {"o": "D"}}}}
        """;
    try (Dataset ds = Mapping.parse(json).apply(json("{\"id\": \"b\"}"))) {
      FieldDefn f = ds.requireLayer("t").type().fields().getFirst();
      assertEquals("K", f.domain().name());
      assertEquals(FieldType.STRING, f.type());
    }
  }

  @Test
  void mistakesInCodelists() {
    assertCollect("no codelist 'X'", "{\"layers\": {\"t\": {\"codelists\": {\"ns\": \"X\"}}}}");
    assertCollect("has no codes", "{\"codelists\": {\"X\": []}}");
    assertCollect("code twice", "{\"codelists\": {\"X\": [\"a\", \"a\"]}}");
    assertCollect("name of a field type", "{\"codelists\": {\"Integer\": [1]}}");
    String lists = "{\"codelists\": {\"X\": [\"a\"]}, \"layers\": {\"t\": {";
    assertCollect("no field 'nope'", lists + "\"codelists\": {\"nope\": \"X\"}}}}");
    assertCollect("not a Integer", lists + "\"codelists\": {\"id_versjon_id\": \"X\"}}}}");
    assertCollect(
        "left out", lists + "\"drop\": [\"NS\"], \"codelists\": {\"ns\": \"X\"}}}}");
  }

  @Test
  void mistakesAreReported() {
    assertMessage("not valid JSON", "{");
    assertMessage("unknown member 'layer'", "{\"layer\": {}}");
    assertMessage("unknown member 'field'", "{\"layers\": {\"veg\": {\"field\": {}}}}");
    assertMessage("non-empty string", "{\"layers\": {\"veg\": {\"name\": \"\"}}}");
    assertMessage("mapped twice", "{\"layers\": {\"veg\": {}, \"VEG\": {}}}");
    assertMessage("no layer 'road'", "{\"layers\": {\"road\": {}}}");
    assertMessage("no field 'nvn'", "{\"layers\": {\"veg\": {\"fields\": {\"nvn\": \"n\"}}}}");
    assertMessage("two layers", "{\"layers\": {\"veg\": {\"name\": \"Other\"}}}");
    assertMessage("drop must be an array", "{\"layers\": {\"veg\": {\"drop\": \"navn\"}}}");
    assertMessage("no field 'nvn'", "{\"layers\": {\"veg\": {\"drop\": [\"nvn\"]}}}");
    assertMessage(
        "both renamed and dropped",
        "{\"layers\": {\"veg\": {\"drop\": [\"Navn\"], \"fields\": {\"navn\": \"n\"}}}}");
    assertMessage(
        "either keep or drop", "{\"layers\": {\"veg\": {\"keep\": [\"navn\"], \"drop\": []}}}");
    assertMessage("keep must be an array", "{\"layers\": {\"veg\": {\"keep\": \"navn\"}}}");
    assertMessage("no field 'nvn'", "{\"layers\": {\"veg\": {\"keep\": [\"nvn\"]}}}");
    assertMessage(
        "renamed but not kept",
        "{\"layers\": {\"veg\": {\"keep\": [], \"fields\": {\"navn\": \"n\"}}}}");
    assertMessage(
        "two fields", "{\"layers\": {\"veg\": {\"fields\": {\"navn\": \"Lengde\"}}}}");
  }

  private void assertMessage(String expected, String json) {
    try (Dataset ds = Jdal.open(sourcePath())) {
      var e = assertThrows(JdalException.class, () -> Mapping.parse(json).apply(ds));
      assertTrue(e.getMessage().contains(expected), e.getMessage());
    }
  }

  // ---- provided fields

  private Layer provided(Dataset ds, String json) {
    return Mapping.parse(json).apply(ds).requireLayer("veg");
  }

  @Test
  void aTemplateProvidesATextField() {
    try (Dataset ds = Jdal.open(sourcePath())) {
      Layer veg =
          provided(
              ds,
              """
              {"layers": {"veg": {"provide": {
                "label": {"template": "{navn}-{lengde} {{ok}}"},
                "upper": {"template": "{navn:upper}"},
                "url": {"template": "x/{navn:lower:url}?n={lengde}"}}}}}
              """);
      assertEquals(
          List.of("navn", "lengde", "label", "upper", "url"),
          veg.type().fields().stream().map(FieldDefn::name).toList());
      assertEquals(FieldType.STRING, veg.type().fields().get(2).type());
      Feature f = veg.features(Query.ALL).findFirst().orElseThrow();
      assertEquals("v1-10 {ok}", f.get("label"));
      assertEquals("V1", f.get("upper"));
      assertEquals("x/v1?n=10", f.get("url"));
    }
  }

  @Test
  void aTemplateCanReadFieldsThatTheViewLeavesOut() {
    try (Dataset ds = Jdal.open(sourcePath())) {
      Layer veg =
          provided(
              ds,
              """
              {"layers": {"veg": {"keep": ["lengde"], "provide": {"label": {"template": "{navn}"}}}}}
              """);
      assertEquals(List.of("lengde", "label"), veg.type().fields().stream().map(FieldDefn::name).toList());
      assertEquals("v3", veg.features(Query.ALL, 2).findFirst().orElseThrow().get("label"));
    }
  }

  @Test
  void providedFieldsCanBeFilteredAndLookedUp() {
    try (Dataset ds = Jdal.open(sourcePath())) {
      Layer veg =
          provided(
              ds, "{\"layers\": {\"veg\": {\"provide\": {\"label\": {\"template\": \"{navn}-{lengde}\"}}}}}");
      assertEquals(1, veg.count(Query.sql("label = 'v2-20'")));
      assertEquals(2, veg.count(Query.sql("label = 'v2-20' OR lengde = 40")));
      assertEquals(1, veg.count(Query.sql("label = 'v2-20' AND lengde = 20")));
      assertEquals(0, veg.count(Query.sql("label = 'v2-30'")));
      Feature f = veg.featureByValue("label", "v4-40").orElseThrow();
      assertEquals(40, f.get("lengde"));
    }
  }

  @Test
  void aTemplateIsMissingWhenAFieldIs() {
    try (Dataset ds = Jdal.open(sourcePath(), true, Map.of())) {
      Layer other = ds.requireLayer("other");
      other.insert(Feature.builder(other.type()).set("navn", "x").geometry(Point.xy(9, 9)).build());
    }
    try (Dataset ds = Jdal.open(sourcePath())) {
      Layer other =
          Mapping.parse(
                  "{\"layers\": {\"other\": {\"provide\": {\"t\": {\"template\": \"{navn}/{lengde}\"}}}}}")
              .apply(ds)
              .requireLayer("other");
      try (Stream<Feature> s = other.features(Query.ALL)) {
        var all = s.map(f -> f.get("t")).toList();
        assertEquals(6, all.size());
        assertNull(all.get(5));
        assertEquals("v1/10", all.get(0));
      }
    }
  }

  @Test
  void wrongProvidersAreErrorsWhenTheLayerIsOpened() {
    String[][] bad = {
      {"{\"template\": \"{nope}\"}", "no field 'nope'"},
      {"{\"template\": \"{navn:nope}\"}", "no modifier 'nope'"},
      {"{\"template\": \"{navn\"}", "no } after it"},
      {"{\"template\": \"navn}\"}", "no { before it"},
      {"{\"template\": \"text\"}", "reads no field"},
      {"{\"nope\": \"{navn}\"}", "no provider 'nope'"},
      {"{\"template\": \"{navn}\", \"other\": \"x\"}", "must name one provider"},
      {"{\"template\": 5}", "must be a string"},
    };
    try (Dataset ds = Jdal.open(sourcePath())) {
      for (String[] b : bad) {
        String json = "{\"layers\": {\"veg\": {\"provide\": {\"label\": " + b[0] + "}}}}";
        var e = assertThrows(RuntimeException.class, () -> provided(ds, json), b[0]);
        assertTrue(e.getMessage().contains(b[1]), b[0] + ": " + e.getMessage());
      }
    }
  }

  // ---- a provided field in the place of a stored one, and convert

  /** The source with braces around the names of the first two features, as some ids are stored. */
  private void braces() throws Exception {
    source().close();
    try (var c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + sourcePath());
        var st = c.createStatement()) {
      st.execute("UPDATE veg SET navn = '{' || navn || '}' WHERE navn IN ('v1', 'v2')");
    }
  }

  private static final String UNBRACED =
      "{\"layers\": {\"veg\": {\"provide\": {\"NAVN\": {\"template\": \"{navn:unbrace}\"}}}}}";

  private static final String CONVERTED = "{\"layers\": {\"veg\": {\"convert\": {\"navn\": \"unbrace\"}}}}";

  @Test
  void aStoredValueCanBeServedWithoutItsBraces() throws Exception {
    braces();
    for (String json : List.of(UNBRACED, CONVERTED)) {
      try (Dataset ds = Jdal.open(sourcePath())) {
        servedWithoutBraces(provided(ds, json));
      }
    }
  }

  private void servedWithoutBraces(Layer veg) {
    {
      // in the place of the stored field, with its name
      assertEquals(
          List.of("navn", "lengde"), veg.type().fields().stream().map(FieldDefn::name).toList());
      assertEquals(
          List.of("v1", "v2", "v3", "v4", "v5"),
          veg.features(Query.ALL).map(f -> (String) f.get("navn")).toList());
      assertEquals(1, veg.count(Query.sql("navn = 'v2'")));
      assertEquals(0, veg.count(Query.sql("navn = '{v2}'")));
      // looked up by the served value, whether or not the stored one has braces
      assertEquals(20, veg.featureByValue("navn", "v2").orElseThrow().get("lengde"));
      assertEquals(30, veg.featureByValue("navn", "v3").orElseThrow().get("lengde"));
      assertTrue(veg.featureByValue("navn", "{v2}").isEmpty());
      var some = new ValueFilter(Map.of("navn", Set.of("v1", "v3", "zz")), null);
      assertEquals(
          List.of(10, 30), veg.features(Query.ALL.withFilter(some)).map(f -> f.get("lengde")).toList());
      assertEquals(2, veg.count(Query.ALL.withFilter(some)));
    }
  }

  @Test
  void aRenamedFieldCanBeReplacedByItsNewName() throws Exception {
    braces();
    try (Dataset ds = Jdal.open(sourcePath())) {
      Layer veg =
          provided(
              ds,
              """
              {"layers": {"veg": {"keep": ["navn"], "fields": {"navn": "lokalId"},
                "provide": {"lokalId": {"template": "{navn:unbrace}"}}}}}
              """);
      assertEquals(List.of("lokalId"), veg.type().fields().stream().map(FieldDefn::name).toList());
      assertEquals(
          List.of("v1", "v2", "v3", "v4", "v5"),
          veg.features(Query.ALL).map(f -> (String) f.get("lokalId")).toList());
      assertEquals(Optional.of("lokalId"), veg.idField().or(() -> Optional.of("lokalId")));
      assertTrue(veg.featureByValue("lokalId", "v1").isPresent());
    }
  }

  @Test
  void modifiersTellWhichStoredValuesCanGiveAValue() throws Exception {
    source().close();
    try (Dataset ds = Jdal.open(sourcePath())) {
      FeatureType type = ds.requireLayer("veg").type();
      var template = new TemplateProvider();
      assertEquals(
          Set.of("v1", "{v1}"), template.create("{navn:unbrace}", type).stored("v1").orElseThrow());
      assertEquals(Set.of("v1", "{v1}"), template.create("{navn:unbrace}", type).stored("v1").get());
      // one to one: the url encoding has one stored value, or none if the text is not encoded
      assertEquals(Set.of("a b"), template.create("{navn:url}", type).stored("a%20b").orElseThrow());
      assertEquals(Set.of(), template.create("{navn:url}", type).stored("a b").orElseThrow());
      // not known: a modifier that loses information, more than the field, text around it
      assertTrue(template.create("{navn:lower}", type).stored("v1").isEmpty());
      assertTrue(template.create("{navn}-{lengde}", type).stored("v1").isEmpty());
      assertTrue(template.create("x{navn}", type).stored("v1").isEmpty());
      assertEquals(Optional.of("navn"), template.create("{navn:unbrace:url}", type).converts());
      assertEquals(Optional.empty(), template.create("{navn}{lengde}", type).converts());
    }
  }

  @Test
  void aConversionNeedsATextFieldAndAClearMeaning() {
    String[][] bad = {
      {"{\"convert\": {\"lengde\": \"unbrace\"}}", "field 'lengde' is a Integer and cannot be converted"},
      {"{\"convert\": {\"nope\": \"unbrace\"}}", "no field 'nope' to convert"},
      {"{\"convert\": {\"navn\": \"nope\"}}", "no modifier 'nope'"},
      {"{\"convert\": {\"navn\": 5}}", "must be the name of a modifier"},
      {
        "{\"convert\": {\"navn\": \"lower\"}, \"provide\": {\"navn\": {\"template\": \"{navn}\"}}}",
        "is also in provide"
      },
      {"{\"keep\": [\"lengde\"], \"convert\": {\"navn\": \"lower\"}}", "no field 'navn' to convert"},
    };
    try (Dataset ds = Jdal.open(sourcePath())) {
      for (String[] b : bad) {
        var e =
            assertThrows(
                RuntimeException.class,
                () -> provided(ds, "{\"layers\": {\"veg\": " + b[0] + "}}"),
                b[0]);
        assertTrue(e.getMessage().contains(b[1]), b[0] + ": " + e.getMessage());
      }
    }
  }

  private String sourcePath() {
    Path path = dir.resolve("veg.gpkg");
    if (!java.nio.file.Files.exists(path)) source().close();
    return path.toString();
  }
}
