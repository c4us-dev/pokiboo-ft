package io.c4us.masterbackend.saas.security;

import io.c4us.masterbackend.exception.UnauthorizedException;
import io.c4us.masterbackend.saas.domain.RoleCompte;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

/** Identité extraite du JWT de la requête courante. */
public record Session(UUID compteId, RoleCompte role, UUID organisationId) {

    public static Session de(Jwt jwt) {
        String org = jwt.getClaimAsString(JwtService.CLAIM_ORG);
        return new Session(UUID.fromString(jwt.getSubject()),
                RoleCompte.valueOf(jwt.getClaimAsString(JwtService.CLAIM_ROLE)),
                org == null ? null : UUID.fromString(org));
    }

    /** Organisation du compte ; refuse si le compte n'appartient à aucune organisation. */
    public UUID org() {
        if (organisationId == null) throw new UnauthorizedException("Aucune organisation associée à ce compte.");
        return organisationId;
    }
}
