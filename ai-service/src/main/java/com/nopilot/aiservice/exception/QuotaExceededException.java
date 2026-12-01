package com.nopilot.aiservice.exception;

/** A per-user (or global) daily limit was reached. Mapped to HTTP 429. */
public class QuotaExceededException extends RuntimeException {
    public QuotaExceededException(String message) {
        super(message);
    }
}
