package dev.jdal.driver.gpkg;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;

/**
 * What GeoPackage records about columns beyond their SQL type (extension {@code gpkg_schema}). As
 * GDAL, jdal uses it to tell that a text column holds JSON; the SQL types are fixed by the standard.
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

  static void registerJson(Connection conn, String table, String column) throws SQLException {
    createTables(conn);
    try (PreparedStatement ps =
        conn.prepareStatement(
            "INSERT OR REPLACE INTO gpkg_data_columns (table_name, column_name, mime_type)"
                + " VALUES (?, ?, ?)")) {
      ps.setString(1, table);
      ps.setString(2, column);
      ps.setString(3, JSON);
      ps.executeUpdate();
    }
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
