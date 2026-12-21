package com.bookmydoc.exception;

public class BookingConflictException extends RuntimeException {

    public BookingConflictException(String message, Throwable cause) {
        super(message, cause);
    }
}
