package edu.thapar.campusfinder;

import static edu.thapar.campusfinder.model.ItemReport.value;

import com.fasterxml.jackson.databind.*;
import edu.thapar.campusfinder.exception.ProjectException;
import edu.thapar.campusfinder.model.*;
import edu.thapar.campusfinder.repository.FeatureRepository;
import edu.thapar.campusfinder.service.*;
import java.io.*;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.logging.*;

/** In-process Java feature service shared by the website controllers. */
public final class FeatureService implements AutoCloseable {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Logger LOG = Logger.getLogger("CampusFinder.Java");
  private final FileHandler fileLog;
  private final FeatureRepository db;
  private final DraftService drafts;
  private final EventBus events = new EventBus();
  private final MlMatchingService ml = new MlMatchingService();

  public FeatureService(Path database, Path data) throws Exception {
    Files.createDirectories(data);
    db = new FeatureRepository(database);
    drafts = new DraftService(data.resolve("drafts"));
    FileHandler log =
        new FileHandler(data.resolve("java-activity-%g.log").toString(), 1000000, 3, true);
    fileLog = log;
    log.setFormatter(new SimpleFormatter());
    LOG.addHandler(log);
    events.subscribe(e -> {
      LOG.info(e.type() + " user=" + e.userId() + " " + e.detail());
      db.update(
          "INSERT INTO java_activity(user_id,event,detail,created_at) VALUES(?,?,?,?)",
          e.userId(),
          e.type(),
          e.detail(),
          now());
    });
  }

  @Override
  public void close() {
    LOG.removeHandler(fileLog);
    fileLog.close();
  }

  @SuppressWarnings("unchecked")
  public Object execute(Map<String, Object> request) throws Exception {
    String action = value(request, "action"), uid = value(request, "user_id");
    if (action.equals("health"))
      return Map.of(
          "runtime",
          "Java " + Runtime.version(),
          "inference",
          "Pure Java · 50-feature Logistic Regression",
          "database",
          "Existing SQLite database via JDBC");
    var users = db.query("SELECT id,full_name,role FROM users WHERE id=?", uid);
    if (users.isEmpty()) throw new ProjectException(401, "Please sign in first.");
    var user = users.get(0);
    Map<String, Object> p = (Map<String, Object>) request.getOrDefault("payload", Map.of());
    switch (action) {
      case "validate":
        {
          ItemReport report = ItemReport.from(p);
          report.validate();
          return Map.of(
              "valid",
              true,
              "location_label",
              report.getLocationLabel(),
              "next_action",
              report.getNextAction());
        }
      case "decorate":
        {
          List<Map<String, Object>> items = (List<Map<String, Object>>) p.get("items");
          decorate(items);
          return Map.of("items", items, "count", items.size());
        }
      case "search":
        {
          String keyword = value(p, "search"),
              category = value(p, "category"),
              location = value(p, "location"),
              signature;
          List<Map<String, Object>> rows;
          if (!location.isBlank()) {
            rows = db.searchReports(uid, keyword, category, location);
            signature = "searchReports(userId, keyword, category, location)";
          } else if (!category.isBlank()) {
            rows = db.searchReports(uid, keyword, category);
            signature = "searchReports(userId, keyword, category)";
          } else {
            rows = db.searchReports(uid, keyword);
            signature = "searchReports(userId, keyword)";
          }
          decorate(rows);
          return Map.of("items", rows, "count", rows.size(), "java_overload", signature);
        }
      case "save_draft":
        {
          Map<String, String> fields = new HashMap<>();
          for (String key :
              List.of("type", "title", "category", "description", "location", "item_date")) {
            String val = value(p, key);
            if (val.length() > 4000) throw new ProjectException(400, "Draft field is too long.");
            fields.put(key, val);
          }
          drafts.save(uid, new ReportDraft(fields));
          event(uid, "DRAFT_SAVED", "Unfinished form saved with Java serialization");
          return Map.of("message", "Draft saved. Restore it when you return.");
        }
      case "restore_draft":
        {
          var draft = drafts.restore(uid);
          event(uid, "DRAFT_RESTORED", "Draft deserialized by Java");
          return draft.getFields();
        }
      case "export":
        {
          List<Map<String, Object>> rows =
              db.query("SELECT * FROM items WHERE reporter_id=? ORDER BY created_at DESC", uid);
          byte[] csv = new CsvExportService().export(rows);
          event(uid, "CSV_EXPORTED", "rows=" + rows.size());
          return Map.of("csv_base64", Base64.getEncoder().encodeToString(csv));
        }
      case "activity":
        return Map.of(
            "events",
            db.query(
                "SELECT event,detail,created_at FROM java_activity WHERE user_id=? ORDER BY id DESC"
                    + " LIMIT 100",
                uid));
      case "record":
        {
          String type = value(p, "event");
          if (!Set.of("REPORT_CREATED", "REPORT_UPDATED").contains(type))
            throw new ProjectException(400, "Unsupported event.");
          event(uid, type, "report=" + value(p, "item_id"));
          return Map.of("ok", true);
        }
      case "compare":
        {
          var room = room(value(p, "room_id"), uid, true, user);
          var pair =
              db.query(
                      "SELECT l.*,f.id AS found_id FROM matches m JOIN items l ON"
                          + " l.id=m.lost_item_id JOIN items f ON f.id=m.found_item_id WHERE"
                          + " m.id=?",
                      room.get("match_id"))
                  .get(0);
          ItemReport lost = ItemReport.from(pair),
              found =
                  ItemReport.from(
                      db.query("SELECT * FROM items WHERE id=?", pair.get("found_id")).get(0));
          List<MatchingService.MatchResult> results = new ArrayList<>();
          // Runtime polymorphism: identical call, two real Java implementations.
          for (MatchingService matcher : List.of(new BasicMatchingService(), ml))
            results.add(matcher.compare(lost, found));
          event(uid, "MATCH_COMPARED", "room=" + value(p, "room_id"));
          return Map.of("results", results);
        }
      case "confirm":
        return handover(value(p, "room_id"), user, false);
      case "unconfirm":
        return handover(value(p, "room_id"), user, true);
      default:
        throw new ProjectException(404, "Java action not found.");
    }
  }

  private void decorate(List<Map<String, Object>> items) {
    // One parent reference dispatches to LostReport or FoundReport overrides.
    for (Map<String, Object> row : items) {
      ItemReport report = ItemReport.from(row);
      row.put("location_label", report.getLocationLabel());
      row.put("next_action", report.getNextAction());
      row.put("java_class", report.getClass().getSimpleName());
    }
  }

  private Map<String, Object> room(
      String id, String uid, boolean allowAdmin, Map<String, Object> user) throws SQLException {
    var rows = db.query("SELECT * FROM chat_rooms WHERE id=?", id);
    if (rows.isEmpty()) throw new ProjectException(404, "Chat room not found.");
    var room = rows.get(0);
    if (!uid.equals(room.get("lost_reporter_id"))
        && !uid.equals(room.get("found_reporter_id"))
        && !(allowAdmin && user.get("role").equals("ADMIN")))
      throw new ProjectException(
          403, "Only the owner and finder can confirm or view this private match.");
    return room;
  }

  private Object handover(String roomId, Map<String, Object> user, boolean undo) throws Exception {
    String uid = value(user, "id");
    room(roomId, uid, false, user);
    try (Connection c = db.connect()) {
      c.setAutoCommit(false);
      try {
        var room =
            db.query(
                    c,
                    "SELECT cr.*,m.lost_item_id,m.found_item_id FROM chat_rooms cr JOIN matches m"
                        + " ON m.id=cr.match_id WHERE cr.id=?",
                    roomId)
                .get(0);
        if (value(room, "status").equals("DISMISSED"))
          throw new ProjectException(400, "Reopen the dismissed chat before changing resolution.");
        if (value(room, "status").equals("RESOLVED")) {
          if (undo)
            throw new ProjectException(
                400, "Both users already resolved this case. It cannot be changed now.");
          return Map.of(
              "status",
              "RESOLVED",
              "message",
              "This case is already resolved and the chat is closed.");
        }
        Handover state =
            new Handover(
                value(room, "lost_reporter_id"),
                value(room, "found_reporter_id"),
                value(room, "lost_item_id"),
                value(room, "found_item_id"),
                number(room, "resolve_lost_confirmed") == 1,
                number(room, "resolve_found_confirmed") == 1);
        boolean mine =
            uid.equals(room.get("lost_reporter_id"))
                ? state.isOwnerConfirmed()
                : state.isFinderConfirmed();
        if (mine && !undo)
          return Map.of(
              "status",
              "WAITING_FOR_OTHER_USER",
              "message",
              "Your confirmation is already saved. Waiting for the other user.");
        if (undo) state.revoke(uid);
        else state.confirm(uid);
        db.update(
            c,
            "UPDATE chat_rooms SET resolve_lost_confirmed=?,resolve_found_confirmed=? WHERE id=?",
            state.isOwnerConfirmed() ? 1 : 0,
            state.isFinderConfirmed() ? 1 : 0,
            roomId);
        String message =
            undo
                ? "Resolution removed by " + user.get("full_name") + ". The case is still open."
                : "Resolution confirmed by "
                    + user.get("full_name")
                    + ". Waiting for the other user if they have not confirmed yet.";
        systemMessage(c, roomId, uid, message);
        if (state.isComplete()) {
          for (String reportId :
              List.of(value(room, "lost_item_id"), value(room, "found_item_id"))) {
            ItemReport report =
                ItemReport.from(db.query(c, "SELECT * FROM items WHERE id=?", reportId).get(0));
            report.closeAfterVerifiedHandover(state);
            db.update(
                c, "UPDATE items SET status=? WHERE id=?", report.getStatus(), report.getId());
          }
          db.update(
              c, "UPDATE chat_rooms SET status='RESOLVED',resolved_at=? WHERE id=?", now(), roomId);
          systemMessage(
              c,
              roomId,
              uid,
              "Both users confirmed the exchange. This case is now resolved and the chat is"
                  + " closed.");
        }
        c.commit();
        event(
            uid,
            state.isComplete()
                ? "HANDOVER_COMPLETED"
                : undo ? "HANDOVER_REVOKED" : "HANDOVER_CONFIRMED",
            "room=" + roomId);
        return Map.of(
            "status",
            state.isComplete() ? "RESOLVED" : undo ? "OPEN" : "WAITING_FOR_OTHER_USER",
            "message",
            state.isComplete()
                ? "Both users confirmed. Item handover completed and chat closed."
                : undo
                    ? "Marked as not resolved. Chat remains open."
                    : "Your resolution confirmation was saved. Waiting for the other user to"
                        + " confirm.");
      } catch (Exception e) {
        c.rollback();
        throw e;
      }
    }
  }

  private void systemMessage(Connection c, String room, String uid, String text)
      throws SQLException {
    db.update(
        c,
        "INSERT INTO messages(id,chat_room_id,sender_id,content,created_at) VALUES(?,?,?,?,?)",
        UUID.randomUUID().toString(),
        room,
        uid,
        text,
        now());
  }

  private void event(String uid, String type, String detail) throws Exception {
    events.publish(new EventBus.ProjectEvent(uid, type, detail));
  }

  private static int number(Map<String, Object> row, String key) {
    return ((Number) row.get(key)).intValue();
  }

  private static String now() {
    return Instant.now().toString();
  }
}
