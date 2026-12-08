package org.dempsay.codereview.support;

import org.dempsay.utils.exceptional.api.ExceptionalListener;
import org.dempsay.utils.exceptional.api.ExceptionalResponse;

/**
 * Captures the first exceptional failure message for display at the CLI boundary.
 * See exceptional/WhyBeExceptional.md — failures stay explicit until the command edge.
 * @since 1.0.0
 * @author Shawn Dempsay {@literal <shawn@dempsay.org>}
 */
public final class FailureCapture {

  private String message;

  /**
   * Returns an exceptional listener that captures the first error message.
   * 
   * @return the result
   * @since 1.0.0
 */
  public ExceptionalListener listener() {
    // Keep the first failure (the root cause); later failures are usually knock-on effects.
    return error -> {
      if (message == null) {
        message = describe(error);
      }
    };
  }

  /**
   * Builds a human-readable description of an error: its type, message, and cause.
   *
   * @param error the error
   * @return the description, never blank
   * @since 1.0.0
   */
  public static String describe(final Throwable error) {
    if (error == null) {
      return "Unknown error";
    }
    final StringBuilder text = new StringBuilder();
    final String detail = error.getMessage();
    // CodeReviewException is our own CLI-boundary wrapper; its message already carries the details.
    if (!(error instanceof CodeReviewException)) {
      text.append(error.getClass().getSimpleName());
      if (detail != null && !detail.isBlank()) {
        text.append(": ");
      }
    }
    if (detail != null && !detail.isBlank()) {
      text.append(detail);
    } else if (text.length() == 0) {
      text.append(error.getClass().getSimpleName());
    }
    final Throwable cause = error.getCause();
    final boolean causeAlreadyShown = cause != null && cause.getMessage() != null
        && detail != null && detail.contains(cause.getMessage());
    if (cause != null && cause != error && !causeAlreadyShown) {
      text.append(" (caused by ").append(cause.getClass().getSimpleName());
      final String causeDetail = cause.getMessage();
      if (causeDetail != null && !causeDetail.isBlank()) {
        text.append(": ").append(causeDetail);
      }
      text.append(')');
    }
    return text.toString();
  }

  /**
   * Throws {@link CodeReviewException} when the response indicates failure.
   * 
   * @param response the response
   * @since 1.0.0
 */
  public void failIfError(final ExceptionalResponse<?> response) {
    if (response.wasError()) {
      throw new CodeReviewException(message != null ? message : "Operation failed (no error details were captured)");
    }
  }
}
