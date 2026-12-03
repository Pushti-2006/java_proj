package edu.thapar.campusfinder.service;

import static edu.thapar.campusfinder.model.ItemReport.value;

import edu.thapar.campusfinder.exception.ProjectException;
import edu.thapar.campusfinder.repository.FeatureRepository;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;
import org.mindrot.jbcrypt.BCrypt;

/** Java-only authentication; database sessions survive restarts and store token hashes. */
public final class AuthenticationService {
  private final FeatureRepository db;
  private final SecureRandom random = new SecureRandom();

  public AuthenticationService(FeatureRepository db) {
    this.db = db;
  }

  public Map<String, Object> register(Map<String, Object> body) throws Exception {
    String email = value(body, "email").toLowerCase(Locale.ROOT),
        name = value(body, "full_name"),
        password = value(body, "password");
    if (!email.matches(
        "^[a-zA-Z0-9._%+-]+@([a-zA-Z0-9-]+\\.)*(edu|ac\\.[a-zA-Z]+|edu\\.[a-zA-Z]+)$"))
      throw new ProjectException(
          400, "Registration requires a valid college email address (.edu or .ac.*).");
    if (name.length() < 2 || name.length() > 100)
      throw new ProjectException(422, "Enter a name of 2 to 100 characters.");
    if (password.length() < 6 || password.getBytes(StandardCharsets.UTF_8).length > 72)
      throw new ProjectException(
          422, "Use a password of at least 6 characters and at most 72 bytes.");
    if (!db.query("SELECT id FROM users WHERE email=?", email).isEmpty())
      throw new ProjectException(400, "An account with this college email already exists.");
    if (value(body, "role").equals("ADMIN"))
      throw new ProjectException(
          403,
          "Administrator accounts are managed by the campus desk. Use a student account to"
              + " register.");
    String id = UUID.randomUUID().toString();
    db.update(
        "INSERT INTO users(id,email,password_hash,full_name,role,phone,created_at)"
            + " VALUES(?,?,?,?,?,?,?)",
        id,
        email,
        BCrypt.hashpw(password, BCrypt.gensalt(10)),
        name,
        "USER",
        body.get("phone"),
        Instant.now().toString());
    return issue(db.query("SELECT * FROM users WHERE id=?", id).get(0));
  }

  public Map<String, Object> login(Map<String, Object> body) throws Exception {
    var users =
        db.query(
            "SELECT * FROM users WHERE email=?", value(body, "email").toLowerCase(Locale.ROOT));
    boolean valid = false;
    if (!users.isEmpty())
      try {
        String hash = value(users.get(0), "password_hash").replaceFirst("^\\$2[by]\\$", "\\$2a\\$");
        valid = BCrypt.checkpw(value(body, "password"), hash);
      } catch (IllegalArgumentException ignored) {
      }
    if (!valid) throw new ProjectException(401, "Invalid college email or password.");
    return issue(users.get(0));
  }

  private Map<String, Object> issue(Map<String, Object> user) throws Exception {
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    db.update("DELETE FROM auth_sessions WHERE expires_at<?", Instant.now().getEpochSecond());
    db.update(
        "INSERT INTO auth_sessions VALUES(?,?,?)",
        hash(token),
        user.get("id"),
        Instant.now().plusSeconds(604800).getEpochSecond());
    return Map.of("access_token", token, "token_type", "bearer", "user", publicUser(user));
  }

  public Map<String, Object> authenticate(String token) throws Exception {
    if (token == null || token.length() > 200)
      throw new ProjectException(401, "Authentication required.");
    var users =
        db.query(
            "SELECT u.* FROM auth_sessions s JOIN users u ON u.id=s.user_id WHERE token_hash=? AND"
                + " expires_at>?",
            hash(token),
            Instant.now().getEpochSecond());
    if (users.isEmpty()) throw new ProjectException(401, "Invalid or expired token.");
    return publicUser(users.get(0));
  }

  public void logout(String token) throws Exception {
    if (token != null) db.update("DELETE FROM auth_sessions WHERE token_hash=?", hash(token));
  }

  public static Map<String, Object> publicUser(Map<String, Object> user) {
    Map<String, Object> out = new LinkedHashMap<>();
    for (String key : List.of("id", "email", "full_name", "role", "phone", "created_at"))
      out.put(key, user.get(key));
    return out;
  }

  private static String hash(String token) throws NoSuchAlgorithmException {
    return HexFormat.of()
        .formatHex(
            MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
  }
}
