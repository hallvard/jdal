package dev.jdal.driver.gpkg;

import dev.jdal.feature.FieldDefn;
import dev.jdal.feature.FieldDomain;
import dev.jdal.feature.FieldSubType;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * What GeoPackage records about columns beyond their SQL type (extension {@code gpkg_schema}). As
 * GDAL, jdal uses it to tell that a text column holds JSON, and to keep codelists (constraints of
 * type {@code enum}: the value is the code, the description its label).
 */
final class GpkgDataColumns {

  private GpkgDataColumns() {}

  private static final String JSON = "application/json";

  static boolean exists(Connection conn, String table) throws SQLException {
    try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM sqlite_master WHERE name = ?")) {
      ps.setString(1, table);
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next();
      }
    }
  }

  /** The columns of {@code table} that are recorded as JSON. */
  static Set<String> jsonColumns(Connection conn, String table) throws SQLException {
    Set<String> out = new HashSet<>();
    if (!exists(conn, "gpkg_data_columns")) return out;
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT column_name FROM gpkg_data_columns WHERE table_name = ?"
                + " AND lower(mime_type) = ?")) {
      ps.setString(1, table);
      ps.setString(2, JSON);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) out.add(rs.getString(1));
      }
    }
    return out;
  }

  /** Records what a column holds (JSON, codelist, title, description), if there is anything to record. */
  static void register(Connection conn, String table, FieldDefn field) throws SQLException {
    boolean json = field.subType() == FieldSubType.JSON;
    if (!json && field.domain() == null && field.comment() == null && field.alternativeName() == null) {
      return;
    }
    createTables(conn);
    String constraint = field.domain() == null ? null : constraint(conn, field.domain());
    try (PreparedStatement ps =
        conn.prepareStatement(
            "INSERT OR REPLACE INTO gpkg_data_columns (table_name, column_name, mime_type,"
                + " constraint_name, title, description) VALUES (?, ?, ?, ?, ?, ?)")) {
      ps.setString(1, table);
      ps.setString(2, field.name());
      ps.setString(3, json ? JSON : null);
      ps.setString(4, constraint);
      ps.setString(5, field.alternativeName());
      ps.setString(6, field.comment());
      ps.executeUpdate();
    }
  }

  /** What GDAL calls the row that describes a domain. */
  private static String descriptionName(String domain) {
    return "_" + domain + "_domain_description";
  }

  /**
   * The name under which the domain's codes are stored, storing them if needed. Another domain with
   * the same name gets a number.
   */
  private static String constraint(Connection conn, FieldDomain domain) throws SQLException {
    for (int n = 1; ; n++) {
      String name = n == 1 ? domain.name() : domain.name() + "_" + n;
      FieldDomain stored = domain(conn, name);
      if (stored == null) {
        try (PreparedStatement ps =
            conn.prepareStatement(
                "INSERT INTO gpkg_data_column_constraints (constraint_name, constraint_type,"
                    + " value, description) VALUES (?, 'enum', ?, ?)")) {
          if (domain.description() != null) {
            insert(ps, descriptionName(name), "", domain.description());
          }
          for (var code : domain.codes().entrySet()) {
            insert(ps, name, code.getKey(), code.getValue());
          }
        }
        return name;
      }
      if (stored.codes().equals(domain.codes())) return name;
    }
  }

  private static void insert(PreparedStatement ps, String name, String value, String description)
      throws SQLException {
    ps.setString(1, name);
    ps.setString(2, value);
    ps.setString(3, description);
    ps.executeUpdate();
  }

  /** The coded domain stored under {@code name}, or null. */
  private static FieldDomain domain(Connection conn, String name) throws SQLException {
    var codes = new LinkedHashMap<String, String>();
    String description = null;
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT constraint_name, value, description FROM gpkg_data_column_constraints WHERE"
                + " constraint_type = 'enum' AND constraint_name IN (?, ?) ORDER BY rowid")) {
      ps.setString(1, name);
      ps.setString(2, descriptionName(name));
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          if (!rs.getString(1).equals(name)) description = rs.getString(3);
          else if (rs.getString(2) != null) codes.put(rs.getString(2), rs.getString(3));
        }
      }
    }
    return codes.isEmpty() ? null : new FieldDomain(name, description, codes);
  }

  /** The coded domains of the columns of {@code table}, by column name. */
  static Map<String, FieldDomain> domains(Connection conn, String table) throws SQLException {
    Map<String, FieldDomain> out = new HashMap<>();
    if (!exists(conn, "gpkg_data_columns") || !exists(conn, "gpkg_data_column_constraints")) {
      return out;
    }
    Map<String, String> constraints = new HashMap<>();
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT column_name, constraint_name FROM gpkg_data_columns WHERE table_name = ?"
                + " AND constraint_name IS NOT NULL")) {
      ps.setString(1, table);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) constraints.put(rs.getString(1), rs.getString(2));
      }
    }
    for (var c : constraints.entrySet()) {
      FieldDomain domain = domain(conn, c.getValue());
      if (domain != null) out.put(c.getKey(), domain);
    }
    return out;
  }

  static void createExtensionsTable(Connection conn) throws SQLException {
    try (Statement s = conn.createStatement()) {
      s.execute(
          "CREATE TABLE IF NOT EXISTS gpkg_extensions (table_name TEXT, column_name TEXT,"
              + " extension_name TEXT NOT NULL, definition TEXT NOT NULL, scope TEXT NOT NULL,"
              + " CONSTRAINT ge_tce UNIQUE (table_name, column_name, extension_name))");
    }
  }

  private static void createTables(Connection conn) throws SQLException {
    createExtensionsTable(conn);
    try (Statement s = conn.createStatement()) {
      s.execute(
          "CREATE TABLE IF NOT EXISTS gpkg_data_columns (table_name TEXT NOT NULL, column_name TEXT"
              + " NOT NULL, name TEXT, title TEXT, description TEXT, mime_type TEXT,"
              + " constraint_name TEXT, CONSTRAINT pk_gdc PRIMARY KEY (table_name, column_name),"
              + " CONSTRAINT gdc_tn UNIQUE (table_name, name))");
      s.execute(
          "CREATE TABLE IF NOT EXISTS gpkg_data_column_constraints (constraint_name TEXT NOT NULL,"
              + " constraint_type TEXT NOT NULL, value TEXT, min NUMERIC, min_is_inclusive BOOLEAN,"
              + " max NUMERIC, max_is_inclusive BOOLEAN, description TEXT,"
              + " CONSTRAINT gdcc_ntv UNIQUE (constraint_name, constraint_type, value))");
      // a unique constraint does not stop a second row with a null column name
      for (String table : new String[] {"gpkg_data_columns", "gpkg_data_column_constraints"}) {
        s.execute(
            "INSERT INTO gpkg_extensions SELECT '%1$s', NULL, 'gpkg_schema',"
                    .formatted(table)
                + " 'http://www.geopackage.org/spec121/#extension_schema', 'read-write'"
                + " WHERE NOT EXISTS (SELECT 1 FROM gpkg_extensions WHERE table_name = '"
                + table
                + "')");
      }
    }
  }

  /** Removes what is recorded about the columns of a table that is being deleted. */
  static void drop(Connection conn, String table) throws SQLException {
    if (!exists(conn, "gpkg_data_columns")) return;
    try (PreparedStatement ps =
        conn.prepareStatement("DELETE FROM gpkg_data_columns WHERE table_name = ?")) {
      ps.setString(1, table);
      ps.executeUpdate();
    }
  }
}
