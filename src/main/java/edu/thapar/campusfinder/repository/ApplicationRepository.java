package edu.thapar.campusfinder.repository;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import org.mindrot.jbcrypt.BCrypt;

/** Creates the original application's schema and preserves existing records. */
public final class ApplicationRepository {
  private ApplicationRepository() {}

  public static void initialize(Path database) throws Exception {
    Files.createDirectories(database.toAbsolutePath().getParent());
    try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + database.toAbsolutePath());
        Statement s = c.createStatement()) {
      s.execute("PRAGMA foreign_keys=ON");
      s.execute("PRAGMA journal_mode=WAL");
      s.execute("PRAGMA busy_timeout=5000");
      try (InputStream in = ApplicationRepository.class.getResourceAsStream("/schema.sql")) {
        String schema =
            new String(Objects.requireNonNull(in).readAllBytes(), StandardCharsets.UTF_8);
        for (String sql : schema.split(";")) if (!sql.isBlank()) s.execute(sql);
      }
      ensureColumns(
          c,
          "chat_rooms",
          Map.of(
              "status",
              "TEXT NOT NULL DEFAULT 'OPEN'",
              "dismissed_by",
              "TEXT",
              "dismissed_at",
              "TEXT",
              "resolve_lost_confirmed",
              "INTEGER NOT NULL DEFAULT 0",
              "resolve_found_confirmed",
              "INTEGER NOT NULL DEFAULT 0",
              "resolved_at",
              "TEXT"));
      ensureColumns(
          c,
          "messages",
          Map.of("attachment_url", "TEXT", "attachment_type", "TEXT", "attachment_name", "TEXT"));
      s.execute(
          "CREATE TABLE IF NOT EXISTS auth_sessions(token_hash TEXT PRIMARY KEY,user_id TEXT NOT"
              + " NULL REFERENCES users(id) ON DELETE CASCADE,expires_at INTEGER NOT NULL)");
      s.execute(
          "CREATE TABLE IF NOT EXISTS uploads(filename TEXT PRIMARY KEY,owner_id TEXT NOT NULL"
              + " REFERENCES users(id) ON DELETE CASCADE,content_type TEXT NOT NULL,size_bytes"
              + " INTEGER NOT NULL,created_at TEXT NOT NULL)");
      s.execute(
          "INSERT OR IGNORE INTO"
              + " complaints(id,room_id,reporter_id,reported_user_id,created_at,updated_at) SELECT"
              + " lower(hex(randomblob(16))),id,dismissed_by,CASE WHEN"
              + " dismissed_by=lost_reporter_id THEN found_reporter_id ELSE lost_reporter_id"
              + " END,COALESCE(dismissed_at,created_at),COALESCE(dismissed_at,created_at) FROM"
              + " chat_rooms WHERE status='DISMISSED' AND dismissed_by IS NOT NULL");
    }
  }

  private static void ensureColumns(Connection c, String table, Map<String, String> definitions)
      throws SQLException {
    Set<String> existing = new HashSet<>();
    try (Statement s = c.createStatement();
        ResultSet r = s.executeQuery("PRAGMA table_info(" + table + ")")) {
      while (r.next()) existing.add(r.getString("name"));
    }
    try (Statement s = c.createStatement()) {
      for (var e : definitions.entrySet())
        if (!existing.contains(e.getKey()))
          s.execute("ALTER TABLE " + table + " ADD COLUMN " + e.getKey() + " " + e.getValue());
    }
  }

  public static void seed(FeatureRepository db) throws Exception {
    if (!db.query("SELECT id FROM users LIMIT 1").isEmpty()) return;
    String now = Instant.now().toString(), hash = BCrypt.hashpw("Student@123", BCrypt.gensalt(10));
    try (Connection c = db.connect()) {
      c.setAutoCommit(false);
      try {
        db.update(
            c,
            "INSERT INTO users VALUES(?,?,?,?,?,?,?)",
            "user-admin-001",
            "admin@campus.edu",
            BCrypt.hashpw("Admin@123", BCrypt.gensalt(10)),
            "Campus Security Admin",
            "ADMIN",
            "555-0100",
            now);
        db.update(
            c,
            "INSERT INTO users VALUES(?,?,?,?,?,?,?)",
            "user-alex-002",
            "alex.chen@campus.edu",
            hash,
            "Alex Chen",
            "USER",
            "555-0101",
            now);
        db.update(
            c,
            "INSERT INTO users VALUES(?,?,?,?,?,?,?)",
            "user-priya-003",
            "priya.patel@campus.edu",
            hash,
            "Priya Patel",
            "USER",
            "555-0102",
            now);
        db.update(
            c,
            "INSERT INTO users VALUES(?,?,?,?,?,?,?)",
            "user-marcus-004",
            "marcus.johnson@campus.edu",
            hash,
            "Marcus Johnson",
            "USER",
            "555-0103",
            now);
        try (InputStream in = ApplicationRepository.class.getResourceAsStream("/demo-items.json")) {
          List<Map<String, Object>> items =
              new ObjectMapper().readValue(in, new TypeReference<>() {});
          for (var r : items)
            db.update(
                c,
                "INSERT INTO"
                    + " items(id,type,title,category,description,location,item_date,image_url,status,reporter_id,created_at)"
                    + " VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                r.get("id"),
                r.get("type"),
                r.get("title"),
                r.get("category"),
                r.get("description"),
                r.get("location"),
                r.get("item_date"),
                r.get("image_url"),
                "OPEN",
                r.get("reporter_id"),
                now);
        }
        c.commit();
      } catch (Exception e) {
        c.rollback();
        throw e;
      }
    }
  }
}
