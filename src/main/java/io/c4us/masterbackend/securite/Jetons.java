package io.c4us.masterbackend.securite;

import io.c4us.masterbackend.domain.AppUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Jetons de connexion de l'application Pokiboo (web et mobile), distincts de ceux de l'espace SaaS
 * (émetteur différent). Durée longue : le téléphone travaille souvent hors connexion ; il renouvelle
 * son jeton dès qu'il retrouve le réseau.
 */
@Service
public class Jetons {

    public static final String EMETTEUR = "pokiboo";
    public static final String CLAIM_VERSION = "v";

    private final JwtEncoder encodeur;
    private final JwtDecoder decodeur;
    private final Duration duree;

    public Jetons(JwtEncoder encodeur, JwtDecoder decodeur, @Value("${app.pokiboo.jeton-jours:60}") long jours) {
        this.encodeur = encodeur;
        this.decodeur = decodeur;
        this.duree = Duration.ofDays(jours);
    }

    public String emettre(AppUser user) {
        Instant maintenant = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(EMETTEUR)
                .subject(user.getId())
                .issuedAt(maintenant)
                .expiresAt(maintenant.plus(duree))
                .claim(CLAIM_VERSION, version(user))
                .build();
        return encodeur.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    public static int version(AppUser u) {
        return u.getVersionJetons() == null ? 0 : u.getVersionJetons();
    }

    /** Jeton valide (signature, date d'expiration, émetteur Pokiboo) ; sinon {@link JwtException}. */
    public Jwt lire(String jeton) {
        Jwt jwt = decodeur.decode(jeton);
        if (!EMETTEUR.equals(jwt.getClaimAsString("iss"))) {
            throw new JwtException("Jeton d'un autre service");
        }
        return jwt;
    }
}
