package edu.thapar.campusfinder.service;

import static edu.thapar.campusfinder.model.ItemReport.value;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.thapar.campusfinder.model.ItemReport;
import edu.thapar.campusfinder.repository.FeatureRepository;
import java.sql.*;
import java.time.Instant;
import java.util.*;

/** The automatic website matcher now runs its original 50-feature model entirely in Java. */
public final class MatchingEngine {
  private final FeatureRepository db;
  private final MlMatchingService ml = new MlMatchingService();

  public MatchingEngine(FeatureRepository db) throws Exception {
    this.db = db;
  }

  public List<Map<String, Object>> evaluate(String itemId) throws Exception {
    List<Map<String, Object>> output = new ArrayList<>();
    try (Connection c = db.connect()) {
      c.setAutoCommit(false);
      try {
        var rows = db.query(c, "SELECT * FROM items WHERE id=?", itemId);
        if (rows.isEmpty() || !value(rows.get(0), "status").equals("OPEN")) return output;
        var item = rows.get(0);
        String opposite = value(item, "type").equals("LOST") ? "FOUND" : "LOST";
        var candidates =
            db.query(
                c,
                "SELECT * FROM items WHERE type=? AND status='OPEN' AND reporter_id<>?",
                opposite,
                item.get("reporter_id"));
        for (var candidate : candidates) {
          var lost = value(item, "type").equals("LOST") ? item : candidate;
          var found = value(item, "type").equals("FOUND") ? item : candidate;
          var result = ml.compare(ItemReport.from(lost), ItemReport.from(found));
          if (!result.isMatch()) continue;
          var existing =
              db.query(
                  c,
                  "SELECT * FROM matches WHERE lost_item_id=? AND found_item_id=?",
                  lost.get("id"),
                  found.get("id"));
          if (!existing.isEmpty() && value(existing.get(0), "status").equals("REJECTED")) continue;
          String
              mid =
                  existing.isEmpty() ? UUID.randomUUID().toString() : value(existing.get(0), "id"),
              now = Instant.now().toString();
          double[] f = ml.features(lost, found);
          Map<String, Object> breakdown = new LinkedHashMap<>(result.evidence());
          breakdown.put("ai_model_probability", result.score());
          breakdown.put("title_score", Math.round(f[1] * 1000) / 10.);
          breakdown.put("description_score", Math.round(f[2] * 1000) / 10.);
          breakdown.put("location_score", Math.round(f[3] * 1000) / 10.);
          breakdown.put("date_score", Math.round(f[4] * 1000) / 10.);
          breakdown.put("threshold", result.threshold());
          breakdown.put("score_mode", "model_only");
          if (existing.isEmpty())
            db.update(
                c,
                "INSERT INTO"
                    + " matches(id,lost_item_id,found_item_id,score,breakdown,status,created_at)"
                    + " VALUES(?,?,?,?,?,'APPROVED',?)",
                mid,
                lost.get("id"),
                found.get("id"),
                result.score(),
                new ObjectMapper().writeValueAsString(breakdown),
                now);
          String room = openChat(c, mid, now);
          output.add(
              Map.of(
                  "id",
                  mid,
                  "lost_item_id",
                  lost.get("id"),
                  "found_item_id",
                  found.get("id"),
                  "score",
                  result.score(),
                  "chat_room_id",
                  room));
        }
        c.commit();
      } catch (Exception e) {
        c.rollback();
        throw e;
      }
    }
    return output;
  }

  public String openChat(Connection c, String mid, String now) throws Exception {
    var matches =
        db.query(
            c,
            "SELECT m.*,l.reporter_id AS owner_id,f.reporter_id AS finder_id,f.title AS"
                + " found_title,l.status AS lost_status,f.status AS found_status FROM matches m"
                + " JOIN items l ON l.id=m.lost_item_id JOIN items f ON f.id=m.found_item_id WHERE"
                + " m.id=?",
            mid);
    if (matches.isEmpty())
      throw new edu.thapar.campusfinder.exception.ProjectException(404, "Match not found.");
    var m = matches.get(0);
    var rooms = db.query(c, "SELECT id FROM chat_rooms WHERE match_id=?", mid);
    if (!rooms.isEmpty()) return value(rooms.get(0), "id");
    if (value(m, "lost_status").equals("CLOSED") || value(m, "found_status").equals("CLOSED"))
      throw new edu.thapar.campusfinder.exception.ProjectException(
          409, "An item in this match has already been returned.");
    db.update(c, "UPDATE matches SET status='APPROVED',reviewed_at=? WHERE id=?", now, mid);
    db.update(
        c,
        "UPDATE items SET status='MATCHED' WHERE id IN (?,?)",
        m.get("lost_item_id"),
        m.get("found_item_id"));
    String room = UUID.randomUUID().toString();
    db.update(
        c,
        "INSERT INTO chat_rooms(id,match_id,lost_reporter_id,found_reporter_id,created_at)"
            + " VALUES(?,?,?,?,?)",
        room,
        mid,
        m.get("owner_id"),
        m.get("finder_id"),
        now);
    db.update(
        c,
        "INSERT INTO messages(id,chat_room_id,sender_id,content,created_at) VALUES(?,?,?,?,?)",
        UUID.randomUUID().toString(),
        room,
        m.get("owner_id"),
        "Item found! This lost report matched '"
            + m.get("found_title")
            + "' with a matching score of at least "
            + (int) ml.threshold()
            + "/100. You can now chat here to coordinate the return or handover.",
        now);
    return room;
  }
}
