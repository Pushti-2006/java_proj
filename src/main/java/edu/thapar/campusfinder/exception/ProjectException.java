package edu.thapar.campusfinder.exception;

public final class ProjectException extends RuntimeException {
  private final int status;

  public ProjectException(int status, String message) {
    super(message);
    this.status = status;
  }

  public int getStatus() {
    return status;
  }
}
