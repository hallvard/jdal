package dev.jdal.driver.gpkg;

import static dev.jdal.driver.gpkg.GpkgLayer.lit;
import static dev.jdal.driver.gpkg.GpkgLayer.q;

import dev.jdal.geom.Envelope;
import dev.jdal.geom.Geometry;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;
import org.sqlite.Function;

/**
 * The R-tree spatial index of GeoPackage (extension {@code gpkg_rtree_index}): a virtual table per
 * geometry column, kept up to date by triggers that call SQL functions which the writer has to
 * provide. The statements are those of GDAL.
 */
final class GpkgSpatialIndex {

  private GpkgSpatialIndex() {}

  /** Adds the functions that the triggers call: ST_IsEmpty, ST_MinX, ST_MaxX, ST_MinY, ST_MaxY. */
  static void register(Connection connection) throws SQLException {
    Function.create(
        connection,
        "ST_IsEmpty",
        new Function() {
          @Override
          protected void xFunc() throws SQLException {
            byte[] blob = value_blob(0);
            Boolean empty = blob == null ? null : isEmpty(blob);
            if (empty == null) result();
            else result(empty ? 1 : 0);
          }
        });
    bound(connection, "ST_MinX", Envelope::minX);
    bound(connection, "ST_MaxX", Envelope::maxX);
    bound(connection, "ST_MinY", Envelope::minY);
    bound(connection, "ST_MaxY", Envelope::maxY);
  }

  private static void bound(Connection connection, String name, ToDoubleFunction<Envelope> side)
      throws SQLException {
    Function.create(
        connection,
        name,
        new Function() {
          @Override
          protected void xFunc() throws SQLException {
            byte[] blob = value_blob(0);
            Envelope e = blob == null ? null : envelope(blob);
            if (e == null) result();
            else result(side.applyAsDouble(e));
          }
        });
  }

  /** Null if the blob is not a geometry. */
  private static Boolean isEmpty(byte[] blob) {
    if (blob.length < 8 || blob[0] != 'G' || blob[1] != 'P') return null;
    if ((blob[3] & 0x10) != 0) return true;
    if (((blob[3] >> 1) & 0x7) != 0) return false; // it has an envelope
    try {
      Geometry g = GpkgGeometry.decode(blob);
      return g == null || g.isEmpty();
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  /** From the header if it has one, else from the geometry; null if empty or not a geometry. */
  private static Envelope envelope(byte[] blob) {
    if (!Boolean.FALSE.equals(isEmpty(blob))) return null;
    if (((blob[3] >> 1) & 0x7) != 0 && blob.length >= 40) {
      ByteBuffer b = ByteBuffer.wrap(blob, 8, 32);
      b.order((blob[3] & 1) != 0 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
      double minX = b.getDouble(), maxX = b.getDouble(), minY = b.getDouble();
      return new Envelope(minX, minY, maxX, b.getDouble());
    }
    try {
      Geometry g = GpkgGeometry.decode(blob);
      return g == null || g.isEmpty() ? null : g.envelope();
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  static String name(String table, String column) {
    return "rtree_" + table + "_" + column;
  }

  /** Whether there is an index that is kept up to date. */
  static boolean exists(Connection conn, String table, String column) throws SQLException {
    try (PreparedStatement ps =
        conn.prepareStatement("SELECT COUNT(*) FROM sqlite_master WHERE name IN (?, ?)")) {
      ps.setString(1, name(table, column));
      ps.setString(2, name(table, column) + "_insert");
      try (ResultSet rs = ps.executeQuery()) {
        return rs.next() && rs.getInt(1) == 2;
      }
    }
  }

  /**
   * A condition on the table that accepts the rows whose geometry envelope intersects {@code box},
   * and possibly some that nearly do (the index rounds outwards to 32 bit). Its parameters are the
   * box's minX, maxX, minY and maxY.
   */
  static String condition(String table, String column, String fid) {
    return q(fid)
        + " IN (SELECT id FROM "
        + q(name(table, column))
        + " WHERE maxx >= ? AND minx <= ? AND maxy >= ? AND miny <= ?)";
  }

  /** Creates the index and fills it from the rows that are there. */
  static void create(Connection conn, String table, String column, String fid) throws SQLException {
    String index = q(name(table, column)), t = q(table), c = q(column), i = q(fid);
    String bounds =
        "ST_MinX(NEW.%1$s), ST_MaxX(NEW.%1$s), ST_MinY(NEW.%1$s), ST_MaxY(NEW.%1$s)".formatted(c);
    String hasGeometry = "(NEW.%1$s NOT NULL AND NOT ST_IsEmpty(NEW.%1$s))".formatted(c);
    String noGeometry = "(NEW.%1$s ISNULL OR ST_IsEmpty(NEW.%1$s))".formatted(c);
    String sameRow = "OLD." + i + " = NEW." + i, otherRow = "OLD." + i + " != NEW." + i;
    String insert = "INSERT OR REPLACE INTO " + index + " VALUES (NEW." + i + ", " + bounds + ")";
    String deleteOld = "DELETE FROM " + index + " WHERE id = OLD." + i;

    List<String> statements = new ArrayList<>();
    statements.add(
        "INSERT OR REPLACE INTO gpkg_extensions VALUES ("
            + lit(table)
            + ", "
            + lit(column)
            + ", 'gpkg_rtree_index',"
            + " 'http://www.geopackage.org/spec120/#extension_rtree', 'write-only')");
    statements.add(
        "CREATE VIRTUAL TABLE " + index + " USING rtree(id, minx, maxx, miny, maxy)");
    statements.add(
        "INSERT INTO %1$s SELECT %2$s, ST_MinX(%3$s), ST_MaxX(%3$s), ST_MinY(%3$s), ST_MaxY(%3$s)"
                .formatted(index, i, c)
            + " FROM %s WHERE %2$s NOT NULL AND NOT ST_IsEmpty(%2$s)".formatted(t, c));
    statements.add(
        trigger(table, column, "insert", "AFTER INSERT ON " + t, hasGeometry, insert));
    String onColumn = "AFTER UPDATE OF " + c + " ON " + t;
    String onAny = "AFTER UPDATE ON " + t;
    boolean since14 = userVersion(conn) >= 10400;
    if (since14) {
      String hadGeometry = "(OLD.%1$s NOT NULL AND NOT ST_IsEmpty(OLD.%1$s))".formatted(c);
      String hadNone = "(OLD.%1$s ISNULL OR ST_IsEmpty(OLD.%1$s))".formatted(c);
      statements.add(
          trigger(
              table,
              column,
              "update6",
              onColumn,
              sameRow + " AND " + hasGeometry + " AND " + hadGeometry,
              ("UPDATE %s SET minx = ST_MinX(NEW.%2$s), maxx = ST_MaxX(NEW.%2$s),"
                          + " miny = ST_MinY(NEW.%2$s), maxy = ST_MaxY(NEW.%2$s)")
                      .formatted(index, c)
                  + " WHERE id = NEW."
                  + i));
      statements.add(
          trigger(
              table,
              column,
              "update7",
              onColumn,
              sameRow + " AND " + hasGeometry + " AND " + hadNone,
              "INSERT INTO " + index + " VALUES (NEW." + i + ", " + bounds + ")"));
    } else {
      statements.add(
          trigger(table, column, "update1", onColumn, sameRow + " AND " + hasGeometry, insert));
    }
    statements.add(
        trigger(table, column, "update2", onColumn, sameRow + " AND " + noGeometry, deleteOld));
    statements.add(
        trigger(
            table,
            column,
            since14 ? "update5" : "update3",
            onAny,
            otherRow + " AND " + hasGeometry,
            deleteOld + "; " + insert));
    statements.add(
        trigger(
            table,
            column,
            "update4",
            onAny,
            otherRow + " AND " + noGeometry,
            "DELETE FROM " + index + " WHERE id IN (OLD." + i + ", NEW." + i + ")"));
    statements.add(
        trigger(
            table, column, "delete", "AFTER DELETE ON " + t, "OLD." + c + " NOT NULL", deleteOld));

    GpkgDataColumns.createExtensionsTable(conn);
    try (Statement s = conn.createStatement()) {
      for (String sql : statements) s.execute(sql);
    }
  }

  private static String trigger(
      String table, String column, String suffix, String event, String when, String action) {
    return "CREATE TRIGGER "
        + q(name(table, column) + "_" + suffix)
        + " "
        + event
        + " WHEN "
        + when
        + " BEGIN "
        + action
        + "; END";
  }

  private static int userVersion(Connection conn) throws SQLException {
    try (Statement s = conn.createStatement();
        ResultSet rs = s.executeQuery("PRAGMA user_version")) {
      return rs.next() ? rs.getInt(1) : 0;
    }
  }

  /** Removes the index and its registration; the triggers go with the table. */
  static void drop(Connection conn, String table) throws SQLException {
    List<String> columns = new ArrayList<>();
    try (Statement s = conn.createStatement()) {
      try (ResultSet rs =
          s.executeQuery("SELECT 1 FROM sqlite_master WHERE name = 'gpkg_extensions'")) {
        if (!rs.next()) return;
      }
      try (ResultSet rs =
          s.executeQuery(
              "SELECT column_name FROM gpkg_extensions WHERE extension_name = 'gpkg_rtree_index'"
                  + " AND table_name = "
                  + lit(table))) {
        while (rs.next()) columns.add(rs.getString(1));
      }
      for (String column : columns) s.execute("DROP TABLE IF EXISTS " + q(name(table, column)));
      s.execute("DELETE FROM gpkg_extensions WHERE table_name = " + lit(table));
    }
  }
}
