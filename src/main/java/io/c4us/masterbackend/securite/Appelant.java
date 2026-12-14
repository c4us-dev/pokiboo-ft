package io.c4us.masterbackend.securite;

import io.c4us.masterbackend.exception.ForbiddenException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;

/**
 * Qui fait la requête, d'après le jeton de connexion vérifié par {@link FiltreJeton}.
 * Vide pendant la transition pour les anciennes applications qui n'envoient pas encore de jeton.
 */
public final class Appelant {

    private Appelant() {}

    static void definir(String userId) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(userId, null, List.of()));
    }

    public static Optional<String> id() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a instanceof UsernamePasswordAuthenticationToken && a.getPrincipal() instanceof String id) {
            return Optional.of(id);
        }
        return Optional.empty();
    }

    /**
     * Identité à retenir pour une action (qui annule, qui paie…) : celle du jeton s'il y en a un ;
     * une autre identité envoyée dans la requête est refusée. Sans jeton (anciennes applications) :
     * celle envoyée.
     */
    public static String acteur(String fourni) {
        Optional<String> moi = id();
        if (moi.isEmpty()) return fourni;
        if (fourni != null && !fourni.isBlank() && !fourni.equals(moi.get())) {
            throw new ForbiddenException("Action impossible au nom d'un autre utilisateur.");
        }
        return moi.get();
    }

    /** Ressource personnelle (code QR, photo, PIN…) : seulement la personne elle-même. */
    public static void exigerSoiMeme(String userId) {
        id().ifPresent(moi -> {
            if (!moi.equals(userId)) throw new ForbiddenException("Accès réservé à la personne concernée.");
        });
    }
}
