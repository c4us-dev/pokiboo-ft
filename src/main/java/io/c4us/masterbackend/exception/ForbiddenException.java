package io.c4us.masterbackend.exception;

/** Action refusée (403). Le code permet aux applications d'afficher le bon message (offre, abonnement…). */
public class ForbiddenException extends RuntimeException {
    private final String code;

    public ForbiddenException(String message) {
        this("FORBIDDEN", message);
    }

    public ForbiddenException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
