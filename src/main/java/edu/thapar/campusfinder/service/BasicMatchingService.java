package edu.thapar.campusfinder.service;

import edu.thapar.campusfinder.model.ItemReport;
import java.util.*;

public final class BasicMatchingService implements MatchingService {
  @Override
  public String name() {
    return "Keyword baseline (Java)";
  }

  @Override
  public MatchResult compare(ItemReport lost, ItemReport found) {
    var a = lost.toMap();
    var b = found.toMap();
    Set<String> left = tokens(a.get("title") + " " + a.get("description")),
        right = tokens(b.get("title") + " " + b.get("description"));
    Set<String> shared = new TreeSet<>(left);
    shared.retainAll(right);
    Set<String> union = new HashSet<>(left);
    union.addAll(right);
    double category = a.get("category").equals(b.get("category")) ? 20 : 0;
    double score =
        Math.round((category + (union.isEmpty() ? 0 : 80.0 * shared.size() / union.size())) * 10)
            / 10.;
    return new MatchResult(
        score,
        60,
        name(),
        Map.of(
            "shared_terms",
            shared,
            "explanation",
            "20 points for category agreement; up to 80 for keyword Jaccard overlap."));
  }

  private Set<String> tokens(String text) {
    return new HashSet<>(Arrays.asList(text.toLowerCase(Locale.ROOT).split("\\W+")));
  }
}
