package edu.thapar.campusfinder.service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class CsvExportService {
  public byte[] export(List<Map<String, Object>> reports) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (BufferedWriter writer =
        new BufferedWriter(new OutputStreamWriter(bytes, StandardCharsets.UTF_8))) {
      writer.write("Type,Title,Category,Location,Date,Status\r\n");
      for (var row : reports) {
        List<String> cells = new ArrayList<>();
        for (String key : List.of("type", "title", "category", "location", "item_date", "status"))
          cells.add(escape(Objects.toString(row.get(key), "")));
        writer.write(String.join(",", cells));
        writer.write("\r\n");
      }
    }
    return bytes.toByteArray();
  }

  private String escape(String text) {
    if (text.stripLeading().matches("^[=+@\\-].*")) text = "'" + text;
    return "\"" + text.replace("\"", "\"\"") + "\"";
  }
}
