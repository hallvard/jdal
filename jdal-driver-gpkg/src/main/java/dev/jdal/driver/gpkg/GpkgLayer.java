package dev.jdal.driver.gpkg;

import dev.jdal.core.*;
import dev.jdal.feature.*;
import dev.jdal.geom.*;
import dev.jdal.sql.DatabaseFilter;
import dev.jdal.sql.FilterNames;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** A GeoPackage feature table. */
final class GpkgLayer implements Layer {

  /** The GeoPackage form of a date time, always with seconds and milliseconds. */
  private static final DateTimeFormatter DATE_TIME =
      DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS", Locale.ROOT);

  /** Earlier versions of jdal wrote a time on the whole hour without its seconds. */
  private static final Pattern NO_SECONDS = Pattern.compile("(.*T\\d{2}:\\d{2})(\\.000Z)");

  private static String repairDateTime(String text) {
    var m = NO_SECONDS.matcher(text);
    return m.matches() ? m.group(1) + ":00" + m.group(2) : text;
  }

  private final GpkgDataset dataset;
  private final Connection conn;
  private final String table;
  private final String fidColumn;
  private final String geomColumn;
  private final int srsId;
  private volatile FeatureType type;

  /** Column name of each attribute field, in field order. */
  private final List<String> fieldColumns;

  private Envelope extent;
  private boolean extentDirty;

  /** A new layer gets its spatial index when it is first synced, i.e. after the bulk of it. */
  private boolean indexPending;

  private GpkgLayer(
      GpkgDataset dataset,
      Connection conn,
      String table,
      String fidColumn,
      String geomColumn,
      int srsId,
      FeatureType type,
      List<String> fieldColumns,
      Envelope extent) {
    this.dataset = dataset;
    this.conn = conn;
    this.table = table;
    this.fidColumn = fidColumn;
    this.geomColumn = geomColumn;
    this.srsId = srsId;
    this.type = type;
    this.fieldColumns = new ArrayList<>(fieldColumns);
    this.extent = extent;
  }

  static String q(String identifier) {
    return '"' + identifier.replace("\"", "\"\"") + '"';
  }

  static String lit(String s) {
    return "'" + s.replace("'", "''") + "'";
  }

  // ------------------------------------------------------------------ open / create

  static GpkgLayer open(GpkgDataset ds, Connection conn, String table) throws SQLException {
    String geomCol = null, geomTypeName = "GEOMETRY";
    int srsId = 0, z = 0, m = 0;
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT column_name, geometry_type_name, srs_id, z, m FROM gpkg_geometry_columns WHERE"
                + " table_name = ?")) {
      ps.setString(1, table);
      try (ResultSet rs = ps.executeQuery()) {
        if (rs.next()) {
          geomCol = rs.getString(1);
          geomTypeName = rs.getString(2);
          srsId = rs.getInt(3);
          z = rs.getInt(4);
          m = rs.getInt(5);
        }
      }
    }
    Envelope extent = null;
    String identifier = table;
    try (PreparedStatement ps =
        conn.prepareStatement(
            "SELECT min_x, min_y, max_x, max_y FROM gpkg_contents WHERE table_name = ?")) {
      ps.setString(1, table);
      try (ResultSet rs = ps.executeQuery()) {
        if (rs.next()) {
          double a = rs.getDouble(1);
          boolean has = !rs.wasNull();
          double b = rs.getDouble(2), c = rs.getDouble(3), d = rs.getDouble(4);
          if (has) extent = new Envelope(a, b, c, d);
        }
      }
    }
    String fid = null;
    List<FieldDefn> fields = new ArrayList<>();
    List<String> columns = new ArrayList<>();
    try (Statement s = conn.createStatement();
        ResultSet rs = s.executeQuery("PRAGMA table_info(" + q(table) + ")")) {
      while (rs.next()) {
        String name = rs.getString("name");
        String declared = rs.getString("type");
        boolean notNull = rs.getInt("notnull") != 0;
        String dflt = rs.getString("dflt_value");
        boolean pk = rs.getInt("pk") != 0;
        if (name.equals(geomCol)) continue;
        if (pk
            && fid == null
            && declared != null
            && declared.toUpperCase(Locale.ROOT).startsWith("INT")) {
          fid = name;
          continue;
        }
        fields.add(GpkgTypes.fieldFor(name, declared).withNullable(!notNull).withDefault(dflt));
        columns.add(name);
      }
    }
    if (fid == null) fid = "rowid";
    Set<String> json = GpkgDataColumns.jsonColumns(conn, table);
    for (int k = 0; k < fields.size(); k++) {
      FieldDefn f = fields.get(k);
      if (f.type() == FieldType.STRING && json.contains(columns.get(k))) {
        fields.set(k, f.withType(FieldType.STRING, FieldSubType.JSON));
      }
    }
    Map<String, FieldDomain> domains = GpkgDataColumns.domains(conn, table);
    for (int k = 0; k < fields.size(); k++) {
      FieldDomain domain = domains.get(columns.get(k));
      if (domain != null) fields.set(k, fields.get(k).withDomain(domain));
    }
    List<GeomFieldDefn> geoms =
        geomCol == null
            ? List.of()
            : List.of(
                new GeomFieldDefn(
                    geomCol,
                    GpkgDataset.geometryType(geomTypeName),
                    GpkgDataset.dimension(z, m),
                    ds.readSrs(srsId),
                    true));
    FeatureType type = new FeatureType(table, fields, geoms);
    return new GpkgLayer(ds, conn, table, fid, geomCol, srsId, type, columns, extent);
  }

  static GpkgLayer create(
      GpkgDataset ds, Connection conn, FeatureType requested, Map<String, String> options)
      throws SQLException {
    Map<String, String> opt = new HashMap<>();
    options.forEach((k, v) -> opt.put(k.toUpperCase(Locale.ROOT), v));
    String table = requested.name();
    String fid = opt.getOrDefault("FID", "fid");
    GeomFieldDefn g = requested.geomFields().isEmpty() ? null : requested.geomFields().getFirst();
    String geomName =
        opt.getOrDefault("GEOMETRY_NAME", g != null && !g.name().isEmpty() ? g.name() : "geom");
    int srs = g == null ? 0 : ds.ensureSrs(g.srs());

    StringBuilder sql =
        new StringBuilder(
            "CREATE TABLE "
                + q(table)
                + " ("
                + q(fid)
                + " INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL");
    String geomType =
        g == null || g.type() == GeometryType.UNKNOWN
            ? "GEOMETRY"
            : g.type().displayName().toUpperCase(Locale.ROOT);
    // declared with the geometry type, as the standard requires; the values are blobs
    if (g != null) sql.append(", ").append(q(geomName)).append(' ').append(geomType);
    List<String> columns = new ArrayList<>();
    List<FieldDefn> fields = new ArrayList<>();
    for (FieldDefn f : requested.fields()) {
      sql.append(", ").append(q(f.name())).append(' ').append(GpkgTypes.sqlType(f));
      if (!f.nullable()) sql.append(" NOT NULL");
      if (f.unique()) sql.append(" UNIQUE");
      if (f.defaultValue() != null) sql.append(" DEFAULT ").append(f.defaultValue());
      columns.add(f.name());
      fields.add(f);
    }
    sql.append(')');
    conn.setAutoCommit(false);
    try (Statement s = conn.createStatement()) {
      s.execute(sql.toString());
    }
    for (FieldDefn f : fields) GpkgDataColumns.register(conn, table, f);
    String identifier = opt.getOrDefault("IDENTIFIER", table);
    try (PreparedStatement ps =
        conn.prepareStatement(
            "INSERT INTO gpkg_contents (table_name, data_type, identifier, description, srs_id)"
                + " VALUES (?, ?, ?, ?, ?)")) {
      ps.setString(1, table);
      ps.setString(2, g == null ? "attributes" : "features");
      ps.setString(3, identifier);
      ps.setString(4, opt.get("DESCRIPTION"));
      if (g == null) ps.setNull(5, Types.INTEGER);
      else ps.setInt(5, srs);
      ps.executeUpdate();
    }
    List<GeomFieldDefn> geoms = List.of();
    if (g != null) {
      Dimension d = g.dimension();
      try (PreparedStatement ps =
          conn.prepareStatement("INSERT INTO gpkg_geometry_columns VALUES (?, ?, ?, ?, ?, ?)")) {
        ps.setString(1, table);
        ps.setString(2, geomName);
        ps.setString(3, geomType);
        ps.setInt(4, srs);
        ps.setInt(5, d.hasZ() ? 1 : 0);
        ps.setInt(6, d.hasM() ? 1 : 0);
        ps.executeUpdate();
      }
      geoms = List.of(new GeomFieldDefn(geomName, g.type(), g.dimension(), g.srs(), true));
    }
    GpkgLayer layer =
        new GpkgLayer(
            ds,
            conn,
            table,
            fid,
            g == null ? null : geomName,
            srs,
            new FeatureType(table, fields, geoms),
            columns,
            null);
    String index = opt.getOrDefault("SPATIAL_INDEX", "YES");
    layer.indexPending =
        g != null && !index.equalsIgnoreCase("NO") && !index.equalsIgnoreCase("FALSE");
    return layer;
  }

  // ------------------------------------------------------------------ reading

  @Override
  public String name() {
    return table;
  }

  @Override
  public FeatureType type() {
    return type;
  }

  @Override
  public Set<Capability> capabilities() {
    EnumSet<Capability> c =
        EnumSet.of(
            Capability.RANDOM_READ,
            Capability.FAST_FEATURE_COUNT,
            Capability.TRANSACTIONS,
            Capability.Z_GEOMETRIES,
            Capability.MEASURED_GEOMETRIES);
    if (extent != null) c.add(Capability.FAST_EXTENT);
    if (dataset.writable()) {
      c.addAll(
          EnumSet.of(
              Capability.SEQUENTIAL_WRITE,
              Capability.RANDOM_WRITE,
              Capability.CREATE_FIELD,
              Capability.DELETE_FEATURE));
    }
    return c;
  }

  private String selectList() {
    StringBuilder sb = new StringBuilder(q(fidColumn));
    if (geomColumn != null) sb.append(", ").append(q(geomColumn));
    for (String c : fieldColumns) sb.append(", ").append(q(c));
    return sb.toString();
  }

  private Stream<Feature> query(String where, List<?> params, long limit) {
    return query(where, params, limit, 0);
  }

  private Stream<Feature> query(String where, List<?> params, long limit, long offset) {
    String sql =
        "SELECT "
            + selectList()
            + " FROM "
            + q(table)
            + (where == null ? "" : " WHERE " + where)
            + " ORDER BY "
            + q(fidColumn)
            // SQLite only accepts OFFSET after LIMIT, where -1 means all
            + (limit >= 0 || offset > 0 ? " LIMIT " + limit : "")
            + (offset > 0 ? " OFFSET " + offset : "");
    try {
      PreparedStatement ps = conn.prepareStatement(sql);
      for (int i = 0; i < params.size(); i++) ps.setObject(i + 1, params.get(i));
      ResultSet rs = ps.executeQuery();
      FeatureType t = type;
      Iterator<Feature> it =
          new Iterator<>() {
            boolean fetched, has;

            @Override
            public boolean hasNext() {
              if (!fetched) {
                try {
                  has = rs.next();
                } catch (SQLException e) {
                  throw new JdalException("Read failed: " + e.getMessage(), e);
                }
                fetched = true;
              }
              return has;
            }

            @Override
            public Feature next() {
              if (!hasNext()) throw new NoSuchElementException();
              fetched = false;
              try {
                return readRow(rs, t);
              } catch (SQLException e) {
                throw new JdalException("Read failed: " + e.getMessage(), e);
              }
            }
          };
      return java.util.stream.StreamSupport.stream(
              Spliterators.spliteratorUnknownSize(it, Spliterator.ORDERED | Spliterator.NONNULL),
              false)
          .onClose(
              () -> {
                try {
                  rs.close();
                  ps.close();
                } catch (SQLException e) {
                  throw new JdalException("Close failed: " + e.getMessage(), e);
                }
              });
    } catch (SQLException e) {
      throw new JdalException("Query failed: " + e.getMessage(), e);
    }
  }

  private Feature readRow(ResultSet rs, FeatureType t) throws SQLException {
    long fid = rs.getLong(1);
    int col = 2;
    Geometry g = null;
    if (geomColumn != null) {
      byte[] blob = rs.getBytes(col++);
      if (blob != null) {
        try {
          g = GpkgGeometry.decode(blob);
        } catch (IllegalArgumentException e) {
          throw new JdalException(
              "Corrupt geometry in " + table + " fid " + fid + ": " + e.getMessage(), e);
        }
      }
    }
    List<Object> values = new ArrayList<>(fieldColumns.size());
    for (FieldDefn f : t.fields()) {
      Object v = rs.getObject(col++);
      if (f.type() == FieldType.DATETIME && v instanceof String s) v = repairDateTime(s);
      values.add(v == null ? null : FieldValues.coerce(f, v));
    }
    List<Geometry> geoms = geomColumn == null ? List.of() : java.util.Collections.singletonList(g);
    return new Feature(t, fid, values, geoms);
  }

  @Override
  public Stream<Feature> features() {
    return query(null, List.of(), -1);
  }

  @Override
  public Stream<Feature> features(Query unreduced) {
    if (unreduced.isUnrestricted()) return features();
    Query query = unreduced.withoutImpliedWhere();
    if (query.bbox() == null
        && query.filter() == null
        && query.spatial() == null
        && query.where() == null) return query(null, List.of(), query.limit());
    // the database preselects, the tests here decide
    Predicate<Feature> sql =
        query.where() == null ? null : SqlEngine.require().compileFilter(type, query.where());
    Stream<Feature> s =
        preselect(query).filter(f -> query.matches(f) && (sql == null || sql.test(f)));
    return query.limit() >= 0 ? s.limit(query.limit()) : s;
  }

  @Override
  public Stream<Feature> features(Query query, long offset) {
    boolean filtered =
        query.where() != null
            || query.bbox() != null
            || query.filter() != null
            || query.spatial() != null;
    return offset > 0 && !filtered
        ? query(null, List.of(), query.limit(), offset)
        : Layer.super.features(query, offset);
  }

  private static final int MAX_VALUES = 30_000;

  /**
   * The rows that may match the query, as far as SQLite can tell from the spatial index and the
   * columns; all rows if it cannot.
   */
  private Stream<Feature> preselect(Query query) {
    List<String> conditions = new ArrayList<>();
    List<Object> parameters = new ArrayList<>();
    try {
      if (hasSpatialIndex()) {
        // each box by itself: a geometry can reach both without reaching where they overlap
        if (query.bbox() != null) inBox(query.bbox(), conditions, parameters);
        SpatialFilter spatial = query.spatial();
        if (spatial != null && spatial.op().needsEnvelopeOverlap()) {
          inBox(spatial.envelope(), conditions, parameters);
        }
      }
      if (query.filter() instanceof ValueFilter v) {
        for (var e : v.values().entrySet()) {
          int i = type.requireFieldIndex(e.getKey());
          // SQLite limits the number of parameters: very many values are only tested here
          if (type.fields().get(i).type() == FieldType.STRING
              && e.getValue().size() <= MAX_VALUES) {
            conditions.add(
                e.getValue().isEmpty()
                    ? "0"
                    : q(fieldColumns.get(i))
                        + " IN ("
                        + String.join(",", Collections.nCopies(e.getValue().size(), "?"))
                        + ")");
            parameters.addAll(e.getValue());
          }
        }
      }
      if (query.where() != null) {
        DatabaseFilter.Condition c =
            DatabaseFilter.translate(query.where(), this::column, GpkgFilter.DIALECT);
        if (c != null) {
          conditions.add(c.sql());
          parameters.addAll(c.parameters());
        }
      }
      if (conditions.isEmpty()) return features();
      return query(String.join(" AND ", conditions), parameters, -1);
    } catch (SQLException | JdalException e) {
      Diagnostics.warn("Filtering all features of " + table + " here: " + e.getMessage());
      return features();
    }
  }

  private boolean hasSpatialIndex() throws SQLException {
    return geomColumn != null && GpkgSpatialIndex.exists(conn, table, geomColumn);
  }

  private void inBox(Envelope box, List<String> conditions, List<Object> parameters) {
    conditions.add(GpkgSpatialIndex.condition(table, geomColumn, fidColumn));
    parameters.addAll(List.of(box.minX(), box.maxX(), box.minY(), box.maxY()));
  }

  private DatabaseFilter.Column column(String property) {
    FeatureType t = type;
    int i = FilterNames.resolve(t, property);
    if (i == FilterNames.FID)
      return new DatabaseFilter.Column(q(fidColumn), DatabaseFilter.Kind.INTEGER);
    if (i < 0) return null;
    FieldDefn f = t.fields().get(i);
    FieldSubType sub = f.subType();
    DatabaseFilter.Kind kind =
        switch (f.type()) {
          case INTEGER, INTEGER64 ->
              sub == FieldSubType.BOOLEAN
                  ? DatabaseFilter.Kind.OTHER
                  : DatabaseFilter.Kind.INTEGER;
          case REAL ->
              sub == FieldSubType.FLOAT32 ? DatabaseFilter.Kind.OTHER : DatabaseFilter.Kind.REAL;
          case STRING -> DatabaseFilter.Kind.TEXT;
          default -> DatabaseFilter.Kind.OTHER; // dates are texts of varying form
        };
    return new DatabaseFilter.Column(q(fieldColumns.get(i)), kind);
  }

  @Override
  public long count() {
    try (Statement s = conn.createStatement();
        ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM " + q(table))) {
      return rs.next() ? rs.getLong(1) : 0;
    } catch (SQLException e) {
      throw new JdalException("Count failed: " + e.getMessage(), e);
    }
  }

  @Override
  public Optional<Envelope> extent() {
    if (extent != null && !extent.isEmpty()) return Optional.of(extent);
    return Layer.super.extent();
  }

  @Override
  public Optional<Feature> feature(long fid) {
    try (Stream<Feature> s = query(q(fidColumn) + " = ?", List.of(fid), -1)) {
      return s.findFirst();
    }
  }

  /** Compared by the database, so that an index on the column serves. */
  @Override
  public Optional<Feature> featureByValue(String field, String value) {
    int i = type().requireFieldIndex(field);
    if (type().fields().get(i).type() != FieldType.STRING) {
      return Layer.super.featureByValue(field, value);
    }
    try (Stream<Feature> s = query(q(fieldColumns.get(i)) + " = ?", List.of(value), 1)) {
      return s.findFirst();
    }
  }

  // ------------------------------------------------------------------ writing

  private void begin() throws SQLException {
    if (conn.getAutoCommit()) conn.setAutoCommit(false);
  }

  private void bind(PreparedStatement ps, int idx, FieldDefn f, Object v) throws SQLException {
    if (v == null) {
      ps.setNull(idx, Types.NULL);
      return;
    }
    switch (v) {
      case Integer i -> ps.setInt(idx, i);
      case Long l -> ps.setLong(idx, l);
      case Double d -> ps.setDouble(idx, d);
      case byte[] b -> ps.setBytes(idx, b);
      case OffsetDateTime o ->
          ps.setString(idx, DATE_TIME.format(o.withOffsetSameInstant(ZoneOffset.UTC)) + "Z");
      case LocalDateTime t -> ps.setString(idx, DATE_TIME.format(t));
      case List<?> l -> ps.setString(idx, GpkgTypes.listToJson(l));
      default -> ps.setString(idx, v.toString());
    }
  }

  @Override
  public synchronized Feature insert(Feature f) {
    checkWritable();
    checkShape(f);
    try {
      begin();
      StringBuilder cols = new StringBuilder(), marks = new StringBuilder();
      if (f.hasFid()) {
        cols.append(q(fidColumn));
        marks.append('?');
      }
      if (geomColumn != null) {
        if (cols.length() > 0) {
          cols.append(", ");
          marks.append(", ");
        }
        cols.append(q(geomColumn));
        marks.append('?');
      }
      for (String c : fieldColumns) {
        if (cols.length() > 0) {
          cols.append(", ");
          marks.append(", ");
        }
        cols.append(q(c));
        marks.append('?');
      }
      String sql =
          cols.length() == 0
              ? "INSERT INTO " + q(table) + " DEFAULT VALUES"
              : "INSERT INTO " + q(table) + " (" + cols + ") VALUES (" + marks + ")";
      long fid;
      try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
        int i = 1;
        if (f.hasFid()) ps.setLong(i++, f.fid());
        if (geomColumn != null) bindGeometry(ps, i++, f.geometry());
        for (int k = 0; k < fieldColumns.size(); k++) bind(ps, i++, type.fields().get(k), f.get(k));
        ps.executeUpdate();
        fid = f.hasFid() ? f.fid() : lastInsertRowid();
      }
      return new Feature(type, fid, f.values(), f.geometries());
    } catch (SQLException e) {
      throw new JdalException("Insert failed: " + e.getMessage(), e);
    }
  }

  private long lastInsertRowid() throws SQLException {
    try (Statement s = conn.createStatement();
        ResultSet rs = s.executeQuery("SELECT last_insert_rowid()")) {
      rs.next();
      return rs.getLong(1);
    }
  }

  private void bindGeometry(PreparedStatement ps, int idx, Geometry g) throws SQLException {
    if (g == null) {
      ps.setNull(idx, Types.NULL);
      return;
    }
    ps.setBytes(idx, GpkgGeometry.encode(g, srsId));
    if (!g.isEmpty()) {
      Envelope e = g.envelope();
      extent = extent == null ? e : extent.union(e);
      extentDirty = true;
    }
  }

  @Override
  public synchronized void update(Feature f) {
    checkWritable();
    checkShape(f);
    try {
      begin();
      StringBuilder set = new StringBuilder();
      if (geomColumn != null) set.append(q(geomColumn)).append(" = ?");
      for (String c : fieldColumns) {
        if (set.length() > 0) set.append(", ");
        set.append(q(c)).append(" = ?");
      }
      if (set.length() == 0) return;
      try (PreparedStatement ps =
          conn.prepareStatement(
              "UPDATE " + q(table) + " SET " + set + " WHERE " + q(fidColumn) + " = ?")) {
        int i = 1;
        if (geomColumn != null) bindGeometry(ps, i++, f.geometry());
        for (int k = 0; k < fieldColumns.size(); k++) bind(ps, i++, type.fields().get(k), f.get(k));
        ps.setLong(i, f.fid());
        if (ps.executeUpdate() == 0)
          throw new JdalException("No feature with fid " + f.fid() + " in " + table);
      }
    } catch (SQLException e) {
      throw new JdalException("Update failed: " + e.getMessage(), e);
    }
  }

  @Override
  public synchronized boolean delete(long fid) {
    checkWritable();
    try {
      begin();
      try (PreparedStatement ps =
          conn.prepareStatement("DELETE FROM " + q(table) + " WHERE " + q(fidColumn) + " = ?")) {
        ps.setLong(1, fid);
        return ps.executeUpdate() > 0;
      }
    } catch (SQLException e) {
      throw new JdalException("Delete failed: " + e.getMessage(), e);
    }
  }

  @Override
  public synchronized void addField(FieldDefn field) {
    checkWritable();
    try {
      begin();
      try (Statement s = conn.createStatement()) {
        s.execute(
            "ALTER TABLE "
                + q(table)
                + " ADD COLUMN "
                + q(field.name())
                + " "
                + GpkgTypes.sqlType(field));
      }
      GpkgDataColumns.register(conn, table, field);
      fieldColumns.add(field.name());
      type = type.addField(field);
    } catch (SQLException e) {
      throw new JdalException("Cannot add field: " + e.getMessage(), e);
    }
  }

  private void checkWritable() {
    if (!dataset.writable()) throw new JdalException("GeoPackage opened read-only");
  }

  private void checkShape(Feature f) {
    if (f.values().size() != type.fields().size()
        || f.geometries().size() != type.geomFields().size()) {
      throw new JdalException("Feature does not fit layer " + table);
    }
  }

  @Override
  public synchronized void sync() {
    if (!dataset.writable()) return;
    try {
      if (extentDirty && extent != null) {
        try (PreparedStatement ps =
            conn.prepareStatement(
                "UPDATE gpkg_contents SET min_x=?, min_y=?, max_x=?, max_y=?, "
                    + "last_change=strftime('%Y-%m-%dT%H:%M:%fZ','now') WHERE table_name=?")) {
          ps.setDouble(1, extent.minX());
          ps.setDouble(2, extent.minY());
          ps.setDouble(3, extent.maxX());
          ps.setDouble(4, extent.maxY());
          ps.setString(5, table);
          ps.executeUpdate();
        }
        extentDirty = false;
      }
      if (indexPending) {
        GpkgSpatialIndex.create(conn, table, geomColumn, fidColumn);
        indexPending = false;
      }
      if (!conn.getAutoCommit()) conn.commit();
    } catch (SQLException e) {
      throw new JdalException("Sync failed: " + e.getMessage(), e);
    }
  }
}
