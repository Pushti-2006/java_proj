package edu.thapar.campusfinder.model;

import java.util.Map;

public final class FoundReport extends ItemReport {
  public FoundReport(Map<String, Object> row) {
    super(row);
  }

  @Override
  public String getType() {
    return "FOUND";
  }

  @Override
  public String getLocationLabel() {
    return "Found at";
  }

  @Override
  public String getNextAction() {
    return "Keep the item safe for its owner";
  }
}
