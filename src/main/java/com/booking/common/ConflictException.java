package com.booking.common;

/** The request is valid but clashes with the current state (seat taken, hall busy, already cancelled...). */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
