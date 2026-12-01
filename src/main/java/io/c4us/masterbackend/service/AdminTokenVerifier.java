package io.c4us.masterbackend.service;

import io.c4us.masterbackend.exception.UnauthorizedException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
public class AdminTokenVerifier {

    private final byte[] adminToken;

    public AdminTokenVerifier(@Value("${app.admin-token:}") String token) {
        this.adminToken = token.getBytes(StandardCharsets.UTF_8);
    }

    /** Comparaison à temps constant, refus si aucun jeton n'est configuré. */
    public void verifier(String token) {
        if (adminToken.length == 0 || token == null
                || !MessageDigest.isEqual(adminToken, token.getBytes(StandardCharsets.UTF_8))) {
            throw new UnauthorizedException("Accès refusé.");
        }
    }
}