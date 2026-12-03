package edu.thapar.campusfinder.model;

import java.util.Map;

public final class LostReport extends ItemReport {
  public LostReport(Map<String, Object> row) {
    super(row);
  }

  @Override
  public String getType() {
    return "LOST";
  }

  @Override
  public String getLocationLabel() {
    return "Last seen at";
  }

  @Override
  public String getNextAction() {
    return "Check suggested found items";
  }
}
