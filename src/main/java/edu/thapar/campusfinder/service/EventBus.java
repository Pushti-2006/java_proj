package edu.thapar.campusfinder.service;

import java.util.*;

/** Java event handling: subscribers respond to domain events after an action succeeds. */
public final class EventBus {
  public record ProjectEvent(String userId, String type, String detail) {}

  @FunctionalInterface
  public interface EventListener {
    void onEvent(ProjectEvent event) throws Exception;
  }

  private final List<EventListener> listeners = new ArrayList<>();

  public void subscribe(EventListener listener) {
    listeners.add(listener);
  }

  public void publish(ProjectEvent event) throws Exception {
    for (EventListener listener : listeners) listener.onEvent(event);
  }
}
