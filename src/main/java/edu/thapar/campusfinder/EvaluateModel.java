package edu.thapar.campusfinder;

import edu.thapar.campusfinder.service.MlMatchingService;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Re-evaluate the bundled fitted model on the original numeric test partition using Java. */
public final class EvaluateModel {
  public static void main(String[] args) throws Exception {
    Path input = Path.of(args.length == 0 ? "research/lost_found_training_features.csv" : args[0]);
    MlMatchingService model = new MlMatchingService();
    int tp = 0, tn = 0, fp = 0, fn = 0;
    try (var reader = Files.newBufferedReader(input, StandardCharsets.UTF_8)) {
      String[] header = reader.readLine().replace("\uFEFF", "").split(",", -1);
      Map<String, Integer> columns = new HashMap<>();
      for (int i = 0; i < header.length; i++) columns.put(header[i], i);
      for (String name : model.featureNames())
        if (!columns.containsKey(name))
          throw new IllegalArgumentException("Missing feature " + name);
      String line;
      while ((line = reader.readLine()) != null) {
        String[] row = line.split(",", -1);
        if (!row[columns.get("split")].equals("test")) continue;
        double[] features = new double[50];
        for (int i = 0; i < 50; i++)
          features[i] = Double.parseDouble(row[columns.get(model.featureNames().get(i))]);
        boolean actual = Double.parseDouble(row[columns.get("is_match")]) == 1,
            predicted = model.scoreFeatures(features) >= model.threshold();
        if (actual && predicted) tp++;
        else if (actual) fn++;
        else if (predicted) fp++;
        else tn++;
      }
    }
    int total = tp + tn + fp + fn;
    double accuracy = (tp + tn) / (double) total,
        precision = tp / (double) (tp + fp),
        recall = tp / (double) (tp + fn),
        f1 = 2. * tp / (2. * tp + fp + fn);
    System.out.printf(
        Locale.ROOT,
        "Java inference on original synthetic test partition%nPairs: %d%nTN=%d FP=%d FN=%d"
            + " TP=%d%nAccuracy: %.2f%%%nPrecision: %.2f%%%nRecall: %.2f%%%nF1: %.2f%%%n",
        total,
        tn,
        fp,
        fn,
        tp,
        100 * accuracy,
        100 * precision,
        100 * recall,
        100 * f1);
  }
}
