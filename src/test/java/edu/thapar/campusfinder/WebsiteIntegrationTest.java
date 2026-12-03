package edu.thapar.campusfinder;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

/** Starts the real Java HTTP server with a fresh database; no Python process or bridge. */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class WebsiteIntegrationTest {
  @TempDir static Path temp;
  static CampusFinderServer server;
  static String base, owner, finder, stranger, admin, lost, found, room;
  static final HttpClient HTTP = HttpClient.newHttpClient();
  static final ObjectMapper JSON = new ObjectMapper();
  static final String TITLE = "Samsung Galaxy A54 integration phone";
  static final String DETAILS =
      "Black Samsung Galaxy A54 phone, glass body, cracked screen and star sticker.";

  record Result(int status, JsonNode json, String text) {}

  @BeforeAll
  static void start() throws Exception {
    server = new CampusFinderServer(temp);
    base = "http://127.0.0.1:" + server.start(0).port();
    owner = register("owner");
    finder = register("finder");
    stranger = register("stranger");
    admin =
        api(
                "POST",
                "/api/auth/login",
                Map.of("email", "admin@campus.edu", "password", "Admin@123"),
                null)
            .json
            .path("access_token")
            .asText();
  }

  @AfterAll
  static void stop() {
    if (server != null) server.close();
  }

  static String register(String name) throws Exception {
    Result r =
        api(
            "POST",
            "/api/auth/register",
            Map.of(
                "email",
                name + UUID.randomUUID().toString().substring(0, 8) + "@campus.edu",
                "password",
                "Student@123",
                "full_name",
                "Java " + name),
            null);
    assertEquals(200, r.status, r.text);
    return r.json.path("access_token").asText();
  }

  static Result api(String method, String path, Object body, String token) throws Exception {
    var builder = HttpRequest.newBuilder(URI.create(base + path));
    if (token != null) builder.header("Authorization", "Bearer " + token);
    if (body == null) builder.method(method, HttpRequest.BodyPublishers.noBody());
    else
      builder
          .header("Content-Type", "application/json")
          .method(method, HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
    var r = HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    JsonNode json;
    try {
      json = JSON.readTree(r.body());
    } catch (Exception e) {
      json = JSON.createObjectNode();
    }
    return new Result(r.statusCode(), json, r.body());
  }

  static Result form(String method, String path, Map<String, String> fields, String token)
      throws Exception {
    String boundary = "JavaBoundary" + UUID.randomUUID();
    StringBuilder body = new StringBuilder();
    fields.forEach((key, value) ->
        body.append("--")
            .append(boundary)
            .append("\r\nContent-Disposition: form-data; name=\"")
            .append(key)
            .append("\"\r\n\r\n")
            .append(value)
            .append("\r\n"));
    body.append("--").append(boundary).append("--\r\n");
    var r =
        HTTP.send(
            HttpRequest.newBuilder(URI.create(base + path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .method(method, HttpRequest.BodyPublishers.ofString(body.toString()))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    return new Result(r.statusCode(), JSON.readTree(r.body()), r.body());
  }

  static Map<String, String> report(String date) {
    return Map.of(
        "title",
        TITLE,
        "category",
        "Electronics",
        "description",
        DETAILS,
        "location",
        "Library",
        "item_date",
        date);
  }

  @Test
  @Order(1)
  void originalInterfaceAndJavaRuntimeAreServed() throws Exception {
    Result health = api("GET", "/api/health", null, null);
    assertEquals("Java", health.json.path("backend").asText());
    assertFalse(health.json.path("python_required").asBoolean());
    assertTrue(api("GET", "/", null, null).text.contains("CampusFinder"));
    assertEquals(200, api("GET", "/static/js/java-features.js", null, null).status);
    assertEquals(
        400,
        api(
                "POST",
                "/api/auth/register",
                Map.of(
                    "email", "person@gmail.com", "full_name", "Person", "password", "Student@123"),
                null)
            .status);
    assertEquals(
        401,
        api(
                "POST",
                "/api/auth/login",
                Map.of("email", "admin@campus.edu", "password", "incorrect"),
                null)
            .status);
    assertEquals(
        403,
        api(
                "POST",
                "/api/auth/register",
                Map.of(
                    "email",
                    "newadmin@campus.edu",
                    "full_name",
                    "New Admin",
                    "password",
                    "Student@123",
                    "role",
                    "ADMIN"),
                null)
            .status);
  }

  @Test
  @Order(2)
  void actualMatchingAllowsSevenDayLaterFoundDateAndPreservesPrivacy() throws Exception {
    Result l =
        form("POST", "/api/items/lost", report(LocalDate.now().minusDays(7).toString()), owner);
    assertEquals(200, l.status, l.text);
    lost = l.json.path("item_id").asText();
    Result f = form("POST", "/api/items/found", report(LocalDate.now().toString()), finder);
    assertEquals(200, f.status, f.text);
    found = f.json.path("item_id").asText();
    assertTrue(f.json.path("matches_found").asInt() > 0);
    var rooms = api("GET", "/api/chat/rooms", null, owner).json.path("rooms");
    assertEquals(1, rooms.size());
    room = rooms.get(0).path("room_id").asText();
    assertEquals(403, api("GET", "/api/items/" + found, null, stranger).status);
    assertEquals(200, api("GET", "/api/items/" + found, null, owner).status);
    assertEquals(403, api("GET", "/api/chat/rooms/" + room + "/messages", null, stranger).status);
    assertEquals(
        "Last seen at",
        api("GET", "/api/java/reports", null, owner)
            .json
            .path("items")
            .get(0)
            .path("location_label")
            .asText());
    assertEquals(
        "Found at",
        api("GET", "/api/java/reports", null, finder)
            .json
            .path("items")
            .get(0)
            .path("location_label")
            .asText());
  }

  @Test
  @Order(3)
  void draftsSearchExportAndMatchingInterfacesWorkThroughHttp() throws Exception {
    assertEquals(
        200,
        api(
                "POST",
                "/api/java/draft",
                Map.of("type", "LOST", "title", "Unfinished draft", "description", "Saved text"),
                owner)
            .status);
    assertEquals(
        "Unfinished draft", api("GET", "/api/java/draft", null, owner).json.path("title").asText());
    assertFalse(api("GET", "/api/java/draft", null, stranger).json.has("title"));
    for (String suffix :
        List.of("", "&category=Electronics", "&category=Electronics&location=Library")) {
      Result r = api("GET", "/api/java/reports?search=Samsung" + suffix, null, owner);
      assertEquals(1, r.json.path("count").asInt());
      assertTrue(r.json.path("java_overload").asText().contains("searchReports"));
    }
    Result csv = api("GET", "/api/java/export", null, owner);
    assertEquals(200, csv.status);
    assertTrue(csv.text.contains(TITLE));
    assertEquals(401, api("GET", "/api/java/export", null, null).status);
    Result comparison = api("GET", "/api/java/compare/" + room, null, owner);
    assertEquals(2, comparison.json.path("results").size());
    assertEquals(
        50, comparison.json.path("results").get(1).path("evidence").path("feature_count").asInt());
    assertEquals(403, api("GET", "/api/java/compare/" + room, null, stranger).status);
    assertEquals(200, api("GET", "/api/java/activity", null, owner).status);
  }

  @Test
  @Order(4)
  void uploadsAndPrivateMessagingRetainTheirOriginalContract() throws Exception {
    Result sent =
        api(
            "POST",
            "/api/chat/rooms/" + room + "/messages",
            Map.of("content", "Meet at the Library desk."),
            owner);
    assertEquals(200, sent.status, sent.text);
    assertEquals("Meet at the Library desk.", sent.json.path("content").asText());
    assertTrue(
        api("GET", "/api/chat/rooms/" + room + "/messages", null, finder)
            .text
            .contains("Library desk"));
    String boundary = "UploadBoundary";
    byte[] image =
        Base64.getDecoder()
            .decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jRZkAAAAASUVORK5CYII=");
    var buffer = new java.io.ByteArrayOutputStream();
    buffer.write(
        ("--"
                + boundary
                + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"photo.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n")
            .getBytes(StandardCharsets.UTF_8));
    buffer.write(image);
    buffer.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
    var request =
        HttpRequest.newBuilder(URI.create(base + "/api/chat/rooms/" + room + "/messages/media"))
            .header("Authorization", "Bearer " + finder)
            .header("Content-Type", "multipart/form-data; boundary=" + boundary)
            .POST(HttpRequest.BodyPublishers.ofByteArray(buffer.toByteArray()))
            .build();
    var uploaded = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    assertEquals(200, uploaded.statusCode(), uploaded.body());
    String url = JSON.readTree(uploaded.body()).path("attachment_url").asText();
    assertEquals(200, api("GET", url, null, owner).status);
    assertEquals(403, api("GET", url, null, stranger).status);
    assertEquals(401, api("GET", url, null, null).status);
    var range =
        HTTP.send(
            HttpRequest.newBuilder(URI.create(base + url))
                .header("Authorization", "Bearer " + owner)
                .header("Range", "bytes=0-7")
                .build(),
            HttpResponse.BodyHandlers.ofByteArray());
    assertEquals(206, range.statusCode());
    assertEquals(8, range.body().length);
  }

  @Test
  @Order(5)
  void complaintEscalationReviewAndReopenArePreserved() throws Exception {
    assertEquals(200, api("POST", "/api/chat/rooms/" + room + "/dismiss", Map.of(), owner).status);
    Result listed = api("GET", "/api/complaints", null, owner);
    assertEquals(1, listed.json.path("complaints").size());
    String complaint = listed.json.path("complaints").get(0).path("id").asText();
    Result submitted =
        api(
            "POST",
            "/api/complaints",
            Map.of(
                "room_id",
                room,
                "category",
                "HANDOVER_ISSUE",
                "details",
                "We need help arranging the handover."),
            owner);
    assertEquals(200, submitted.status, submitted.text);
    assertEquals(complaint, submitted.json.path("id").asText());
    assertEquals(
        0, api("GET", "/api/complaints", null, stranger).json.path("counts").path("ALL").asInt());
    assertEquals(
        403, api("GET", "/api/complaints/" + complaint + "/conversation", null, finder).status);
    assertEquals(
        200, api("GET", "/api/complaints/" + complaint + "/conversation", null, admin).status);
    assertEquals(
        403,
        api(
                "PATCH",
                "/api/complaints/" + complaint,
                Map.of("status", "RESOLVED", "admin_notes", "Reviewed"),
                owner)
            .status);
    assertEquals(
        200,
        api(
                "PATCH",
                "/api/complaints/" + complaint,
                Map.of("status", "RESOLVED", "admin_notes", "Conversation reviewed."),
                admin)
            .status);
    assertEquals(403, api("POST", "/api/chat/rooms/" + room + "/reopen", Map.of(), finder).status);
    assertEquals(200, api("POST", "/api/chat/rooms/" + room + "/reopen", Map.of(), owner).status);
    assertEquals(
        1, api("GET", "/api/complaints", null, owner).json.path("counts").path("RESOLVED").asInt());
  }

  @Test
  @Order(6)
  void bothParticipantsMustConfirmAndDirectStatusEditsAreRejected() throws Exception {
    assertEquals(
        409, form("PUT", "/api/items/" + lost, Map.of("status_val", "CLOSED"), owner).status);
    assertEquals(
        403, api("POST", "/api/chat/rooms/" + room + "/resolve", Map.of(), stranger).status);
    assertEquals(
        "WAITING_FOR_OTHER_USER",
        api("POST", "/api/chat/rooms/" + room + "/resolve", Map.of(), owner)
            .json
            .path("status")
            .asText());
    assertEquals(
        "OPEN",
        api("POST", "/api/chat/rooms/" + room + "/unresolve", Map.of(), owner)
            .json
            .path("status")
            .asText());
    api("POST", "/api/chat/rooms/" + room + "/resolve", Map.of(), owner);
    assertEquals(
        "RESOLVED",
        api("POST", "/api/chat/rooms/" + room + "/resolve", Map.of(), finder)
            .json
            .path("status")
            .asText());
    assertEquals(
        "CLOSED", api("GET", "/api/items/" + lost, null, owner).json.path("status").asText());
    assertEquals(
        "CLOSED", api("GET", "/api/items/" + found, null, finder).json.path("status").asText());
    assertEquals(
        400,
        api("POST", "/api/chat/rooms/" + room + "/messages", Map.of("content", "Too late"), owner)
            .status);
    assertEquals(
        400, api("POST", "/api/chat/rooms/" + room + "/unresolve", Map.of(), owner).status);
    assertEquals(
        1, api("GET", "/api/items/my-stats", null, owner).json.path("verified_recoveries").asInt());
  }

  @Test
  @Order(7)
  void adminOverviewAndValidationContinueToWork() throws Exception {
    assertEquals(403, api("GET", "/api/admin/all-items", null, owner).status);
    assertEquals(200, api("GET", "/api/admin/stats", null, admin).status);
    assertTrue(
        api("GET", "/api/admin/matches?status_filter=ALL", null, admin).json.path("count").asInt()
            >= 1);
    var invalid = new HashMap<>(report(LocalDate.now().toString()));
    invalid.put("title", "   ");
    Result r = form("POST", "/api/items/lost", invalid, owner);
    assertEquals(400, r.status);
    assertTrue(r.json.path("detail").asText().contains("title"));
  }

  @Test
  @Order(8)
  void databaseSessionsReportsAndLegacyBcryptHashesSurviveRestart() throws Exception {
    server.close();
    try (var c =
            java.sql.DriverManager.getConnection(
                "jdbc:sqlite:" + temp.resolve("campus_lost_found.db"));
        var statement = c.createStatement()) {
      statement.executeUpdate(
          "UPDATE users SET password_hash=replace(password_hash,'$2a$','$2b$') WHERE"
              + " email='alex.chen@campus.edu'");
    }
    server = new CampusFinderServer(temp);
    base = "http://127.0.0.1:" + server.start(0).port();
    assertEquals(200, api("GET", "/api/auth/me", null, owner).status);
    assertEquals(
        "CLOSED", api("GET", "/api/items/" + lost, null, owner).json.path("status").asText());
    assertEquals(
        200,
        api(
                "POST",
                "/api/auth/login",
                Map.of("email", "alex.chen@campus.edu", "password", "Student@123"),
                null)
            .status);
    assertTrue(
        api("GET", "/api/java/draft", null, owner)
            .json
            .path("title")
            .asText()
            .contains("Unfinished"));
  }
}
