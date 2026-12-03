package edu.thapar.campusfinder.service;

import static edu.thapar.campusfinder.model.ItemReport.value;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.thapar.campusfinder.FeatureService;
import edu.thapar.campusfinder.exception.ProjectException;
import edu.thapar.campusfinder.model.ItemReport;
import edu.thapar.campusfinder.repository.FeatureRepository;
import java.sql.*;
import java.time.Instant;
import java.util.*;

/** Application rules for the original reports, chat, admin and complaint screens. */
public final class CampusService {
  private final FeatureRepository db;
  private final MatchingEngine matching;
  private final FeatureService features;

  public CampusService(FeatureRepository db, FeatureService features) throws Exception {
    this.db = db;
    this.features = features;
    matching = new MatchingEngine(db);
  }

  public Object feature(String action, Map<String, Object> user, Map<String, Object> payload)
      throws Exception {
    return features.execute(
        Map.of("action", action, "user_id", value(user, "id"), "payload", payload));
  }

  public Map<String, Object> item(String id) throws Exception {
    var rows =
        db.query(
            "SELECT i.*,u.full_name AS reporter_name,u.email AS reporter_email FROM items i JOIN"
                + " users u ON u.id=i.reporter_id WHERE i.id=?",
            id);
    if (rows.isEmpty()) throw new ProjectException(404, "Item not found.");
    return rows.get(0);
  }

  public Map<String, Object> visibleItem(String id, Map<String, Object> user) throws Exception {
    var item = item(id);
    if (value(item, "type").equals("FOUND")
        && !admin(user)
        && !item.get("reporter_id").equals(user.get("id"))) {
      var allowed =
          db.query(
              "SELECT m.id FROM matches m JOIN items l ON l.id=m.lost_item_id WHERE"
                  + " m.found_item_id=? AND m.status='APPROVED' AND l.reporter_id=?",
              id,
              user.get("id"));
      if (allowed.isEmpty())
        throw new ProjectException(403, "Found item details are confidential.");
    }
    return item;
  }

  public Map<String, Object> createItem(
      Map<String, Object> form, String type, Map<String, Object> user) throws Exception {
    var data = new LinkedHashMap<String, Object>(form);
    data.put("type", type);
    ItemReport.from(data).validate();
    String id = UUID.randomUUID().toString();
    db.update(
        "INSERT INTO"
            + " items(id,type,title,category,description,location,item_date,image_url,status,reporter_id,created_at)"
            + " VALUES(?,?,?,?,?,?,?,?,'OPEN',?,?)",
        id,
        type,
        value(form, "title"),
        value(form, "category"),
        value(form, "description"),
        value(form, "location"),
        value(form, "item_date"),
        form.get("image_url"),
        user.get("id"),
        now());
    var matches = matching.evaluate(id);
    feature("record", user, Map.of("event", "REPORT_CREATED", "item_id", id));
    return Map.of(
        "item_id",
        id,
        "matches_found",
        matches.size(),
        "status",
        item(id).get("status"),
        "message",
        type.equals("FOUND")
            ? "Found item reported securely. Your details remain private."
            : "Lost item reported successfully.");
  }

  public Object updateItem(String id, Map<String, Object> values, Map<String, Object> user)
      throws Exception {
    var old = item(id);
    ownerOrAdmin(old, user);
    if (values.containsKey("status_val") && !value(values, "status_val").equals(old.get("status")))
      throw new ProjectException(
          409, "Status is controlled by matching and both participants' handover confirmations.");
    var merged = new LinkedHashMap<>(old);
    for (String key : List.of("title", "category", "description", "location", "item_date"))
      if (values.containsKey(key)) merged.put(key, value(values, key));
    ItemReport.from(merged).validate();
    db.update(
        "UPDATE items SET title=?,category=?,description=?,location=?,item_date=? WHERE id=?",
        merged.get("title"),
        merged.get("category"),
        merged.get("description"),
        merged.get("location"),
        merged.get("item_date"),
        id);
    if (value(old, "status").equals("OPEN")) matching.evaluate(id);
    feature("record", user, Map.of("event", "REPORT_UPDATED", "item_id", id));
    return Map.of("message", "Item updated successfully.");
  }

  public Object deleteItem(String id, Map<String, Object> user) throws Exception {
    ownerOrAdmin(item(id), user);
    db.update("DELETE FROM items WHERE id=?", id);
    return Map.of("message", "Item deleted successfully.");
  }

  public Object myPosts(Map<String, Object> user) throws Exception {
    return feature("search", user, Map.of());
  }

  public Object myStats(Map<String, Object> user) throws Exception {
    return db.query(
            "SELECT COALESCE(SUM(CASE WHEN type='LOST' AND status IN ('OPEN','MATCHED') THEN 1 ELSE"
                + " 0 END),0) AS active_lost,COALESCE(SUM(CASE WHEN type='FOUND' AND status IN"
                + " ('OPEN','MATCHED') THEN 1 ELSE 0 END),0) AS active_found,COALESCE(SUM(CASE WHEN"
                + " status='CLOSED' THEN 1 ELSE 0 END),0) AS verified_recoveries FROM items WHERE"
                + " reporter_id=?",
            user.get("id"))
        .get(0);
  }

  public Object allItems(Map<String, String> q, Map<String, Object> user, boolean lostOnly)
      throws Exception {
    requireAdmin(user);
    String sql =
        "SELECT i.*,u.full_name AS reporter_name,u.email AS reporter_email FROM items i JOIN users"
            + " u ON u.id=i.reporter_id WHERE 1=1";
    List<Object> args = new ArrayList<>();
    String type = lostOnly ? "LOST" : q.getOrDefault("type_filter", "");
    if (!type.isBlank()) {
      sql += " AND i.type=?";
      args.add(type.toUpperCase(Locale.ROOT));
    }
    String status = q.getOrDefault("status_filter", lostOnly ? "OPEN" : "ALL");
    if (!status.isBlank() && !status.equalsIgnoreCase("ALL")) {
      sql += " AND i.status=?";
      args.add(status.toUpperCase(Locale.ROOT));
    }
    if (!q.getOrDefault("category", "").isBlank() && !q.get("category").equalsIgnoreCase("all")) {
      sql += " AND lower(i.category)=lower(?)";
      args.add(q.get("category"));
    }
    if (!q.getOrDefault("location", "").isBlank()) {
      sql += " AND lower(i.location) LIKE ?";
      args.add("%" + q.get("location").toLowerCase(Locale.ROOT) + "%");
    }
    if (!q.getOrDefault("search", "").isBlank()) {
      sql +=
          " AND (lower(i.title) LIKE ? OR lower(i.description) LIKE ? OR lower(i.location) LIKE ?)";
      String pattern = "%" + q.get("search").toLowerCase(Locale.ROOT) + "%";
      args.addAll(List.of(pattern, pattern, pattern));
    }
    var rows = db.query(sql + " ORDER BY i.created_at DESC", args.toArray());
    return Map.of("items", rows, "count", rows.size());
  }

  public Object adminStats(Map<String, Object> user) throws Exception {
    requireAdmin(user);
    Map<String, Object> out = new LinkedHashMap<>();
    for (String[] entry :
        new String[][] {
          {"total_items", "SELECT COUNT(*) AS n FROM items"},
          {"total_lost", "SELECT COUNT(*) AS n FROM items WHERE type='LOST'"},
          {"total_found", "SELECT COUNT(*) AS n FROM items WHERE type='FOUND'"},
          {"matched_items", "SELECT COUNT(*) AS n FROM items WHERE status='MATCHED'"},
          {"resolved_items", "SELECT COUNT(*) AS n FROM items WHERE status='CLOSED'"},
          {"pending_matches", "SELECT COUNT(*) AS n FROM matches WHERE status='PENDING'"},
          {"approved_matches", "SELECT COUNT(*) AS n FROM matches WHERE status='APPROVED'"},
          {"rejected_matches", "SELECT COUNT(*) AS n FROM matches WHERE status='REJECTED'"},
          {"total_matches", "SELECT COUNT(*) AS n FROM matches"}
        }) out.put(entry[0], db.query(entry[1]).get(0).get("n"));
    return out;
  }

  public Object adminMatches(String status, Map<String, Object> user) throws Exception {
    requireAdmin(user);
    String sql =
        "SELECT m.id AS match_id,m.score,m.breakdown,m.status AS"
            + " match_status,m.reviewed_at,m.created_at AS match_created_at,l.id AS lost_id,l.title"
            + " AS lost_title,l.category AS lost_category,l.description AS"
            + " lost_description,l.location AS lost_location,l.item_date AS lost_date,l.image_url"
            + " AS lost_image,l.status AS lost_status,ul.full_name AS lost_reporter_name,ul.email"
            + " AS lost_reporter_email,f.id AS found_id,f.title AS found_title,f.category AS"
            + " found_category,f.description AS found_description,f.location AS"
            + " found_location,f.item_date AS found_date,f.image_url AS found_image,f.status AS"
            + " found_status,uf.full_name AS found_reporter_name,uf.email AS"
            + " found_reporter_email,cr.id AS chat_room_id FROM matches m JOIN items l ON"
            + " l.id=m.lost_item_id JOIN items f ON f.id=m.found_item_id JOIN users ul ON"
            + " ul.id=l.reporter_id JOIN users uf ON uf.id=f.reporter_id LEFT JOIN chat_rooms cr ON"
            + " cr.match_id=m.id";
    List<Object> args = new ArrayList<>();
    if (!status.equalsIgnoreCase("ALL")) {
      sql += " WHERE m.status=?";
      args.add(status.toUpperCase(Locale.ROOT));
    }
    var rows = db.query(sql + " ORDER BY m.score DESC,m.created_at DESC", args.toArray());
    for (var row : rows) {
      String text = value(row, "breakdown");
      row.put(
          "breakdown", text.isBlank() ? Map.of() : new ObjectMapper().readValue(text, Map.class));
    }
    return Map.of("matches", rows, "count", rows.size());
  }

  public Object decideMatch(String id, boolean approve, Map<String, Object> user) throws Exception {
    requireAdmin(user);
    if (db.query("SELECT id FROM matches WHERE id=?", id).isEmpty())
      throw new ProjectException(404, "Match not found.");
    try (Connection c = db.connect()) {
      c.setAutoCommit(false);
      try {
        String room = null;
        if (approve) room = matching.openChat(c, id, now());
        else {
          if (!db.query(c, "SELECT id FROM chat_rooms WHERE match_id=?", id).isEmpty())
            throw new ProjectException(
                409, "This match already has a conversation. Review it through complaints.");
        }
        db.update(
            c,
            "UPDATE matches SET status=?,admin_id=?,reviewed_at=? WHERE id=?",
            approve ? "APPROVED" : "REJECTED",
            user.get("id"),
            now(),
            id);
        c.commit();
        return approve
            ? Map.of(
                "message", "Match approved and chat opened.", "match_id", id, "chat_room_id", room)
            : Map.of("message", "Match rejected.", "match_id", id);
      } catch (Exception e) {
        c.rollback();
        throw e;
      }
    }
  }

  public Map<String, Object> room(String id, Map<String, Object> user, boolean participantOnly)
      throws Exception {
    var rows = db.query("SELECT * FROM chat_rooms WHERE id=?", id);
    if (rows.isEmpty()) throw new ProjectException(404, "Chat room not found.");
    var room = rows.get(0);
    boolean participant =
        user.get("id").equals(room.get("lost_reporter_id"))
            || user.get("id").equals(room.get("found_reporter_id"));
    if (!participant && (participantOnly || !admin(user)))
      throw new ProjectException(403, "Cannot access this private conversation.");
    return room;
  }

  public Object rooms(Map<String, Object> user) throws Exception {
    String sql =
        "SELECT cr.id AS room_id,cr.match_id,cr.created_at AS room_created_at,cr.status AS"
            + " room_status,cr.dismissed_by,cr.resolve_lost_confirmed,cr.resolve_found_confirmed,cr.resolved_at,l.id"
            + " AS lost_item_id,l.title AS lost_item_title,l.status AS lost_item_status,ul.id AS"
            + " lost_reporter_id,ul.full_name AS lost_reporter_name,f.id AS found_item_id,f.title"
            + " AS found_item_title,f.status AS found_item_status,uf.id AS"
            + " found_reporter_id,uf.full_name AS found_reporter_name,m.score AS"
            + " match_score,(SELECT content FROM messages WHERE chat_room_id=cr.id ORDER BY"
            + " created_at DESC,id DESC LIMIT 1) AS last_message,(SELECT created_at FROM messages"
            + " WHERE chat_room_id=cr.id ORDER BY created_at DESC,id DESC LIMIT 1) AS"
            + " last_message_time FROM chat_rooms cr JOIN matches m ON m.id=cr.match_id JOIN items"
            + " l ON l.id=m.lost_item_id JOIN items f ON f.id=m.found_item_id JOIN users ul ON"
            + " ul.id=cr.lost_reporter_id JOIN users uf ON uf.id=cr.found_reporter_id";
    var rows =
        admin(user)
            ? db.query(sql + " ORDER BY cr.created_at DESC")
            : db.query(
                sql
                    + " WHERE cr.lost_reporter_id=? OR cr.found_reporter_id=? ORDER BY"
                    + " cr.created_at DESC",
                user.get("id"),
                user.get("id"));
    for (var row : rows) {
      boolean owner = user.get("id").equals(row.get("lost_reporter_id")),
          finder = user.get("id").equals(row.get("found_reporter_id"));
      row.put(
          "counterpart_name",
          owner
              ? row.get("found_reporter_name")
              : finder
                  ? row.get("lost_reporter_name")
                  : row.get("lost_reporter_name") + " & " + row.get("found_reporter_name"));
      row.put("my_role", owner ? "Lost Item Owner" : finder ? "Item Finder" : "Administrator");
    }
    return Map.of("rooms", rows, "count", rows.size());
  }

  public Object messages(String id, Map<String, Object> user) throws Exception {
    var room = room(id, user, false);
    var meta =
        db.query(
                "SELECT l.title AS lost_title,l.status AS lost_status,f.title AS"
                    + " found_title,f.status AS found_status,cr.status AS"
                    + " room_status,cr.dismissed_by,cr.resolve_lost_confirmed,cr.resolve_found_confirmed,cr.resolved_at,ul.full_name"
                    + " AS lost_reporter_name,uf.full_name AS found_reporter_name FROM chat_rooms"
                    + " cr JOIN matches m ON m.id=cr.match_id JOIN items l ON l.id=m.lost_item_id"
                    + " JOIN items f ON f.id=m.found_item_id JOIN users ul ON"
                    + " ul.id=cr.lost_reporter_id JOIN users uf ON uf.id=cr.found_reporter_id WHERE"
                    + " cr.id=?",
                id)
            .get(0);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("room_id", id);
    out.put("meta", meta);
    out.put(
        "messages",
        db.query(
            "SELECT m.*,u.full_name AS sender_name,u.role AS sender_role FROM messages m JOIN users"
                + " u ON u.id=m.sender_id WHERE m.chat_room_id=? ORDER BY m.created_at,m.id",
            id));
    out.put("is_resolved", value(room, "status").equals("RESOLVED"));
    out.put("is_dismissed", value(room, "status").equals("DISMISSED"));
    out.put("can_send", value(room, "status").equals("OPEN"));
    boolean participant =
        user.get("id").equals(room.get("lost_reporter_id"))
            || user.get("id").equals(room.get("found_reporter_id"));
    out.put(
        "can_complain",
        participant
            && (value(room, "status").equals("DISMISSED")
                || !db.query("SELECT id FROM complaints WHERE room_id=?", id).isEmpty()));
    out.put(
        "can_reopen",
        value(room, "status").equals("DISMISSED")
            && user.get("id").equals(room.get("dismissed_by")));
    out.put(
        "my_resolution_confirmed",
        user.get("id").equals(room.get("lost_reporter_id"))
            ? integer(room, "resolve_lost_confirmed") == 1
            : user.get("id").equals(room.get("found_reporter_id"))
                && integer(room, "resolve_found_confirmed") == 1);
    return out;
  }

  public Object sendMessage(
      String roomId, String content, Map<String, Object> attachment, Map<String, Object> user)
      throws Exception {
    requireOpen(room(roomId, user, false));
    content = content.trim();
    if (content.isEmpty() && attachment.isEmpty())
      throw new ProjectException(422, "Enter a message.");
    if (content.length() > 2000)
      throw new ProjectException(422, "Messages must be 2,000 characters or fewer.");
    if (content.isEmpty())
      content =
          attachment.get("attachment_type").equals("image") ? "Photo attached" : "Video attached";
    String id = UUID.randomUUID().toString();
    db.update(
        "INSERT INTO"
            + " messages(id,chat_room_id,sender_id,content,attachment_url,attachment_type,attachment_name,created_at)"
            + " VALUES(?,?,?,?,?,?,?,?)",
        id,
        roomId,
        user.get("id"),
        content,
        attachment.get("attachment_url"),
        attachment.get("attachment_type"),
        attachment.get("attachment_name"),
        now());
    return db.query(
            "SELECT m.*,u.full_name AS sender_name FROM messages m JOIN users u ON u.id=m.sender_id"
                + " WHERE m.id=?",
            id)
        .get(0);
  }

  public Object dismiss(String id, Map<String, Object> user) throws Exception {
    var room = room(id, user, true);
    if (value(room, "status").equals("RESOLVED"))
      throw new ProjectException(400, "Resolved chats cannot be dismissed.");
    if (value(room, "status").equals("DISMISSED"))
      return Map.of("status", "DISMISSED", "message", "Chat already dismissed.");
    String uid = value(user, "id"),
        other =
            uid.equals(room.get("lost_reporter_id"))
                ? value(room, "found_reporter_id")
                : value(room, "lost_reporter_id");
    try (Connection c = db.connect()) {
      c.setAutoCommit(false);
      try {
        db.update(
            c,
            "INSERT INTO complaints(id,room_id,reporter_id,reported_user_id,created_at,updated_at)"
                + " VALUES(?,?,?,?,?,?) ON CONFLICT(room_id,reporter_id) DO UPDATE SET"
                + " status='PENDING',updated_at=excluded.updated_at",
            UUID.randomUUID().toString(),
            id,
            uid,
            other,
            now(),
            now());
        db.update(
            c,
            "UPDATE chat_rooms SET"
                + " status='DISMISSED',dismissed_by=?,dismissed_at=?,resolve_lost_confirmed=0,resolve_found_confirmed=0"
                + " WHERE id=?",
            uid,
            now(),
            id);
        db.update(
            c,
            "UPDATE items SET status='OPEN' WHERE id IN (SELECT lost_item_id FROM matches WHERE"
                + " id=? UNION SELECT found_item_id FROM matches WHERE id=?) AND status<>'CLOSED'",
            room.get("match_id"),
            room.get("match_id"));
        system(
            c,
            id,
            uid,
            "Chat dismissed by "
                + user.get("full_name")
                + ". Only the user who dismissed it can reopen the chat.");
        c.commit();
      } catch (Exception e) {
        c.rollback();
        throw e;
      }
    }
    return Map.of(
        "status",
        "DISMISSED",
        "message",
        "Chat dismissed. A complaint has been sent to the admin for review. Both reports are open"
            + " again.");
  }

  public Object reopen(String id, Map<String, Object> user) throws Exception {
    var room = room(id, user, true);
    if (!value(room, "status").equals("DISMISSED"))
      throw new ProjectException(400, "Only dismissed chats can be reopened.");
    if (!user.get("id").equals(room.get("dismissed_by")))
      throw new ProjectException(403, "Only the user who dismissed this chat can reopen it.");
    try (Connection c = db.connect()) {
      c.setAutoCommit(false);
      try {
        db.update(
            c,
            "UPDATE chat_rooms SET status='OPEN',dismissed_by=NULL,dismissed_at=NULL WHERE id=?",
            id);
        db.update(
            c,
            "UPDATE items SET status='MATCHED' WHERE id IN (SELECT lost_item_id FROM matches WHERE"
                + " id=? UNION SELECT found_item_id FROM matches WHERE id=?) AND status<>'CLOSED'",
            room.get("match_id"),
            room.get("match_id"));
        system(c, id, value(user, "id"), "Chat reopened by " + user.get("full_name") + ".");
        c.commit();
      } catch (Exception e) {
        c.rollback();
        throw e;
      }
    }
    return Map.of("status", "OPEN", "message", "Chat reopened. You can message again.");
  }

  private static final String COMPLAINT_SELECT =
      "SELECT c.*,reporter.full_name AS reporter_name,reported.full_name AS"
          + " reported_user_name,cr.status AS room_status,l.title AS lost_title,f.title AS"
          + " found_title FROM complaints c JOIN users reporter ON reporter.id=c.reporter_id LEFT"
          + " JOIN users reported ON reported.id=c.reported_user_id JOIN chat_rooms cr ON"
          + " cr.id=c.room_id JOIN matches m ON m.id=cr.match_id JOIN items l ON"
          + " l.id=m.lost_item_id JOIN items f ON f.id=m.found_item_id";

  public Object complaints(Map<String, Object> user) throws Exception {
    var rows =
        admin(user)
            ? db.query(COMPLAINT_SELECT + " ORDER BY c.updated_at DESC,c.id")
            : db.query(
                COMPLAINT_SELECT + " WHERE c.reporter_id=? ORDER BY c.updated_at DESC,c.id",
                user.get("id"));
    Map<String, Object> counts = new LinkedHashMap<>();
    for (String status : List.of("PENDING", "IN_REVIEW", "RESOLVED", "REJECTED"))
      counts.put(status, rows.stream().filter(r -> r.get("status").equals(status)).count());
    counts.put("ALL", rows.size());
    return Map.of("complaints", rows, "counts", counts);
  }

  public Object submitComplaint(Map<String, Object> body, Map<String, Object> user)
      throws Exception {
    String roomId = value(body, "room_id"),
        category = value(body, "category"),
        details = value(body, "details");
    if (!Set.of("FALSE_CLAIM", "HARASSMENT", "NO_RESPONSE", "HANDOVER_ISSUE", "OTHER")
        .contains(category)) throw new ProjectException(422, "Choose a valid complaint category.");
    if (details.length() < 10 || details.length() > 3000)
      throw new ProjectException(422, "Provide 10 to 3,000 characters of complaint details.");
    var room = room(roomId, user, true);
    if (!value(room, "status").equals("DISMISSED")
        && db.query("SELECT id FROM complaints WHERE room_id=?", roomId).isEmpty())
      throw new ProjectException(400, "Complaints are available after a chat has been dismissed.");
    String uid = value(user, "id"),
        other =
            uid.equals(room.get("lost_reporter_id"))
                ? value(room, "found_reporter_id")
                : value(room, "lost_reporter_id");
    db.update(
        "INSERT INTO"
            + " complaints(id,room_id,reporter_id,reported_user_id,source,category,details,created_at,updated_at)"
            + " VALUES(?,?,?,?,'USER',?,?,?,?) ON CONFLICT(room_id,reporter_id) DO UPDATE SET"
            + " source='USER',category=excluded.category,details=excluded.details,status='PENDING',updated_at=excluded.updated_at",
        UUID.randomUUID().toString(),
        roomId,
        uid,
        other,
        category,
        details,
        now(),
        now());
    return Map.of(
        "id",
        db.query("SELECT id FROM complaints WHERE room_id=? AND reporter_id=?", roomId, uid)
            .get(0)
            .get("id"),
        "message",
        "Complaint sent to the admin. Track it in My Complaints.");
  }

  public Object complaintConversation(String id, Map<String, Object> user) throws Exception {
    requireAdmin(user);
    var complaints = db.query(COMPLAINT_SELECT + " WHERE c.id=?", id);
    if (complaints.isEmpty()) throw new ProjectException(404, "Complaint not found.");
    var c = complaints.get(0);
    return Map.of(
        "complaint",
        c,
        "messages",
        db.query(
            "SELECT m.*,u.full_name AS sender_name FROM messages m JOIN users u ON u.id=m.sender_id"
                + " WHERE m.chat_room_id=? ORDER BY m.created_at,m.id",
            c.get("room_id")));
  }

  public Object reviewComplaint(String id, Map<String, Object> body, Map<String, Object> user)
      throws Exception {
    requireAdmin(user);
    String status = value(body, "status"), notes = value(body, "admin_notes");
    if (!Set.of("PENDING", "IN_REVIEW", "RESOLVED", "REJECTED").contains(status)
        || notes.isBlank()
        || notes.length() > 3000)
      throw new ProjectException(422, "Select a valid status and enter a review note.");
    if (db.query("SELECT id FROM complaints WHERE id=?", id).isEmpty())
      throw new ProjectException(404, "Complaint not found.");
    db.update(
        "UPDATE complaints SET status=?,admin_notes=?,reviewed_by=?,updated_at=? WHERE id=?",
        status,
        notes,
        user.get("id"),
        now(),
        id);
    return Map.of("message", "Complaint review saved.");
  }

  public static void requireAdmin(Map<String, Object> user) {
    if (!admin(user)) throw new ProjectException(403, "Administrator access required.");
  }

  public static boolean admin(Map<String, Object> user) {
    return value(user, "role").equals("ADMIN");
  }

  public static void requireOpen(Map<String, Object> room) {
    if (!value(room, "status").equals("OPEN"))
      throw new ProjectException(
          400,
          "This conversation is "
              + value(room, "status").toLowerCase(Locale.ROOT)
              + ". Messaging is unavailable.");
  }

  private static void ownerOrAdmin(Map<String, Object> report, Map<String, Object> user) {
    if (!report.get("reporter_id").equals(user.get("id")) && !admin(user))
      throw new ProjectException(403, "Not authorized to change this report.");
  }

  private void system(Connection c, String room, String user, String content) throws Exception {
    db.update(
        c,
        "INSERT INTO messages(id,chat_room_id,sender_id,content,created_at) VALUES(?,?,?,?,?)",
        UUID.randomUUID().toString(),
        room,
        user,
        content,
        now());
  }

  private static int integer(Map<String, Object> m, String k) {
    return ((Number) m.get(k)).intValue();
  }

  private static String now() {
    return Instant.now().toString();
  }
}
