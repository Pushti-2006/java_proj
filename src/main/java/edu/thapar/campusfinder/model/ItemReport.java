package edu.thapar.campusfinder.model;

import edu.thapar.campusfinder.exception.ProjectException;
import java.time.LocalDate;
import java.util.*;

/** Shared state is private. Subclasses supply report-specific behaviour. */
public abstract class ItemReport {
  private final String id, ownerId, title, category, description, location, itemDate, createdAt;
  private String status;

  protected ItemReport(Map<String, Object> row) {
    id = value(row, "id");
    ownerId = value(row, "owner_id");
    title = value(row, "title");
    category = value(row, "category");
    description = value(row, "description");
    location = value(row, "location");
    itemDate = value(row, "item_date");
    createdAt = value(row, "created_at");
    status = row.getOrDefault("status", "OPEN").toString();
  }

  public abstract String getType();

  public abstract String getLocationLabel();

  public abstract String getNextAction();

  public final String getId() {
    return id;
  }

  public final String getOwnerId() {
    return ownerId;
  }

  public final String getStatus() {
    return status;
  }

  public final void closeAfterVerifiedHandover(Handover handover) {
    if (!handover.isComplete() || !handover.includesReport(id))
      throw new ProjectException(409, "Both participants must confirm this report's handover.");
    status = "CLOSED";
  }

  public void validate() {
    for (String field : List.of("title", "category", "description", "location", "item_date"))
      if (value(toMap(), field).isBlank())
        throw new ProjectException(400, "Please enter " + field.replace('_', ' ') + ".");
    if (title.length() > 150 || description.length() > 3000)
      throw new ProjectException(400, "Title or description is too long.");
    try {
      if (LocalDate.parse(itemDate).isAfter(LocalDate.now()))
        throw new ProjectException(400, "The report date cannot be in the future.");
    } catch (java.time.format.DateTimeParseException e) {
      throw new ProjectException(400, "Please enter a valid date.");
    }
  }

  public Map<String, Object> toMap() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("id", id);
    out.put("owner_id", ownerId);
    out.put("type", getType());
    out.put("title", title);
    out.put("category", category);
    out.put("description", description);
    out.put("location", location);
    out.put("item_date", itemDate);
    out.put("created_at", createdAt);
    out.put("status", status);
    out.put("location_label", getLocationLabel());
    out.put("next_action", getNextAction());
    return out;
  }

  public static ItemReport from(Map<String, Object> row) {
    return switch (value(row, "type")) {
      case "LOST" -> new LostReport(row);
      case "FOUND" -> new FoundReport(row);
      default -> throw new ProjectException(400, "Choose Lost or Found.");
    };
  }

  public static String value(Map<String, Object> map, String key) {
    return Objects.toString(map.get(key), "").trim();
  }
}
