package edu.thapar.campusfinder;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.sql.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkerTransactionTest {
  @TempDir Path temp;

  @Test
  void failedSecondItemUpdateRollsBackBothClosuresAndConfirmation() throws Exception {
    Path file = temp.resolve("existing.db");
    try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + file);
        Statement s = c.createStatement()) {
      s.execute("CREATE TABLE users(id TEXT,full_name TEXT,role TEXT)");
      s.execute("INSERT INTO users VALUES('owner','Owner','USER'),('finder','Finder','USER')");
      s.execute(
          "CREATE TABLE items(id TEXT,type TEXT,title TEXT,category TEXT,description TEXT,location"
              + " TEXT,item_date TEXT,status TEXT,reporter_id TEXT,created_at TEXT)");
      s.execute(
          "INSERT INTO items VALUES('lost','LOST','Phone','Electronics','Black"
              + " phone','Library','2026-01-01','MATCHED','owner','2026-01-01'),('found','FOUND','Phone','Electronics','Black"
              + " phone','Library','2026-01-01','MATCHED','finder','2026-01-01')");
      s.execute("CREATE TABLE matches(id TEXT,lost_item_id TEXT,found_item_id TEXT)");
      s.execute("INSERT INTO matches VALUES('match','lost','found')");
      s.execute(
          "CREATE TABLE chat_rooms(id TEXT,match_id TEXT,lost_reporter_id TEXT,found_reporter_id"
              + " TEXT,status TEXT,resolve_lost_confirmed INTEGER,resolve_found_confirmed"
              + " INTEGER,resolved_at TEXT)");
      s.execute("INSERT INTO chat_rooms VALUES('room','match','owner','finder','OPEN',0,0,NULL)");
      s.execute(
          "CREATE TABLE messages(id TEXT,chat_room_id TEXT,sender_id TEXT,content TEXT,created_at"
              + " TEXT)");
      s.execute(
          "CREATE TRIGGER fail_found_close BEFORE UPDATE ON items WHEN NEW.id='found' AND"
              + " NEW.status='CLOSED' BEGIN SELECT RAISE(ABORT,'simulated write failure'); END");
    }
    try (var worker = new FeatureService(file, temp.resolve("java-data"))) {
      worker.execute(
          Map.of("action", "confirm", "user_id", "owner", "payload", Map.of("room_id", "room")));
      assertThrows(
          SQLException.class,
          () ->
              worker.execute(
                  Map.of(
                      "action",
                      "confirm",
                      "user_id",
                      "finder",
                      "payload",
                      Map.of("room_id", "room"))));
    }
    try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + file);
        Statement s = c.createStatement()) {
      try (ResultSet rs = s.executeQuery("SELECT count(*) FROM items WHERE status='CLOSED'")) {
        assertTrue(rs.next());
        assertEquals(0, rs.getInt(1));
      }
      try (ResultSet rs =
          s.executeQuery(
              "SELECT resolve_lost_confirmed,resolve_found_confirmed,status FROM chat_rooms")) {
        assertTrue(rs.next());
        assertEquals(1, rs.getInt(1));
        assertEquals(0, rs.getInt(2));
        assertEquals("OPEN", rs.getString(3));
      }
    }
  }
}
