package edu.thapar.campusfinder.repository;

import java.nio.file.*;
import java.sql.*;
import java.util.*;

/** Uses the existing website database; does not replace its users, items or chats. */
public final class FeatureRepository {
  private final String url;

  public FeatureRepository(Path database) throws SQLException {
    url = "jdbc:sqlite:" + database.toAbsolutePath();
    try (Connection c = connect();
        Statement s = c.createStatement()) {
      s.execute(
          "CREATE TABLE IF NOT EXISTS java_activity(id INTEGER PRIMARY KEY AUTOINCREMENT,user_id"
              + " TEXT NOT NULL,event TEXT NOT NULL,detail TEXT NOT NULL,created_at TEXT NOT"
              + " NULL)");
    }
  }

  public Connection connect() throws SQLException {
    Connection c = DriverManager.getConnection(url);
    try (Statement s = c.createStatement()) {
      s.execute("PRAGMA foreign_keys=ON");
      s.execute("PRAGMA busy_timeout=5000");
    }
    return c;
  }

  public List<Map<String, Object>> query(String sql, Object... args) throws SQLException {
    try (Connection c = connect()) {
      return query(c, sql, args);
    }
  }

  public List<Map<String, Object>> query(Connection c, String sql, Object... args)
      throws SQLException {
    try (PreparedStatement ps = c.prepareStatement(sql)) {
      bind(ps, args);
      try (ResultSet rs = ps.executeQuery()) {
        List<Map<String, Object>> rows = new ArrayList<>();
        ResultSetMetaData meta = rs.getMetaData();
        while (rs.next()) {
          Map<String, Object> row = new LinkedHashMap<>();
          for (int i = 1; i <= meta.getColumnCount(); i++)
            row.put(meta.getColumnLabel(i), rs.getObject(i));
          rows.add(row);
        }
        return rows;
      }
    }
  }

  public void update(String sql, Object... args) throws SQLException {
    try (Connection c = connect()) {
      update(c, sql, args);
    }
  }

  public void update(Connection c, String sql, Object... args) throws SQLException {
    try (PreparedStatement ps = c.prepareStatement(sql)) {
      bind(ps, args);
      ps.executeUpdate();
    }
  }

  private void bind(PreparedStatement ps, Object[] args) throws SQLException {
    for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
  }

  // Overloads are called by the website's actual search controls.
  public List<Map<String, Object>> searchReports(String userId, String keyword)
      throws SQLException {
    return searchReports(userId, keyword, "");
  }

  public List<Map<String, Object>> searchReports(String userId, String keyword, String category)
      throws SQLException {
    return searchReports(userId, keyword, category, "");
  }

  public List<Map<String, Object>> searchReports(
      String userId, String keyword, String category, String location) throws SQLException {
    String sql =
        "SELECT i.*,m.id AS match_id,m.status AS match_status,cr.id AS chat_room_id FROM items i"
            + " LEFT JOIN matches m ON (i.id=m.lost_item_id OR i.id=m.found_item_id) AND"
            + " m.status='APPROVED' LEFT JOIN chat_rooms cr ON cr.match_id=m.id WHERE"
            + " i.reporter_id=? AND (lower(i.title) LIKE ? OR lower(i.description) LIKE ?)";
    List<Object> args =
        new ArrayList<>(
            List.of(
                userId,
                "%" + keyword.toLowerCase(Locale.ROOT) + "%",
                "%" + keyword.toLowerCase(Locale.ROOT) + "%"));
    if (!category.isBlank()) {
      sql += " AND lower(i.category)=lower(?)";
      args.add(category);
    }
    if (!location.isBlank()) {
      sql += " AND lower(i.location) LIKE ?";
      args.add("%" + location.toLowerCase(Locale.ROOT) + "%");
    }
    return query(sql + " ORDER BY i.created_at DESC", args.toArray());
  }
}
