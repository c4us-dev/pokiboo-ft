package io.c4us.masterbackend.saas.service;

import io.c4us.masterbackend.saas.domain.Compte;
import io.c4us.masterbackend.saas.domain.RoleCompte;
import io.c4us.masterbackend.saas.repo.CompteRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Crée le compte super-admin au démarrage à partir de SUPERADMIN_EMAIL / SUPERADMIN_PASSWORD. */
@Component
public class SaasBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SaasBootstrap.class);

    private final CompteRepo comptes;
    private final PasswordEncoder encoder;
    private final PlateformeService plateforme;
    private final String email;
    private final String motDePasse;

    public SaasBootstrap(CompteRepo comptes, PasswordEncoder encoder, PlateformeService plateforme,
                         @Value("${app.superadmin.email:}") String email,
                         @Value("${app.superadmin.password:}") String motDePasse) {
        this.comptes = comptes;
        this.encoder = encoder;
        this.plateforme = plateforme;
        this.email = email;
        this.motDePasse = motDePasse;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        plateforme.parametres();
        if (email.isBlank() || motDePasse.isBlank()) {
            if (!comptes.existsByRole(RoleCompte.SUPER_ADMIN)) {
                log.warn("Aucun super-admin SaaS : définir SUPERADMIN_EMAIL et SUPERADMIN_PASSWORD.");
            }
            return;
        }
        if (motDePasse.length() < 12) {
            log.error("SUPERADMIN_PASSWORD trop court (12 caractères minimum) : super-admin non créé.");
            return;
        }
        if (comptes.existsByEmailIgnoreCase(email)) return;
        Compte c = new Compte();
        c.setEmail(email.trim().toLowerCase());
        c.setNom("Super admin");
        c.setMotDePasseHash(encoder.encode(motDePasse));
        c.setRole(RoleCompte.SUPER_ADMIN);
        comptes.save(c);
        log.info("Compte super-admin SaaS créé : {}", c.getEmail());
    }
}
