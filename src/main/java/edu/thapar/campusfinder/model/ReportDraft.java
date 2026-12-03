package edu.thapar.campusfinder.model;

import java.io.Serializable;
import java.util.*;

public final class ReportDraft implements Serializable {
  private static final long serialVersionUID = 1L;
  private final HashMap<String, String> fields;

  // Constructor overloading: a blank draft or a draft initialized from a form.
  public ReportDraft() {
    this(Map.of("type", "LOST"));
  }

  public ReportDraft(Map<String, String> fields) {
    this.fields = new HashMap<>(fields);
  }

  public Map<String, String> getFields() {
    return Collections.unmodifiableMap(fields);
  }
}
