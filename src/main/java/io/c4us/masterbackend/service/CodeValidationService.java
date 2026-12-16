package io.c4us.masterbackend.service;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.c4us.masterbackend.constant.Fonctionnalite;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.repo.UserStructureRepo;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;

/**
 * Code QR de validation des utilisateurs qui ont le droit « Encaisser ».
 *
 * <p>Le vendeur sans ce droit fait passer sa commande à « réglée » en scannant le QR du caissier,
 * même sans connexion : le téléphone garde les empreintes bcrypt des codes de la boutique
 * ({@link #validateurs}) et vérifie le secret lu. Le serveur revérifie à la synchronisation.
 *
 * <p>Contenu du QR : {@code PKB1:<userId>:<secret>}.
 */
@Service
@RequiredArgsConstructor
public class CodeValidationService {

    public static final String PREFIXE = "PKB1";

    private static final SecureRandom HASARD = new SecureRandom();

    private final AppUserRepo utilisateurs;
    private final UserStructureRepo rattachements;
    private final ProfilService profils;
    private final ProfilParBusiness parBusiness;
    private final PasswordEncoder encodeur;

    /** Validateur connu du téléphone : empreinte du secret, jamais le secret. */
    public record Validateur(String userId, String userName, String empreinte) {}

    /** Résultat de la vérification d'un code scanné. */
    public record Verification(AppUser caissier, boolean valide) {}

    /** Code QR de l'utilisateur, créé au premier appel. */
    @Transactional
    public String code(String userId) {
        AppUser u = utilisateur(userId);
        exigerEncaisser(u);
        if (u.getCodeValidation() == null) nouveauSecret(u);
        return PREFIXE + ":" + u.getId() + ":" + u.getCodeValidation();
    }

    /** Nouveau code : l'ancien (badge perdu) ne valide plus rien. */
    @Transactional
    public String regenerer(String userId) {
        AppUser u = utilisateur(userId);
        exigerEncaisser(u);
        nouveauSecret(u);
        return code(userId);
    }

    /** Caissiers de la boutique (droit Encaisser, compte actif), avec l'empreinte de leur code. */
    @Transactional
    public List<Validateur> validateurs(String structureId) {
        return parBusiness.equipe(structureId).values().stream()
                .filter(l -> l.enVigueur() && parBusiness.fonctionnalites(l).contains(Fonctionnalite.CAISSE.name()))
                .map(io.c4us.masterbackend.domain.UserStructure::getUser)
                .filter(u -> !Boolean.TRUE.equals(u.getDeleted()) && !Boolean.FALSE.equals(u.getActive()))
                .distinct()
                .map(u -> {
                    if (u.getCodeValidationHash() == null) nouveauSecret(u);
                    return new Validateur(u.getId(), u.getUserName(), u.getCodeValidationHash());
                })
                .toList();
    }

    /**
     * Vérifie un code scanné pour une commande de la boutique {@code structureId}.
     * Vide si le code ne désigne aucun utilisateur ; sinon le caissier et la validité
     * (secret actuel, droit Encaisser, membre de la boutique).
     */
    @Transactional(readOnly = true)
    public Optional<Verification> verifier(String code, String structureId) {
        String[] parts = code == null ? new String[0] : code.trim().split(":", 3);
        if (parts.length != 3 || !PREFIXE.equals(parts[0])) return Optional.empty();
        return utilisateurs.findById(parts[1]).map(u -> {
            boolean secret = u.getCodeValidation() != null && u.getCodeValidation().equals(parts[2]);
            // membre en vigueur de la boutique, avec le droit Encaisser dans cette boutique
            boolean membre = structureId != null && parBusiness.lienEnVigueur(u.getId(), structureId).isPresent();
            boolean actif = !Boolean.TRUE.equals(u.getDeleted()) && !Boolean.FALSE.equals(u.getActive());
            return new Verification(u, secret && membre && actif && parBusiness.peut(u.getId(), structureId, Fonctionnalite.CAISSE));
        });
    }

    /** Peut encaisser dans au moins un de ses business (le code QR est le même partout). */
    public boolean peutEncaisser(AppUser u) {
        if (parBusiness.sansBusiness(u.getId())) {
            return profils.droitsDe(u.getUserProfile()).fonctionnalites().contains(Fonctionnalite.CAISSE.name());
        }
        return rattachements.findByUser_Id(u.getId()).stream()
                .anyMatch(l -> l.enVigueur() && parBusiness.fonctionnalites(l).contains(Fonctionnalite.CAISSE.name()));
    }

    private void exigerEncaisser(AppUser u) {
        if (!peutEncaisser(u))
            throw new IllegalArgumentException("Le code QR est réservé aux profils qui peuvent encaisser.");
    }

    private void nouveauSecret(AppUser u) {
        byte[] b = new byte[18];
        HASARD.nextBytes(b);
        String secret = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        u.setCodeValidation(secret);
        u.setCodeValidationHash(encodeur.encode(secret));
        utilisateurs.save(u);
    }

    private AppUser utilisateur(String id) {
        return utilisateurs.findById(id).orElseThrow(() -> new EntityNotFoundException("Utilisateur introuvable"));
    }
}
