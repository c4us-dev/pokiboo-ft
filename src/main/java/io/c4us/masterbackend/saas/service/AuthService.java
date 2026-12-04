package io.c4us.masterbackend.saas.service;

import io.c4us.masterbackend.exception.ConflictException;
import io.c4us.masterbackend.exception.UnauthorizedException;
import io.c4us.masterbackend.saas.domain.Compte;
import io.c4us.masterbackend.saas.domain.Organisation;
import io.c4us.masterbackend.saas.domain.RoleCompte;
import io.c4us.masterbackend.saas.dto.AuthDtos.ConnexionRequest;
import io.c4us.masterbackend.saas.dto.AuthDtos.InscriptionOrganisationRequest;
import io.c4us.masterbackend.saas.dto.AuthDtos.SessionResponse;
import io.c4us.masterbackend.saas.repo.CompteRepo;
import io.c4us.masterbackend.saas.repo.OrganisationRepo;
import io.c4us.masterbackend.saas.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.ThreadLocalRandom;

@Service
public class AuthService {

    private final CompteRepo compteRepo;
    private final OrganisationRepo orgRepo;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final SaasMapper mapper;
    /** Hash factice : une connexion avec un email inconnu coûte autant qu'avec un email connu. */
    private final String hashFactice;

    public AuthService(CompteRepo compteRepo, OrganisationRepo orgRepo, PasswordEncoder encoder,
                       JwtService jwt, SaasMapper mapper) {
        this.compteRepo = compteRepo;
        this.orgRepo = orgRepo;
        this.encoder = encoder;
        this.jwt = jwt;
        this.mapper = mapper;
        this.hashFactice = encoder.encode("factice-" + System.nanoTime());
    }

    /** Création d'une organisation et de son premier administrateur. */
    @Transactional
    public SessionResponse inscrire(InscriptionOrganisationRequest req) {
        String email = req.email().trim().toLowerCase();
        if (compteRepo.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("Un compte existe déjà avec cet email.");
        }

        String slug;
        if (req.slug() != null && !req.slug().isBlank()) {
            slug = req.slug();
            if (orgRepo.existsBySlug(slug)) throw new ConflictException("Cet identifiant d'organisation est déjà pris.");
        } else {
            slug = slugLibre(Slugs.depuis(req.nomOrganisation()));
        }

        Organisation org = new Organisation();
        org.setNom(req.nomOrganisation().trim());
        org.setSlug(slug);
        org.setEmailContact(email);
        orgRepo.save(org);

        Compte c = new Compte();
        c.setEmail(email);
        c.setNom(req.nom().trim());
        c.setMotDePasseHash(encoder.encode(req.motDePasse()));
        c.setRole(RoleCompte.ORG_ADMIN);
        c.setOrganisation(org);
        compteRepo.save(c);

        return session(c);
    }

    @Transactional(readOnly = true)
    public SessionResponse connecter(ConnexionRequest req) {
        Compte c = compteRepo.findByEmailIgnoreCase(req.email().trim()).orElse(null);
        boolean ok = encoder.matches(req.motDePasse(), c != null ? c.getMotDePasseHash() : hashFactice);
        if (c == null || !ok || !c.isActif()) throw new UnauthorizedException("Email ou mot de passe incorrect.");
        return session(c);
    }

    private SessionResponse session(Compte c) {
        Organisation o = c.getOrganisation();
        return new SessionResponse(jwt.emettre(c), c.getId(), c.getNom(), c.getEmail(), c.getRole(),
                o == null ? null : mapper.organisation(o));
    }

    private String slugLibre(String base) {
        String slug = base;
        while (orgRepo.existsBySlug(slug)) {
            slug = base + "-" + ThreadLocalRandom.current().nextInt(100, 10000);
        }
        return slug;
    }
}
