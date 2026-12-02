package dev.jdal.sample.nadag;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.Dataset;
import dev.jdal.core.Jdal;
import dev.jdal.geoforge.GeoForge;
import dev.jdal.server.oapif.ApiConfig;
import dev.jdal.server.oapif.ApiRequest;
import dev.jdal.server.oapif.ApiResponse;
import dev.jdal.server.oapif.FeatureApi;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * The service of {@code nadag.json}. It is generated from the GeoForge model, which is expected in
 * {@code ../../geoforge-dsl} (or where the system property {@code geoforge.model} says); without
 * it, the first test is skipped.
 *
 * <p>The second test runs {@code nadag.json} against the tables of the distribution database,
 * created without rows from {@code nadag-distribusjonsdb.sql}, with a few rows of its own. It needs
 * {@code JDAL_TEST_PG} with {@code user} and {@code password}, creates the schema {@code
 * grunnundersokelser}, fails if it exists, and drops it afterwards.
 */
class NadagSampleTest {

  private static final Path TEMPLATE = Path.of("nadag.template.json");

  @Test
  void theConfigurationIsWhatTheModelGives() throws IOException {
    Path model =
        Path.of(
            System.getProperty(
                "geoforge.model", "../../geoforge-dsl/dsl/examples/nadag/nadag.geoforge.json"));
    Assumptions.assumeTrue(Files.exists(model), "the NADAG model is not there");
    String generated = GeoForge.translate(TEMPLATE, model).config();
    assertEquals(
        Files.readString(Path.of("nadag.json"), StandardCharsets.UTF_8),
        generated,
        "nadag.json is not what `jdal geoforge nadag.template.json -o nadag.json` writes");
  }

  @Test
  void servesTheCollectionsAndTheirLinks() throws IOException {
    String conn = System.getenv("JDAL_TEST_PG");
    Assumptions.assumeTrue(conn != null && !conn.isBlank(), "JDAL_TEST_PG not set");
    // system properties win over a .env file here, so the real database is never used
    Map<String, String> settings =
        Map.of(
            "nadag.distribution.db.url", conn,
            "nadag.distribution.db.user", part(conn, "user"),
            "nadag.distribution.db.password", part(conn, "password"));

    sql(conn, "CREATE SCHEMA grunnundersokelser");
    try {
      for (String create : tables()) sql(conn, create);
      rows(conn);
      settings.forEach(System::setProperty);
      try (FeatureApi api = ApiConfig.read("nadag.json").open()) {
        assertEquals(53, api.collections().size());
        assertTrue(api.collections().contains("statisksonderingdata"));

        String collection = get(api, "/collections/geotekniskborehull", null);
        assertTrue(collection.contains("\"title\":\"GeotekniskBorehull\""), collection);
        assertTrue(collection.contains("\"description\":\""), collection);

        // names are the model's, values are nested as the model says
        String hole = get(api, "/collections/geotekniskborehull/items/hole-1", null);
        assertTrue(hole.contains("\"Point\""), hole);
        assertTrue(hole.contains("\"identifikasjon\":{\"lokalId\":\"hole-1\""), hole);
        assertTrue(hole.contains("\"boreNr\":\"2\""), hole);
        assertTrue(hole.contains("\"boretLengdeTilBerg\":{"), hole);
        assertTrue(hole.contains("\"kvalitet\":"), hole);
        assertFalse(hole.contains("objtype"), hole);
        String schema = get(api, "/collections/geotekniskborehull/schema", null);
        assertTrue(schema.contains("\"boreNr\":{\"title\":\"boreNr\""), schema);
        assertTrue(schema.contains("\"description\":\""), schema);

        String area = get(api, "/collections/geotekniskunders/items", null);
        assertTrue(area.contains("\"Polygon\""), area);

        // the main geometry is posisjon, not the line in borehullforlop
        String surveys =
            get(api, "/collections/geotekniskborehullunders/items", "underspkt_fk=hole-1");
        assertTrue(surveys.contains("\"Point\""), surveys);
        assertFalse(surveys.contains("LineString"), surveys);
        assertTrue(surveys.contains("\"numberReturned\":1"), surveys);

        // from the investigation to its boreholes and back, through the table of pairs
        assertTrue(area.contains("/collections/geotekniskborehull/items?undersOmr=area-1"), area);
        String holes = get(api, "/collections/geotekniskborehull/items", "undersOmr=area-1");
        assertTrue(holes.contains("\"id\":\"hole-1\""), holes);
        assertTrue(hole.contains("/collections/geotekniskunders/items?undersPkt=hole-1"), hole);
        String areas = get(api, "/collections/geotekniskunders/items", "undersPkt=hole-1");
        assertTrue(areas.contains("\"id\":\"area-1\""), areas);

        // from a survey to its borehole, and from a document to what it belongs to
        assertTrue(surveys.contains("/collections/geotekniskborehull/items/hole-1\""), surveys);
        String documents = get(api, "/collections/geotekniskdokument/items", "tilhorergu_fk=area-1");
        assertTrue(documents.contains("/collections/geotekniskunders/items/area-1\""), documents);
        assertFalse(documents.contains("tilhørerGB\""), documents);

        // a method of a survey, and the data of the method
        String sounding = get(api, "/collections/statisksondering/items/sounding-1", null);
        assertTrue(sounding.contains("/collections/geotekniskborehullunders/items/survey-1"), sounding);
        assertTrue(
            sounding.contains("/collections/statisksonderingdata/items?statisksondering_fk="),
            sounding);
        String data = get(api, "/collections/statisksonderingdata/items", "statisksondering_fk=sounding-1");
        assertTrue(data.contains("\"boretLengde\":3.5"), data);
        assertTrue(data.contains("/collections/statisksondering/items/sounding-1"), data);
      }
    } finally {
      settings.keySet().forEach(System::clearProperty);
      sql(conn, "DROP SCHEMA grunnundersokelser CASCADE");
    }
  }

  /**
   * The CREATE TABLE statements of the dump, without the foreign keys, which only matter for the
   * order the tables are created in.
   */
  private static List<String> tables() throws IOException {
    String dump = Files.readString(Path.of("nadag-distribusjonsdb.sql"), StandardCharsets.UTF_8);
    Matcher m =
        Pattern.compile("CREATE TABLE (grunnundersokelser\\.\\w+) \\((.*?)\\n\\);", Pattern.DOTALL)
            .matcher(dump);
    List<String> out = new ArrayList<>();
    while (m.find()) {
      List<String> lines = new ArrayList<>();
      for (String line : m.group(2).split("\n")) {
        if (!line.contains("FOREIGN KEY") && !line.isBlank()) lines.add(line.strip());
      }
      String last = lines.removeLast();
      lines.add(last.endsWith(",") ? last.substring(0, last.length() - 1) : last);
      out.add("CREATE TABLE " + m.group(1) + " (" + String.join(" ", lines) + ")");
    }
    assertTrue(out.size() > 70, "tables in the dump: " + out.size());
    return out;
  }

  private static void rows(String conn) {
    String point = "ST_GeomFromText('POINT(570000 7034000)', 25833)";
    String now = "now()";
    sql(
        conn,
        "INSERT INTO grunnundersokelser.geotekniskunders (lokalid, navnerom, opprettetdato, omrade)"
            + " VALUES ('area-1', 'ns', "
            + now
            + ", ST_GeomFromText('POLYGON((569000 7033000, 571000 7033000, 571000 7035000,"
            + " 569000 7033000))', 25833))",
        "INSERT INTO grunnundersokelser.geotekniskborehull (lokalid, navnerom, opprettetdato,"
            + " borenr, borlengdetilberg, posisjon) VALUES ('hole-1', 'ns', "
            + now
            + ", '2', 12.5, "
            + point
            + ")",
        "INSERT INTO grunnundersokelser.undersomr_underspkt VALUES ('area-1', 'hole-1')",
        "INSERT INTO grunnundersokelser.geotekniskborehullunders (lokalid, navnerom,"
            + " opprettetdato, geotekniskmetode, underspkt_fk, borehullforlop, posisjon) VALUES"
            + " ('survey-1', 'ns', "
            + now
            + ", '1', 'hole-1',"
            + " ST_GeomFromText('LINESTRING(570000 7034000, 570001 7034001)', 25833), "
            + point
            + ")",
        "INSERT INTO grunnundersokelser.geotekniskdokument (objid, dokumenttype, tilhorergu_fk)"
            + " VALUES (1, 'pdf', 'area-1')",
        "INSERT INTO grunnundersokelser.statisksondering (lokalid, navnerom,"
            + " geotekniskborehullunders_fk) VALUES ('sounding-1', 'ns', 'survey-1')",
        "INSERT INTO grunnundersokelser.statisksonderingdata (objid, boretlengde,"
            + " statisksondering_fk) VALUES (1, 3.5, 'sounding-1')");
  }

  private static String part(String conn, String key) {
    var m = Pattern.compile("\\b" + key + "=([^ ]+)").matcher(conn);
    Assumptions.assumeTrue(m.find(), "JDAL_TEST_PG has no " + key);
    return m.group(1);
  }

  private static void sql(String conn, String... statements) {
    try (Dataset ds = Jdal.open(conn, true, Map.of())) {
      for (String statement : statements) ds.executeSql(statement, "PostgreSQL");
    }
  }

  private static String get(FeatureApi api, String path, String query) throws IOException {
    try (ApiResponse response =
        api.handle(new ApiRequest("GET", path, query, "http://localhost", null))) {
      var out = new ByteArrayOutputStream();
      response.writeTo(out);
      assertEquals(200, response.status(), path);
      return out.toString(StandardCharsets.UTF_8);
    }
  }
}
