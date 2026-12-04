package io.c4us.masterbackend.saas.security;

import io.c4us.masterbackend.saas.domain.Compte;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

@Service
public class JwtService {

    public static final String CLAIM_ROLE = "role";
    public static final String CLAIM_ORG = "org";

    private final JwtEncoder encoder;
    private final Duration duree;

    public JwtService(JwtEncoder encoder, @Value("${app.jwt.duree-heures:8}") long heures) {
        this.encoder = encoder;
        this.duree = Duration.ofHours(heures);
    }

    public String emettre(Compte compte) {
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer("c4us-saas")
                .subject(compte.getId().toString())
                .issuedAt(now)
                .expiresAt(now.plus(duree))
                .claim(CLAIM_ROLE, compte.getRole().name());
        if (compte.getOrganisation() != null) {
            claims.claim(CLAIM_ORG, compte.getOrganisation().getId().toString());
        }
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }
}
