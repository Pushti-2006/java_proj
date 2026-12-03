package edu.thapar.campusfinder.service;

import com.fasterxml.jackson.databind.*;
import edu.thapar.campusfinder.model.ItemReport;
import java.io.*;
import java.time.*;
import java.util.*;
import java.util.regex.*;

/** Pure Java port of the repository's 50-feature extractor and fitted logistic pipeline. */
public final class MlMatchingService implements MatchingService {
  private final JsonNode config;
  private final Set<String> stopwords, places;
  private final Map<String, String> synonyms, spellings, locationMap;
  private static final List<String> FIELDS =
      List.of("brand", "model", "color", "material", "identifying_marks");

  public MlMatchingService() throws IOException {
    try (var in = getClass().getResourceAsStream("/model.json")) {
      config = new ObjectMapper().readTree(in);
    }
    stopwords = set(config.get("stopwords"));
    places = set(config.get("place_keywords"));
    synonyms = map(config.get("synonyms"));
    spellings = map(config.get("deletion_spellings"));
    locationMap = map(config.get("location_map"));
  }

  public String name() {
    return "Logistic Regression · 50 features · Java";
  }

  public List<String> locations() {
    return new ArrayList<>(set(config.get("locations")));
  }

  public double threshold() {
    return config.path("threshold").asDouble();
  }

  @Override
  public MatchResult compare(ItemReport lost, ItemReport found) {
    double[] f = features(lost.toMap(), found.toMap());
    double score = scoreFeatures(f);
    var a = lost.toMap();
    var b = found.toMap();
    var shared = tokens(text(a));
    shared.retainAll(tokens(text(b)));
    return new MatchResult(
        score,
        threshold(),
        name(),
        Map.of(
            "shared_terms",
            new TreeSet<>(shared),
            "feature_count",
            f.length,
            "lost_details",
            details(text(a)),
            "found_details",
            details(text(b)),
            "explanation",
            "Original fitted scaler and logistic coefficients; inference and all features run in"
                + " Java."));
  }

  public double scoreFeatures(double[] f) {
    if (f.length != 50) throw new IllegalArgumentException("Expected 50 matching features.");
    double z = config.path("intercept").asDouble();
    for (int i = 0; i < f.length; i++)
      z +=
          ((f[i] - config.path("mean").get(i).asDouble()) / config.path("scale").get(i).asDouble())
              * config.path("coefficients").get(i).asDouble();
    double p = z >= 0 ? 1 / (1 + Math.exp(-z)) : Math.exp(z) / (1 + Math.exp(z));
    return Math.round(p * 1000) / 10.;
  }

  public List<String> featureNames() {
    List<String> names = new ArrayList<>();
    config.path("feature_names").forEach(n -> names.add(n.asText()));
    return List.copyOf(names);
  }

  public double[] features(Map<String, Object> a, Map<String, Object> b) {
    List<Double> f = new ArrayList<>();
    String ca = category(v(a, "category")), cb = category(v(b, "category"));
    double cat =
        !ca.isEmpty() && ca.equals(cb)
            ? 1
            : !ca.isEmpty() && !cb.isEmpty() && (ca.contains(cb) || cb.contains(ca)) ? .6 : 0;
    add(
        f,
        cat,
        blend(v(a, "title"), v(b, "title")),
        blend(v(a, "description"), v(b, "description")));
    String la = v(a, "location"),
        lb = v(b, "location"),
        canA = locationMap.getOrDefault(key(la), ""),
        canB = locationMap.getOrDefault(key(lb), "");
    var both = tokens(la);
    both.retainAll(tokens(lb));
    both.retainAll(places);
    boolean sharedPlace = !both.isEmpty();
    double location = blend(la, lb);
    if (!canA.isEmpty() && !canB.isEmpty()) {
      sharedPlace = canA.equals(canB);
      location = sharedPlace ? 1 : 0;
    } else if (sharedPlace) location = Math.max(location, .85);
    var ta = tokens(text(a));
    var tb = tokens(text(b));
    var common = new HashSet<>(ta);
    common.retainAll(tb);
    double contain = containment(ta, tb);
    add(
        f,
        location,
        date(v(a, "item_date"), v(b, "item_date")),
        Math.min(common.size() / 8., 1),
        contain,
        sharedPlace ? 1 : 0);
    List<Double> d = detailFeatures(v(a, "description"), v(b, "description"));
    f.addAll(d);
    List<Double> combined = detailFeatures(text(a), text(b));
    f.addAll(combined);
    for (int i = 0; i < 10; i += 2)
      f.add(combined.get(i + 1) == 1 && combined.get(i) == 0 ? 1. : 0.);
    String sa = subtype(text(a)), sb = subtype(text(b));
    boolean known = !sa.isEmpty() && !sb.isEmpty();
    add(f, known && sa.equals(sb) ? 1 : 0, known ? 1 : 0, known && !sa.equals(sb) ? 1 : 0);
    Set<String> na = matches("\\b\\d+\\b", text(a)), nb = matches("\\b\\d+\\b", text(b));
    add(
        f,
        jaccard(na, nb),
        !na.isEmpty() && !nb.isEmpty() ? 1 : 0,
        !na.isEmpty() && !nb.isEmpty() && Collections.disjoint(na, nb) ? 1 : 0);
    add(
        f,
        jaccard(grams(text(a)), grams(text(b))),
        jaccard(ta, tb),
        contain,
        !ta.isEmpty() && !tb.isEmpty() ? 1 - contain : 0);
    add(
        f,
        !ca.isEmpty() && !cb.isEmpty() ? 1 : 0,
        present(a, b, "item_date"),
        present(a, b, "description"),
        present(a, b, "title"));
    String ma = details(text(a)).get("identifying_marks"),
        mb = details(text(b)).get("identifying_marks");
    boolean marksKnown = !ma.isEmpty() && !mb.isEmpty(),
        absA = ma.contains("no visible marks"),
        absB = mb.contains("no visible marks");
    add(
        f,
        marksKnown && absA != absB ? 1 : 0,
        absA && absB ? 1 : 0,
        marksKnown && (absA || absB) ? 1 : 0);
    if (f.size() != 50) throw new IllegalStateException("Expected 50 features, got " + f.size());
    return f.stream().mapToDouble(Double::doubleValue).toArray();
  }

  private List<Double> detailFeatures(String a, String b) {
    var da = details(a);
    var db = details(b);
    List<Double> out = new ArrayList<>();
    for (String field : FIELDS) {
      String x = da.get(field), y = db.get(field);
      boolean known = !x.isEmpty() && !y.isEmpty();
      double score =
          field.equals("identifying_marks") && known
              ? jaccard(
                  new HashSet<>(Arrays.asList(x.split("; "))),
                  new HashSet<>(Arrays.asList(y.split("; "))))
              : known && x.equals(y) ? 1 : 0;
      add(out, score, known ? 1 : 0);
    }
    return out;
  }

  private Map<String, String> details(String value) {
    String lower = value.toLowerCase(Locale.ROOT);
    Matcher words = Pattern.compile("\\b[a-z]+\\b").matcher(lower);
    StringBuilder fixed = new StringBuilder();
    while (words.find())
      words.appendReplacement(
          fixed, Matcher.quoteReplacement(spellings.getOrDefault(words.group(), words.group())));
    words.appendTail(fixed);
    String text = fixed.toString();
    Map<String, String> out = new LinkedHashMap<>();
    for (String field : FIELDS) {
      Set<String> hits = new TreeSet<>();
      for (JsonNode termNode : config.path("vocab").path(field)) {
        String term = termNode.asText();
        List<String> phrases = new ArrayList<>();
        phrases.add(term);
        config.path("aliases").path(term).forEach(n -> phrases.add(n.asText()));
        for (String phrase : phrases) {
          String regex =
              "\\b"
                  + Arrays.stream(phrase.toLowerCase(Locale.ROOT).split(" "))
                      .map(Pattern::quote)
                      .reduce((x, y) -> x + "\\s+" + y)
                      .orElse("")
                  + "\\b";
          Matcher m = Pattern.compile(regex).matcher(text);
          while (m.find()) {
            if (Pattern.compile("\\b(?:not|no|without)\\s+(?:a\\s+)?$")
                .matcher(text.substring(Math.max(0, m.start() - 15), m.start()))
                .find()) continue;
            if (field.equals("color")
                && Pattern.compile("^\\s+(?:tape|thread|keychain|sticker)\\b")
                    .matcher(text.substring(m.end()))
                    .find()) continue;
            hits.add(term.toLowerCase(Locale.ROOT));
          }
        }
      }
      out.put(
          field,
          field.equals("identifying_marks")
              ? String.join("; ", hits)
              : hits.size() == 1 ? hits.iterator().next() : "");
    }
    return out;
  }

  private String normalize(String text) {
    List<String> words = new ArrayList<>();
    Matcher m = Pattern.compile("\\b[a-zA-Z0-9_-]+\\b").matcher(text.toLowerCase(Locale.ROOT));
    while (m.find()) words.add(synonyms.getOrDefault(m.group(), m.group()));
    return String.join(" ", words);
  }

  private Set<String> tokens(String text) {
    Set<String> out = new HashSet<>();
    for (String w : normalize(text).split(" "))
      if (w.length() > 1 && !stopwords.contains(w)) out.add(w);
    return out;
  }

  private double blend(String a, String b) {
    if (a.isEmpty() || b.isEmpty()) return 0;
    Set<String> ta = tokens(a), tb = tokens(b);
    double fuzzy =
        .65 * jaccard(ta, tb)
            + .35
                * sequenceRatio(
                    a.toLowerCase(Locale.ROOT).trim(), b.toLowerCase(Locale.ROOT).trim());
    return .4 * cosine(a, b) + .3 * fuzzy + .3 * Math.max(jaccard(ta, tb), containment(ta, tb));
  }

  private Map<String, Integer> terms(String text) {
    List<String> words = new ArrayList<>();
    for (String word : normalize(text).split(" "))
      if (!word.isEmpty() && !stopwords.contains(word)) words.add(word);
    Map<String, Integer> counts = new HashMap<>();
    for (int i = 0; i < words.size(); i++) {
      counts.merge(words.get(i), 1, Integer::sum);
      if (i + 1 < words.size())
        counts.merge(words.get(i) + " " + words.get(i + 1), 1, Integer::sum);
    }
    return counts;
  }

  private double cosine(String a, String b) {
    Map<String, Integer> x = terms(a), y = terms(b);
    if (x.isEmpty() || y.isEmpty()) return 0;
    Set<String> vocabulary = new HashSet<>(x.keySet());
    vocabulary.addAll(y.keySet());
    double dot = 0, nx = 0, ny = 0;
    for (String t : vocabulary) {
      double idf = Math.log(3. / (1 + (x.containsKey(t) ? 1 : 0) + (y.containsKey(t) ? 1 : 0))) + 1;
      double vx = x.getOrDefault(t, 0) * idf, vy = y.getOrDefault(t, 0) * idf;
      dot += vx * vy;
      nx += vx * vx;
      ny += vy * vy;
    }
    return dot / Math.sqrt(nx * ny);
  }

  /** Ratcliff/Obershelp matching blocks with Python SequenceMatcher's autojunk rule. */
  private static double sequenceRatio(String a, String b) {
    if (a.isEmpty() && b.isEmpty()) return 1;
    Map<Character, List<Integer>> positions = new HashMap<>();
    for (int j = 0; j < b.length(); j++)
      positions.computeIfAbsent(b.charAt(j), k -> new ArrayList<>()).add(j);
    if (b.length() >= 200) {
      int limit = b.length() / 100 + 1;
      positions.entrySet().removeIf(e -> e.getValue().size() > limit);
    }
    Deque<int[]> queue = new ArrayDeque<>();
    queue.push(new int[] {0, a.length(), 0, b.length()});
    int total = 0;
    while (!queue.isEmpty()) {
      int[] q = queue.pop();
      int ai = q[0], bj = q[2], best = 0;
      Map<Integer, Integer> prev = Map.of();
      for (int i = q[0]; i < q[1]; i++) {
        Map<Integer, Integer> now = new HashMap<>();
        for (int j : positions.getOrDefault(a.charAt(i), List.of())) {
          if (j < q[2]) continue;
          if (j >= q[3]) break;
          int k = prev.getOrDefault(j - 1, 0) + 1;
          now.put(j, k);
          if (k > best) {
            ai = i - k + 1;
            bj = j - k + 1;
            best = k;
          }
        }
        prev = now;
      }
      while (ai > q[0] && bj > q[2] && a.charAt(ai - 1) == b.charAt(bj - 1)) {
        ai--;
        bj--;
        best++;
      }
      while (ai + best < q[1] && bj + best < q[3] && a.charAt(ai + best) == b.charAt(bj + best))
        best++;
      if (best > 0) {
        total += best;
        if (q[0] < ai && q[2] < bj) queue.push(new int[] {q[0], ai, q[2], bj});
        if (ai + best < q[1] && bj + best < q[3])
          queue.push(new int[] {ai + best, q[1], bj + best, q[3]});
      }
    }
    return 2. * total / (a.length() + b.length());
  }

  private String subtype(String text) {
    List<String> hits = new ArrayList<>();
    config
        .path("subtypes")
        .fields()
        .forEachRemaining(e -> {
          if (Pattern.compile(e.getValue().asText(), Pattern.CASE_INSENSITIVE).matcher(text).find())
            hits.add(e.getKey());
        });
    return hits.size() == 1 ? hits.get(0) : "";
  }

  private static String category(String value) {
    String t = value.toLowerCase(Locale.ROOT).trim();
    return switch (t) {
      case "electronics", "phone", "mobiles", "laptop", "laptops", "earbuds" -> "electronics";
      case "id cards", "id card", "idcard", "wallet" -> "id cards";
      case "books", "book" -> "books";
      case "accessories", "bottle", "water bottle", "bag", "watch", "glasses" -> "accessories";
      case "keys" -> "keys";
      case "other", "umbrella" -> "other";
      default -> "";
    };
  }

  private static double date(String a, String b) {
    try {
      long days =
          Math.abs(
              java.time.temporal.ChronoUnit.DAYS.between(
                  LocalDate.parse(a.substring(0, Math.min(10, a.length()))),
                  LocalDate.parse(b.substring(0, Math.min(10, b.length())))));
      return days == 0 ? 1 : days <= 1 ? .85 : days <= 3 ? .65 : days <= 7 ? .35 : 0;
    } catch (Exception e) {
      return a.isEmpty() || b.isEmpty() ? .5 : 0;
    }
  }

  private static String key(String s) {
    return String.join(" ", matchesList("[a-z0-9]+", s.toLowerCase(Locale.ROOT)));
  }

  private static Set<String> grams(String s) {
    String v = String.join(" ", matchesList("\\w+", s.toLowerCase(Locale.ROOT)));
    Set<String> out = new HashSet<>();
    for (int i = 0; i < v.length() - 2; i++) out.add(v.substring(i, i + 3));
    return out;
  }

  private static List<String> matchesList(String pattern, String text) {
    List<String> out = new ArrayList<>();
    Matcher m = Pattern.compile(pattern).matcher(text);
    while (m.find()) out.add(m.group());
    return out;
  }

  private static Set<String> matches(String pattern, String text) {
    return new HashSet<>(matchesList(pattern, text));
  }

  private static double jaccard(Set<String> a, Set<String> b) {
    if (a.isEmpty() || b.isEmpty()) return 0;
    var i = new HashSet<>(a);
    i.retainAll(b);
    var u = new HashSet<>(a);
    u.addAll(b);
    return (double) i.size() / u.size();
  }

  private static double containment(Set<String> a, Set<String> b) {
    if (a.isEmpty() || b.isEmpty()) return 0;
    var i = new HashSet<>(a);
    i.retainAll(b);
    return (double) i.size() / Math.min(a.size(), b.size());
  }

  private static String text(Map<String, Object> r) {
    return v(r, "title") + " " + v(r, "description");
  }

  private static String v(Map<String, Object> r, String k) {
    return ItemReport.value(r, k);
  }

  private static double present(Map<String, Object> a, Map<String, Object> b, String k) {
    return !v(a, k).isEmpty() && !v(b, k).isEmpty() ? 1 : 0;
  }

  private static void add(List<Double> out, double... values) {
    for (double v : values) out.add(v);
  }

  private static Set<String> set(JsonNode n) {
    Set<String> out = new LinkedHashSet<>();
    n.forEach(x -> out.add(x.asText()));
    return out;
  }

  private static Map<String, String> map(JsonNode n) {
    Map<String, String> out = new HashMap<>();
    n.fields().forEachRemaining(e -> out.put(e.getKey(), e.getValue().asText()));
    return out;
  }
}
