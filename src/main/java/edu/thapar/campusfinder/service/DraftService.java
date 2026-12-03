package edu.thapar.campusfinder.service;

import edu.thapar.campusfinder.model.ReportDraft;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Only server-created files are read; an allowlist limits deserialization. */
public final class DraftService {
  private final Path directory;

  public DraftService(Path directory) throws IOException {
    this.directory = directory;
    Files.createDirectories(directory);
  }

  private Path path(String userId) {
    if (!userId.matches("[a-zA-Z0-9-]+")) throw new IllegalArgumentException("Invalid user ID");
    return directory.resolve(userId + ".ser");
  }

  public void save(String userId, ReportDraft draft) throws IOException {
    Path temporary = Files.createTempFile(directory, "draft-", ".tmp");
    try {
      try (ObjectOutputStream out = new ObjectOutputStream(Files.newOutputStream(temporary))) {
        out.writeObject(draft);
      }
      Files.move(temporary, path(userId), StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(temporary);
    }
  }

  public ReportDraft restore(String userId) throws IOException, ClassNotFoundException {
    if (!Files.exists(path(userId))) return new ReportDraft();
    try (ObjectInputStream in = new ObjectInputStream(Files.newInputStream(path(userId)))) {
      in.setObjectInputFilter(info -> {
        if (info.depth() > 10
            || info.references() > 500
            || info.streamBytes() > 65536
            || info.arrayLength() > 100) return ObjectInputFilter.Status.REJECTED;
        Class<?> c = info.serialClass();
        if (c == null) return ObjectInputFilter.Status.UNDECIDED;
        if (c == ReportDraft.class
            || c == HashMap.class
            || c == String.class
            || c == java.util.Map.Entry[].class) return ObjectInputFilter.Status.ALLOWED;
        return ObjectInputFilter.Status.REJECTED;
      });
      return (ReportDraft) in.readObject();
    }
  }
}
