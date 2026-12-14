package io.c4us.masterbackend.exception;

/** Action refusée à la personne connectée (403). */
public class ForbiddenException extends RuntimeException {
    public ForbiddenException(String message) {
        super(message);
    }
}
