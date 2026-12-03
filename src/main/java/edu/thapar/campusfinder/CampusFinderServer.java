package edu.thapar.campusfinder;

import static edu.thapar.campusfinder.model.ItemReport.value;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.thapar.campusfinder.exception.ProjectException;
import edu.thapar.campusfinder.repository.*;
import edu.thapar.campusfinder.service.*;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.UploadedFile;
import io.javalin.http.staticfiles.Location;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.logging.*;

/** Complete Java web application. The original browser interface needs no Python backend. */
public final class CampusFinderServer implements AutoCloseable {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Logger LOG = Logger.getLogger(CampusFinderServer.class.getName());
  private final Path directory, uploads;
  private final FeatureRepository db;
  private final FeatureService features;
  private final AuthenticationService auth;
  private final CampusService campus;
  private final Object requestLock = new Object();
  private Javalin app;

  public CampusFinderServer(Path directory) throws Exception {
    this.directory = directory.toAbsolutePath();
    Files.createDirectories(this.directory);
    uploads = this.directory.resolve("uploads");
    Files.createDirectories(uploads);
    Path database = this.directory.resolve("campus_lost_found.db");
    ApplicationRepository.initialize(database);
    db = new FeatureRepository(database);
    ApplicationRepository.seed(db);
    features = new FeatureService(database, this.directory.resolve("java-data"));
    auth = new AuthenticationService(db);
    campus = new CampusService(db, features);
    MatchingEngine engine = new MatchingEngine(db);
    for (var item : db.query("SELECT id FROM items WHERE status='OPEN' ORDER BY created_at"))
      engine.evaluate(value(item, "id"));
  }

  public Javalin start(int port) {
    app =
        Javalin.create(
                config -> {
                  config.startup.showJavalinBanner = false;
                  config.http.maxRequestSize = 26L * 1024 * 1024;
                  config.staticFiles.add(files -> {
                    files.hostedPath = "/static";
                    files.directory = "/static";
                    files.location = Location.CLASSPATH;
                  });
                  config.routes.before(ctx -> {
                    ctx.header("X-Content-Type-Options", "nosniff");
                    ctx.header("Referrer-Policy", "same-origin");
                    if (ctx.path().startsWith("/api/")) {
                      ctx.header("Cache-Control", "no-store");
                      String origin = ctx.header("Origin");
                      if (!Set.of("GET", "HEAD").contains(ctx.req().getMethod())
                          && origin != null
                          && !origin.equals(ctx.scheme() + "://" + ctx.header("Host")))
                        throw new ProjectException(403, "Please submit changes from this website.");
                    }
                  });
                  config.routes.get(
                      "/",
                      ctx -> {
                        try (InputStream in =
                            getClass().getResourceAsStream("/static/index.html")) {
                          ctx.contentType("text/html; charset=utf-8")
                              .result(Objects.requireNonNull(in).readAllBytes());
                        }
                      });
                  config.routes.get("/favicon.ico", ctx -> ctx.status(204));
                  config.routes.get("/uploads/{filename}", this::downloadUpload);
                  config.routes.get("/api/<path>", this::handleApi);
                  config.routes.post("/api/<path>", this::handleApi);
                  config.routes.put("/api/<path>", this::handleApi);
                  config.routes.patch("/api/<path>", this::handleApi);
                  config.routes.delete("/api/<path>", this::handleApi);
                  config.routes.exception(
                      ProjectException.class,
                      (e, ctx) -> writeJson(ctx, e.getStatus(), Map.of("detail", e.getMessage())));
                  config.routes.exception(
                      Exception.class,
                      (e, ctx) -> {
                        LOG.log(Level.SEVERE, "Request failed", e);
                        writeJson(
                            ctx,
                            500,
                            Map.of("detail", "The action could not be completed. Please retry."));
                      });
                  config.routes.error(
                      404,
                      ctx -> writeJson(ctx, 404, Map.of("detail", "Page or action not found.")));
                })
            .start("127.0.0.1", port);
    return app;
  }

  public static void main(String[] args) throws Exception {
    int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8000"));
    Path data = Path.of(System.getenv().getOrDefault("CAMPUSFINDER_DATA", "data"));
    CampusFinderServer server = new CampusFinderServer(data);
    server.start(port);
    Runtime.getRuntime().addShutdownHook(new Thread(server::close));
    System.out.println(
        "CampusFinder Java is ready at http://127.0.0.1:" + port + " (no Python required)");
  }

  @Override
  public void close() {
    if (app != null) {
      app.stop();
      app = null;
    }
    features.close();
  }

  private void handleApi(Context ctx) throws Exception {
    synchronized (requestLock) {
      api(ctx);
    }
  }

  private void api(Context ctx) throws Exception {
    String path = ctx.path(), method = ctx.req().getMethod();
    Map<String, String> q = query(ctx);
    if (path.equals("/api/health") && method.equals("GET")) {
      writeJson(
          ctx,
          200,
          Map.of(
              "status",
              "ok",
              "backend",
              "Java",
              "framework",
              "Javalin",
              "model",
              "50-feature Logistic Regression in Java",
              "python_required",
              false));
      return;
    }
    if (path.equals("/api/auth/login") && method.equals("POST")) {
      signIn(ctx, auth.login(body(ctx)));
      return;
    }
    if (path.equals("/api/auth/register") && method.equals("POST")) {
      signIn(ctx, auth.register(body(ctx)));
      return;
    }
    Map<String, Object> user = user(ctx);
    if (path.equals("/api/auth/me") && method.equals("GET")) {
      writeJson(ctx, 200, user);
      return;
    }
    if (path.equals("/api/auth/logout") && method.equals("POST")) {
      auth.logout(token(ctx));
      ctx.header("Set-Cookie", "campus_session=; HttpOnly; SameSite=Strict; Path=/; Max-Age=0");
      writeJson(ctx, 200, Map.of("message", "Signed out."));
      return;
    }
    if (path.equals("/api/items/my-posts") && method.equals("GET")) {
      writeJson(ctx, 200, campus.myPosts(user));
      return;
    }
    if (path.equals("/api/items/my-stats") && method.equals("GET")) {
      writeJson(ctx, 200, campus.myStats(user));
      return;
    }
    if (path.equals("/api/items/upload") && method.equals("POST")) {
      var file = saveUpload(ctx.uploadedFile("file"), user, false);
      writeJson(ctx, 200, Map.of("image_url", file.get("attachment_url")));
      return;
    }
    if ((path.equals("/api/items/lost") || path.equals("/api/items/found"))
        && method.equals("POST")) {
      var form = form(ctx);
      UploadedFile image = ctx.uploadedFile("image");
      if (image != null && !image.filename().isBlank() && image.size() > 0)
        form.put("image_url", saveUpload(image, user, false).get("attachment_url"));
      else {
        String url = value(form, "image_url");
        if (url.isBlank()) form.put("image_url", null);
        else if (db.query(
                "SELECT filename FROM uploads WHERE filename=? AND owner_id=?",
                url.replaceFirst("^/uploads/", ""),
                user.get("id"))
            .isEmpty()) throw new ProjectException(400, "Upload your own image attachment.");
      }
      writeJson(ctx, 200, campus.createItem(form, path.endsWith("/lost") ? "LOST" : "FOUND", user));
      return;
    }
    if (path.equals("/api/items/lost") && method.equals("GET")) {
      writeJson(ctx, 200, campus.allItems(q, user, true));
      return;
    }
    if (path.matches("/api/items/[^/]+")) {
      String id = path.substring("/api/items/".length());
      Object result =
          switch (method) {
            case "GET" -> campus.visibleItem(id, user);
            case "PUT" -> campus.updateItem(id, form(ctx), user);
            case "DELETE" -> campus.deleteItem(id, user);
            default -> throw new ProjectException(405, "Method not allowed.");
          };
      writeJson(ctx, 200, result);
      return;
    }
    if (path.equals("/api/admin/stats") && method.equals("GET")) {
      writeJson(ctx, 200, campus.adminStats(user));
      return;
    }
    if (path.equals("/api/admin/all-items") && method.equals("GET")) {
      writeJson(ctx, 200, campus.allItems(q, user, false));
      return;
    }
    if (path.equals("/api/admin/matches") && method.equals("GET")) {
      writeJson(ctx, 200, campus.adminMatches(q.getOrDefault("status_filter", "PENDING"), user));
      return;
    }
    if (path.matches("/api/admin/matches/[^/]+/(approve|reject)") && method.equals("POST")) {
      String[] parts = path.split("/");
      writeJson(ctx, 200, campus.decideMatch(parts[4], parts[5].equals("approve"), user));
      return;
    }
    if (path.equals("/api/chat/rooms") && method.equals("GET")) {
      writeJson(ctx, 200, campus.rooms(user));
      return;
    }
    if (path.matches("/api/chat/rooms/[^/]+/messages") && method.equals("GET")) {
      writeJson(ctx, 200, campus.messages(path.split("/")[4], user));
      return;
    }
    if (path.matches("/api/chat/rooms/[^/]+/messages") && method.equals("POST")) {
      writeJson(
          ctx,
          200,
          campus.sendMessage(path.split("/")[4], value(body(ctx), "content"), Map.of(), user));
      return;
    }
    if (path.matches("/api/chat/rooms/[^/]+/messages/media") && method.equals("POST")) {
      String room = path.split("/")[4];
      CampusService.requireOpen(campus.room(room, user, false));
      var attachment = saveUpload(ctx.uploadedFile("file"), user, true);
      writeJson(
          ctx,
          200,
          campus.sendMessage(
              room, Objects.toString(ctx.formParam("content"), ""), attachment, user));
      return;
    }
    if (path.matches("/api/chat/rooms/[^/]+/(resolve|unresolve|dismiss|reopen)")
        && method.equals("POST")) {
      String[] parts = path.split("/");
      String room = parts[4], action = parts[5];
      Object result =
          switch (action) {
            case "resolve" -> campus.feature("confirm", user, Map.of("room_id", room));
            case "unresolve" -> campus.feature("unconfirm", user, Map.of("room_id", room));
            case "dismiss" -> campus.dismiss(room, user);
            default -> campus.reopen(room, user);
          };
      writeJson(ctx, 200, result);
      return;
    }
    if (path.equals("/api/complaints") && method.equals("GET")) {
      writeJson(ctx, 200, campus.complaints(user));
      return;
    }
    if (path.equals("/api/complaints") && method.equals("POST")) {
      writeJson(ctx, 200, campus.submitComplaint(body(ctx), user));
      return;
    }
    if (path.matches("/api/complaints/[^/]+/conversation") && method.equals("GET")) {
      writeJson(ctx, 200, campus.complaintConversation(path.split("/")[3], user));
      return;
    }
    if (path.matches("/api/complaints/[^/]+") && method.equals("PATCH")) {
      writeJson(ctx, 200, campus.reviewComplaint(path.split("/")[3], body(ctx), user));
      return;
    }
    if (path.startsWith("/api/java/")) {
      String action = path.substring("/api/java/".length());
      Object result;
      if (action.equals("health") && method.equals("GET"))
        result =
            Map.of(
                "runtime",
                "Java " + Runtime.version(),
                "database",
                "SQLite / JDBC",
                "inference",
                "Pure Java Logistic Regression",
                "backend",
                "Java HTTP server");
      else if (action.equals("reports") && method.equals("GET"))
        result = campus.feature("search", user, new LinkedHashMap<>(q));
      else if (action.equals("draft") && method.equals("GET"))
        result = campus.feature("restore_draft", user, Map.of());
      else if (action.equals("draft") && method.equals("POST"))
        result = campus.feature("save_draft", user, body(ctx));
      else if (action.equals("activity") && method.equals("GET"))
        result = campus.feature("activity", user, Map.of());
      else if (action.startsWith("compare/") && method.equals("GET"))
        result =
            campus.feature(
                "compare", user, Map.of("room_id", action.substring("compare/".length())));
      else if (action.equals("export") && method.equals("GET")) {
        @SuppressWarnings("unchecked")
        var data = (Map<String, Object>) campus.feature("export", user, Map.of());
        ctx.contentType("text/csv; charset=utf-8")
            .header("Content-Disposition", "attachment; filename=campus-reports.csv")
            .result(Base64.getDecoder().decode(value(data, "csv_base64")));
        return;
      } else throw new ProjectException(404, "Action not found.");
      writeJson(ctx, 200, result);
      return;
    }
    throw new ProjectException(404, "Page or action not found.");
  }

  private void signIn(Context ctx, Map<String, Object> result) throws Exception {
    ctx.header(
        "Set-Cookie",
        "campus_session="
            + result.get("access_token")
            + "; HttpOnly; SameSite=Strict; Path=/; Max-Age=604800");
    writeJson(ctx, 200, result);
  }

  private String token(Context ctx) {
    String header = ctx.header("Authorization");
    if (header != null && header.startsWith("Bearer ")) return header.substring(7);
    return ctx.cookie("campus_session");
  }

  private Map<String, Object> user(Context ctx) throws Exception {
    return auth.authenticate(token(ctx));
  }

  private static Map<String, Object> body(Context ctx) {
    if (ctx.contentType() == null || !ctx.contentType().startsWith("application/json"))
      throw new ProjectException(415, "Send a JSON request.");
    if (ctx.bodyAsBytes().length > 32768) throw new ProjectException(413, "Form is too large.");
    try {
      return JSON.readValue(ctx.body(), new TypeReference<LinkedHashMap<String, Object>>() {});
    } catch (Exception e) {
      throw new ProjectException(400, "Please check the submitted form.");
    }
  }

  private static Map<String, Object> form(Context ctx) {
    Map<String, Object> values = new LinkedHashMap<>();
    ctx.formParamMap().forEach((k, v) -> values.put(k, v.isEmpty() ? "" : v.get(0)));
    return values;
  }

  private static Map<String, String> query(Context ctx) {
    Map<String, String> values = new HashMap<>();
    ctx.queryParamMap().forEach((k, v) -> values.put(k, v.isEmpty() ? "" : v.get(0)));
    return values;
  }

  private static void writeJson(Context ctx, int status, Object value) {
    try {
      ctx.status(status)
          .contentType("application/json; charset=utf-8")
          .result(JSON.writeValueAsString(value));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private Map<String, Object> saveUpload(UploadedFile file, Map<String, Object> user, boolean media)
      throws Exception {
    if (file == null || file.filename().isBlank())
      throw new ProjectException(400, "Choose a file.");
    String original = file.filename().replace('\\', '/');
    original = original.substring(original.lastIndexOf('/') + 1);
    int dot = original.lastIndexOf('.');
    String ext = dot < 0 ? "" : original.substring(dot).toLowerCase(Locale.ROOT);
    Map<String, String> allowed =
        new HashMap<>(
            Map.of(
                ".jpg",
                "image/jpeg",
                ".jpeg",
                "image/jpeg",
                ".png",
                "image/png",
                ".webp",
                "image/webp",
                ".gif",
                "image/gif"));
    if (media)
      allowed.putAll(Map.of(".mp4", "video/mp4", ".webm", "video/webm", ".mov", "video/quicktime"));
    String type = allowed.get(ext);
    if (type == null)
      throw new ProjectException(
          400, "Choose a supported image" + (media ? " or video" : "") + " file.");
    int limit = (media ? 25 : 5) * 1024 * 1024;
    byte[] bytes;
    try (InputStream in = file.content()) {
      bytes = in.readNBytes(limit + 1);
    }
    if (bytes.length > limit)
      throw new ProjectException(400, "File must be " + (media ? 25 : 5) + "MB or smaller.");
    if (!validHeader(bytes, type))
      throw new ProjectException(400, "The file contents do not match its image/video type.");
    String name = UUID.randomUUID().toString().replace("-", "") + ext;
    Path target = uploads.resolve(name);
    Files.write(target, bytes, StandardOpenOption.CREATE_NEW);
    try {
      db.update(
          "INSERT INTO uploads VALUES(?,?,?,?,?)",
          name,
          user.get("id"),
          type,
          bytes.length,
          Instant.now().toString());
    } catch (Exception e) {
      Files.deleteIfExists(target);
      throw e;
    }
    return Map.of(
        "attachment_url",
        "/uploads/" + name,
        "attachment_type",
        type.startsWith("image") ? "image" : "video",
        "attachment_name",
        original);
  }

  private static boolean validHeader(byte[] b, String type) {
    if (b.length < 12) return false;
    return switch (type) {
      case "image/jpeg" -> (b[0] & 255) == 255 && (b[1] & 255) == 216 && (b[2] & 255) == 255;
      case "image/png" ->
          Arrays.equals(Arrays.copyOf(b, 8), new byte[] {(byte) 137, 80, 78, 71, 13, 10, 26, 10});
      case "image/gif" -> new String(b, 0, 6, StandardCharsets.US_ASCII).matches("GIF8[79]a");
      case "image/webp" ->
          new String(b, 0, 4, StandardCharsets.US_ASCII).equals("RIFF")
              && new String(b, 8, 4, StandardCharsets.US_ASCII).equals("WEBP");
      case "video/webm" ->
          (b[0] & 255) == 26 && (b[1] & 255) == 69 && (b[2] & 255) == 223 && (b[3] & 255) == 163;
      default -> new String(b, 4, 4, StandardCharsets.US_ASCII).matches("ftyp|moov|mdat|wide");
    };
  }

  private void downloadUpload(Context ctx) throws Exception {
    var user = user(ctx);
    String name = ctx.pathParam("filename");
    if (!name.matches("(?:chat_)?[a-zA-Z0-9_-]+\\.(?:jpg|jpeg|png|webp|gif|mp4|webm|mov)"))
      throw new ProjectException(404, "File not found.");
    Path path = uploads.resolve(name).normalize();
    if (!path.startsWith(uploads) || !Files.isRegularFile(path))
      throw new ProjectException(404, "File not found.");
    String url = "/uploads/" + name;
    boolean allowed =
        CampusService.admin(user)
            || !db.query(
                    "SELECT filename FROM uploads WHERE filename=? AND owner_id=?",
                    name,
                    user.get("id"))
                .isEmpty();
    if (!allowed) {
      allowed =
          !db.query(
                  "SELECT i.id FROM items i WHERE i.image_url=? AND (i.reporter_id=? OR"
                      + " EXISTS(SELECT 1 FROM matches m JOIN items l ON l.id=m.lost_item_id WHERE"
                      + " m.found_item_id=i.id AND m.status='APPROVED' AND l.reporter_id=?))",
                  url,
                  user.get("id"),
                  user.get("id"))
              .isEmpty();
      if (!allowed)
        allowed =
            !db.query(
                    "SELECT msg.id FROM messages msg JOIN chat_rooms cr ON cr.id=msg.chat_room_id"
                        + " WHERE msg.attachment_url=? AND (cr.lost_reporter_id=? OR"
                        + " cr.found_reporter_id=?)",
                    url,
                    user.get("id"),
                    user.get("id"))
                .isEmpty();
    }
    if (!allowed) throw new ProjectException(403, "This attachment is private.");
    ctx.header("Cache-Control", "private, no-store").header("Accept-Ranges", "bytes");
    String type = Files.probeContentType(path);
    ctx.contentType(type == null ? "application/octet-stream" : type);
    long length = Files.size(path);
    String range = ctx.header("Range");
    if (range != null && range.matches("bytes=\\d+-\\d*")) {
      String[] parts = range.substring(6).split("-", -1);
      long start = Long.parseLong(parts[0]),
          end = parts[1].isEmpty() ? length - 1 : Math.min(Long.parseLong(parts[1]), length - 1);
      if (start >= length || end < start) {
        ctx.status(416).header("Content-Range", "bytes */" + length);
        return;
      }
      try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "r")) {
        file.seek(start);
        byte[] data = new byte[(int) (end - start + 1)];
        file.readFully(data);
        ctx.status(206)
            .header("Content-Range", "bytes " + start + "-" + end + "/" + length)
            .result(data);
      }
    } else ctx.result(Files.newInputStream(path));
  }
}
