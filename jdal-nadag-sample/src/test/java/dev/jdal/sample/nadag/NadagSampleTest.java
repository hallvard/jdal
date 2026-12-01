package dev.jdal.sample.nadag;

import static org.junit.jupiter.api.Assertions.*;

import dev.jdal.core.Dataset;
import dev.jdal.core.Jdal;
import dev.jdal.server.oapif.ApiConfig;
import dev.jdal.server.oapif.ApiRequest;
import dev.jdal.server.oapif.ApiResponse;
import dev.jdal.server.oapif.FeatureApi;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Runs {@code nadag.json} against a miniature of the distribution database. Needs {@code
 * JDAL_TEST_PG} with {@code user} and {@code password}. Creates the schema {@code
 * grunnundersokelser}, fails if it exists, and drops it afterwards.
 */
class NadagSampleTest {

  private static final String COMMON =
      "lokalid text PRIMARY KEY, objtype text, navnerom text, versjonid text, eksternid text,"
          + " eksternnavnerom text, eksternversjonid text, eksternleveringdato timestamptz";

  private static final String ROCK = "borlengdekvalitet text, borlengdetilberg float8";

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
      tables(conn);
      linkedTables(conn);
      settings.forEach(System::setProperty);
      try (FeatureApi api = ApiConfig.read("nadag.json").open()) {
        assertEquals(
            List.of(
                "geotekniskborehull",
                "geotekniskborehullunders",
                "geotekniskdokument",
                "geotekniskfeltunders",
                "geoteknisktolketpunkt",
                "geotekniskunders"),
            api.collections());

        String hole = get(api, "/collections/geotekniskborehull/items/hole-1", null);
        assertTrue(hole.contains("\"Point\""), hole);
        assertTrue(hole.contains("\"identifikasjon\":{\"lokalId\":\"hole-1\""), hole);
        assertTrue(hole.contains("\"boretLengdeTilBerg\":{"), hole);
        assertFalse(hole.contains("objtype"), hole);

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
      }
    } finally {
      settings.keySet().forEach(System::clearProperty);
      sql(conn, "DROP SCHEMA grunnundersokelser CASCADE");
    }
  }

  /** The tables that links lead to, and the table of pairs. */
  private static void linkedTables(String conn) {
    String point = "ST_GeomFromText('POINT(570000 7034000)', 25833)";
    sql(
        conn,
        "CREATE TABLE grunnundersokelser.undersomr_underspkt (undersomr_fk text, underspkt_fk"
            + " text, PRIMARY KEY (undersomr_fk, underspkt_fk))",
        "INSERT INTO grunnundersokelser.undersomr_underspkt VALUES ('area-1', 'hole-1')",
        "CREATE TABLE grunnundersokelser.geotekniskfeltunders ("
            + COMMON
            + ", tilhorergu_fk text, posisjon geometry(geometry, 25833))",
        "INSERT INTO grunnundersokelser.geotekniskfeltunders (lokalid, posisjon) VALUES"
            + " ('field-1', "
            + point
            + ")",
        "CREATE TABLE grunnundersokelser.geoteknisktolketpunkt (lokalid text PRIMARY KEY, objtype"
            + " text, navnerom text, versjonid text, tilhorergu_fk text, tilhorergb_fk text,"
            + " posisjon geometry(geometry, 25833))",
        "CREATE TABLE grunnundersokelser.geotekniskdokument (objid int PRIMARY KEY, objtype text,"
            + " eksternid text, eksternnavnerom text, eksternversjonid text, eksternleveringdato"
            + " timestamptz, tilhorerfeltunders_fk text, tilhorergu_fk text, tilhorergb_fk text,"
            + " tilhorergbu_fk text)",
        "INSERT INTO grunnundersokelser.geotekniskdokument (objid, tilhorergu_fk) VALUES (1,"
            + " 'area-1')");
  }

  private static void tables(String conn) {
    String point = "ST_GeomFromText('POINT(570000 7034000)', 25833)";
    sql(
        conn,
        "CREATE TABLE grunnundersokelser.geotekniskunders ("
            + COMMON
            + ", omrade geometry(geometry, 25833), sammensattomrade geometry(geometry, 25833))",
        "INSERT INTO grunnundersokelser.geotekniskunders (lokalid, omrade) VALUES ('area-1',"
            + " ST_GeomFromText('POLYGON((569000 7033000, 571000 7033000, 571000 7035000,"
            + " 569000 7033000))', 25833))",
        "CREATE TABLE grunnundersokelser.geotekniskborehull ("
            + COMMON
            + ", "
            + ROCK
            + ", posisjon geometry(geometry, 25833))",
        "INSERT INTO grunnundersokelser.geotekniskborehull (lokalid, borlengdetilberg, posisjon)"
            + " VALUES ('hole-1', 12.5, "
            + point
            + ")",
        "CREATE TABLE grunnundersokelser.geotekniskborehullunders ("
            + COMMON
            + ", "
            + ROCK
            + ", underspkt_fk text, borehullforlop geometry(geometry, 25833),"
            + " posisjon geometry(geometry, 25833))",
        "INSERT INTO grunnundersokelser.geotekniskborehullunders"
            + " (lokalid, underspkt_fk, borehullforlop, posisjon) VALUES ('survey-1', 'hole-1',"
            + " ST_GeomFromText('LINESTRING(570000 7034000, 570001 7034001)', 25833), "
            + point
            + ")");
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
