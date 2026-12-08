package com.interviewtraining;

public abstract class SmisException extends RuntimeException {
    protected SmisException(String message) {
        super(message);
    }

    protected SmisException(String message, Throwable cause) {
        super(message, cause);
    }
}
