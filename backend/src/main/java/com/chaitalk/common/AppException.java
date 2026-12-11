package com.chaitalk.common;

/** Throw this from services; GlobalExceptionHandler turns it into the standard error body. */
public class AppException extends RuntimeException {
    private final ErrorCode code;

    public AppException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public ErrorCode code() {
        return code;
    }
}
