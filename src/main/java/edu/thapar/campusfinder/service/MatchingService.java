package edu.thapar.campusfinder.service;

import edu.thapar.campusfinder.model.ItemReport;
import java.util.Map;

public interface MatchingService {
  MatchResult compare(ItemReport lost, ItemReport found);

  String name();

  record MatchResult(double score, double threshold, String method, Map<String, Object> evidence) {
    public boolean isMatch() {
      return score >= threshold;
    }
  }
}
