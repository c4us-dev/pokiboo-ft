package io.c4us.masterbackend.ressource;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import io.c4us.masterbackend.DTOs.AppUserDTO;
import io.c4us.masterbackend.constant.Fonctionnalite;
import io.c4us.masterbackend.DTOs.LoginRequest;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.UserStructure;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.service.AppUserService;
import lombok.RequiredArgsConstructor;

@lombok.extern.slf4j.Slf4j
@RestController
@RequestMapping("/user")
@RequiredArgsConstructor
public class AppUserRessource {

    private final AppUserService appUserService;
    private final PasswordEncoder passwordEncoder;
    private final io.c4us.masterbackend.config.EmailService emailService;
    private final AppUserRepo appUserRepo;
    private final io.c4us.masterbackend.service.ProfilService profilService;
    private final io.c4us.masterbackend.service.CodeValidationService codesValidation;
    private final io.c4us.masterbackend.securite.Jetons jetons;
    private final io.c4us.masterbackend.securite.Acces acces;
    private final io.c4us.masterbackend.service.ProfilParBusiness parBusiness;

    /** Après 5 codes PIN faux de suite, la connexion du compte est bloquée 5 minutes (10 000 codes possibles). */
    static final int ESSAIS_PIN = 5;
    static final java.time.Duration BLOCAGE_PIN = java.time.Duration.ofMinutes(5);

    private static boolean bloque(AppUser u) {
        return u.getPinBloqueJusqua() != null && u.getPinBloqueJusqua().isAfter(java.time.LocalDateTime.now());
    }

    /** Compte un code faux ; renvoie le nombre d'essais restants avant blocage (0 = vient d'être bloqué). */
    private int echecPin(AppUser u) {
        int n = (u.getPinEchecs() == null ? 0 : u.getPinEchecs()) + 1;
        if (n >= ESSAIS_PIN) {
            u.setPinEchecs(0);
            u.setPinBloqueJusqua(java.time.LocalDateTime.now().plus(BLOCAGE_PIN));
        } else {
            u.setPinEchecs(n);
        }
        appUserRepo.save(u);
        return n >= ESSAIS_PIN ? 0 : ESSAIS_PIN - n;
    }

    private void reussitePin(AppUser u) {
        if ((u.getPinEchecs() != null && u.getPinEchecs() > 0) || u.getPinBloqueJusqua() != null) {
            u.setPinEchecs(0);
            u.setPinBloqueJusqua(null);
            appUserRepo.save(u);
        }
    }

    private static ResponseEntity<String> tropDEssais(java.util.Collection<AppUser> comptes) {
        long minutes = comptes.stream().map(AppUser::getPinBloqueJusqua).filter(java.util.Objects::nonNull)
                .mapToLong(t -> java.time.Duration.between(java.time.LocalDateTime.now(), t).toMinutes() + 1)
                .min().orElse(BLOCAGE_PIN.toMinutes());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body("Trop d'essais. Réessayez dans " + minutes + " minute" + (minutes > 1 ? "s" : "") + ".");
    }

    /** Nouveau PIN : les jetons des autres appareils ne valent plus ; renvoie un jeton neuf pour celui-ci. */
    private String apresChangementPin(AppUser u) {
        u.setVersionJetons(io.c4us.masterbackend.securite.Jetons.version(u) + 1);
        u.setPinEchecs(0);
        u.setPinBloqueJusqua(null);
        appUserRepo.save(u);
        return jetons.emettre(u);
    }

    /** Code QR de validation de l'utilisateur (droit Encaisser), créé au premier appel. */
    @GetMapping("/{id}/code-validation")
    public ResponseEntity<java.util.Map<String, String>> codeValidation(@PathVariable String id) {
        io.c4us.masterbackend.securite.Appelant.exigerSoiMeme(id);
        return ResponseEntity.ok(java.util.Map.of("code", codesValidation.code(id)));
    }

    /** Nouveau code QR : l'ancien ne valide plus rien. */
    @PostMapping("/{id}/code-validation")
    public ResponseEntity<java.util.Map<String, String>> regenererCodeValidation(@PathVariable String id) {
        io.c4us.masterbackend.securite.Appelant.exigerSoiMeme(id);
        return ResponseEntity.ok(java.util.Map.of("code", codesValidation.regenerer(id)));
    }

    /** Caissiers de la boutique et empreintes de leur code, pour vérifier un QR hors connexion. */
    @GetMapping("/structure/{structureId}/validateurs")
    public ResponseEntity<List<io.c4us.masterbackend.service.CodeValidationService.Validateur>> validateurs(@PathVariable String structureId) {
        acces.membre(structureId);
        return ResponseEntity.ok(codesValidation.validateurs(structureId));
    }


    private static final Object CREATION = new Object();

    @PostMapping
    public ResponseEntity<?> createAppUser(
            @RequestBody AppUser user,
            @RequestParam(required = false) String codeStructure,
            @RequestParam(required = false, defaultValue = "COLLABORATEUR") String role) {
        // Ajout d'un membre à un business : droit Gérer l'équipe (sans business : inscription, publique)
        if (codeStructure != null && !codeStructure.isBlank()) {
            acces.fonctionnalite(codeStructure, Fonctionnalite.EQUIPE);
        }
        try {
            AppUserService.Ajout ajout;
            // Une création à la fois : deux envois rapprochés (double appui, réseau lent) créaient deux
            // comptes avec le même numéro. Le verrou couvre la vérification et l'enregistrement.
            synchronized (CREATION) {
                ajout = appUserService.creerOuRattacher(user, codeStructure, role);
            }
            AppUser createdUser = ajout.user();
            if (ajout.rattache()) {
                // Numéro déjà inscrit : le compte existant rejoint le business, avec son code PIN habituel
                Map<String, Object> corps = new HashMap<>();
                corps.put("id", createdUser.getId());
                corps.put("userName", createdUser.getUserName());
                corps.put("userPhone", createdUser.getUserPhone());
                corps.put("codeUser", createdUser.getCodeUser());
                corps.put("rattache", true);
                corps.put("message", "Ce numéro a déjà un compte Pokiboo : " + createdUser.getUserName()
                        + " rejoint votre business et se connecte avec son code PIN habituel.");
                return ResponseEntity.ok(corps);
            }
            return ResponseEntity.created(URI.create("/user/" + createdUser.getId()))
                    .body(createdUser);
        } catch (io.c4us.masterbackend.exception.QuotaExceededException e) {
            log.warn("Création d'utilisateur refusée : {}", e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("code", "QUOTA_EXCEEDED", "message", String.valueOf(e.getMessage())));
        } catch (Exception e) {
            log.warn("Création d'utilisateur refusée : {}", e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("message", String.valueOf(e.getMessage())));
        }
    }

    /**
     * Associer un utilisateur existant à une structure supplémentaire
     * (Multi-structure)
     */
    @PostMapping("/{userId}/associate")
    public ResponseEntity<Map<String, String>> associateToStructure(
            @PathVariable String userId,
            @RequestParam String codeStructure,
            @RequestParam(required = false, defaultValue = "COLLABORATEUR") String role) {
        acces.fonctionnalite(codeStructure, Fonctionnalite.EQUIPE);
        try {
            appUserService.associateUserToStructure(userId, codeStructure, role);
            return ResponseEntity
                    .ok(Map.of("message", "Utilisateur associé avec succès à la structure " + codeStructure));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/confirm")
    public ResponseEntity<String> confirmStructure(@RequestParam("token") String confirmationToken) {
        Optional<AppUser> userOpt = appUserService.findByConfirmationToken(confirmationToken);

        if (userOpt.isEmpty()) {
            URI redirectUri = URI.create("http://localhost:5173/confirmation-error");
            return ResponseEntity.status(HttpStatus.FOUND).location(redirectUri).build();
        }

        AppUser appUser = userOpt.get();
        appUser.setActive(true); // ✅ Mis à jour (setActive au lieu de setIsActive)
        appUser.setConfirmationToken(null);
        appUserService.updateAppUser(appUser);

        URI redirectUri = URI.create("http://localhost:5173/login?confirmed=true");
        return ResponseEntity.status(HttpStatus.FOUND).location(redirectUri).build();
    }

    @PostMapping("/resend-confirmation")
    public ResponseEntity<String> resendConfirmation(@RequestBody Map<String, String> request) {
        String email = request.get("email");
        boolean sent = emailService.resendConfirmationEmail(email);

        if (sent) {
            return ResponseEntity.ok("Un nouveau lien de confirmation a été envoyé à " + email);
        } else {
            return ResponseEntity.badRequest().body("Aucun compte trouvé pour cet e-mail ou déjà confirmé.");
        }
    }

    @PostMapping("/login")
    public ResponseEntity<?> loginUser(@RequestBody LoginRequest request) {
        String identifier = request.getIdentifier();
        String password = request.getPassword();

        List<AppUser> comptes = appUserRepo.parIdentifiant(identifier);
        List<AppUser> ouverts = comptes.stream().filter(u -> !bloque(u)).toList();
        if (!comptes.isEmpty() && ouverts.isEmpty()) return tropDEssais(comptes);

        // Si deux comptes partagent l'identifiant, on prend celui dont le PIN correspond (actif d'abord)
        AppUser user = AppUserRepo.premier(ouverts.stream()
                .filter(u -> password != null && u.getUserPassword() != null
                        && passwordEncoder.matches(password, u.getUserPassword()))
                .toList());

        if (user == null) {
            int restants = ouverts.stream().mapToInt(this::echecPin).min().orElse(ESSAIS_PIN);
            if (!ouverts.isEmpty() && restants == 0) return tropDEssais(ouverts);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(restants <= 2 && !ouverts.isEmpty()
                    ? "Identifiants incorrects. Encore " + restants + " essai" + (restants > 1 ? "s" : "") + " avant un blocage de 5 minutes."
                    : "Identifiants incorrects");
        }
        reussitePin(user);

        if (!Boolean.TRUE.equals(user.getActive())) { // ✅ Mis à jour (getActive au lieu de getIsActive)
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body("Veuillez confirmer votre compte avant de vous connecter.");
        }

        // Extraction des structures associées pour l'application mobile PB-M
        List<Map<String, Object>> structuresAssociees = user.getStructures().stream()
                .filter(UserStructure::enVigueur)
                .map(link -> {
                    Map<String, Object> sMap = new HashMap<>();
                    sMap.put("idStructure", link.getStructure().getIdStructure());
                    sMap.put("nomStructure", link.getStructure().getNomStructure());
                    sMap.put("codeStructure", link.getStructure().getCodeStructure());
                    sMap.put("roleInStructure", link.getRoleInStructure());
                    // Profil et fonctionnalités de la personne dans ce business (ils peuvent différer d'un business à l'autre)
                    sMap.put("monProfil", parBusiness.profil(link));
                    sMap.put("mesFonctionnalites", parBusiness.fonctionnalites(link));
                    sMap.put("monSalaire", parBusiness.salaire(link));
                    return sMap;
                }).collect(Collectors.toList());

        Map<String, Object> response = new HashMap<>();
        response.put("message", "Connexion réussie");
        response.put("id", user.getId());
        response.put("userName", user.getUserName());
        response.put("userPhone", user.getUserPhone());
        response.put("userProfile", user.getUserProfile());
        response.put("userPhoto", user.getUserPhoto());
        // Fonctionnalités ouvertes par le profil : le web et le mobile n'affichent que celles-ci
        response.put("fonctionnalites", profilService.droitsDe(user.getUserProfile()).fonctionnalites());
        response.put("userEmail", user.getUserEmail());
        response.put("isFirstLogin", user.getFirstLogin()); // ✅ Mis à jour (getFirstLogin au lieu de getIsFirstLogin)
        response.put("structures", structuresAssociees);
        // Jeton de connexion : à renvoyer dans l'en-tête Authorization de chaque requête
        response.put("token", jetons.emettre(user));

        return ResponseEntity.ok(response);
    }

    // Dans StructureRessource.java
   @GetMapping("/users/{codeStructure}")
public ResponseEntity<List<AppUserDTO>> getUsersByStructure(@PathVariable String codeStructure) {
    acces.fonctionnalite(codeStructure, Fonctionnalite.EQUIPE);
    return ResponseEntity.ok(appUserService.getAllUsersByStructure(codeStructure));
}

    /**
     * Modifier une personne. {@code business} : le business depuis lequel on la gère (profil et salaire n'y
     * changent que là) ; absent (anciennes applications) : tous les business partagés où l'appelant gère l'équipe.
     * Nom et téléphone appartiennent au compte : un gérant ne les change que si la personne n'est que chez lui.
     */
    @PutMapping("/update/{id}")
    public ResponseEntity<?> updateAppUser(@PathVariable String id, @RequestParam(required = false) String business,
                                           @RequestBody AppUser user) {
        boolean soiMeme = io.c4us.masterbackend.securite.Appelant.id().filter(id::equals).isPresent();
        java.util.Set<String> dans;
        if (soiMeme) {
            // Sur son propre compte : nom et téléphone seulement, pas son profil ni son salaire
            user.setUserProfile(null);
            user.setSalaireBase(null);
            dans = java.util.Set.of();
        } else {
            dans = cibles(id, business);
        }
        try {
            AppUser maj = appUserService.updateUser(id, user, dans, soiMeme || !acces.aussiAilleurs(id));
            return ResponseEntity.ok(appUserService.convertToDTO(maj));
        } catch (RuntimeException e) {
            if (e instanceof io.c4us.masterbackend.exception.ForbiddenException) throw e;
            return ResponseEntity.badRequest().body(Map.of("message", String.valueOf(e.getMessage())));
        }
    }

    /** Désactiver dans un business (ou, sans {@code business}, dans ceux que l'appelant gère). */
    @PatchMapping("/disable/{id}")
    public ResponseEntity<Void> disableAppUser(@PathVariable String id, @RequestParam(required = false) String business) {
        appUserService.activerDans(id, cibles(id, business), false);
        return ResponseEntity.noContent().build();
    }

    /** Retirer d'un business ; le compte n'est supprimé que s'il ne lui reste aucun business. */
    @DeleteMapping("/delete/{id}")
    public ResponseEntity<Void> deleteAppUser(@PathVariable String id, @RequestParam(required = false) String business) {
        appUserService.retirerDe(id, cibles(id, business));
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/enable/{id}")
    public ResponseEntity<Void> enableAppUser(@PathVariable String id, @RequestParam(required = false) String business) {
        appUserService.activerDans(id, cibles(id, business), true);
        return ResponseEntity.noContent().build();
    }

    /** Business où l'appelant gère cette personne : celui demandé, ou tous ceux qu'il peut gérer. */
    private java.util.Set<String> cibles(String id, String business) {
        if (business != null && !business.isBlank()) {
            acces.gererMembre(id, business);
            return parBusiness.idBusiness(business).map(java.util.Set::of)
                    .orElseThrow(() -> new io.c4us.masterbackend.exception.ForbiddenException("Business introuvable."));
        }
        java.util.Set<String> dans = acces.businessOuGerer(id);
        if (dans.isEmpty() && io.c4us.masterbackend.securite.Appelant.id().isPresent()) {
            acces.gererMembre(id); // message précis (hors business, propriétaire, droit manquant)
            throw new io.c4us.masterbackend.exception.ForbiddenException("Vous ne gérez pas cette personne.");
        }
        return dans;
    }

    /**
     * « Mes informations » : la personne elle-même change son nom, son e-mail ou son numéro (valables dans
     * tous ses business). Le numéro et l'e-mail servent à se connecter : les changer demande son code PIN.
     */
    @PutMapping("/{id}/mes-informations")
    public ResponseEntity<?> mesInformations(@PathVariable String id, @RequestBody AppUserService.MesInformations corps) {
        io.c4us.masterbackend.securite.Appelant.exigerSoiMeme(id);
        AppUser user = appUserRepo.findById(id).orElse(null);
        if (user == null) return ResponseEntity.notFound().build();
        if (appUserService.identifiantChange(user, corps)) {
            if (bloque(user)) return tropDEssais(List.of(user));
            if (corps.pin() == null || user.getUserPassword() == null || !passwordEncoder.matches(corps.pin(), user.getUserPassword())) {
                if (echecPin(user) == 0) return tropDEssais(List.of(user));
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(Map.of("message", "Code PIN incorrect : il est demandé pour changer le numéro ou l'e-mail."));
            }
            reussitePin(user);
        }
        try {
            return ResponseEntity.ok(appUserService.convertToDTO(appUserService.mesInformations(id, corps)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    /** Changement de PIN depuis l'application : l'ancien PIN est obligatoire. */
    @PatchMapping("/reset-password/{id}")
    public ResponseEntity<?> resetPassword(@PathVariable String id, @RequestBody Map<String, String> request) {
        io.c4us.masterbackend.securite.Appelant.exigerSoiMeme(id);
        AppUser user = appUserRepo.findById(id).orElse(null);
        String ancien = request.get("oldPassword");
        String nouveau = request.get("newPassword");
        if (user != null && bloque(user)) return tropDEssais(List.of(user));
        if (user == null || ancien == null || user.getUserPassword() == null
                || !passwordEncoder.matches(ancien, user.getUserPassword())) {
            if (user != null && echecPin(user) == 0) return tropDEssais(List.of(user));
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Ancien code PIN incorrect");
        }
        if (!pinValide(nouveau)) {
            return ResponseEntity.badRequest().body("Le code PIN doit contenir exactement 4 chiffres");
        }
        appUserService.changePassword(id, nouveau);
        AppUser maj = appUserRepo.findById(id).orElseThrow();
        return ResponseEntity.ok(Map.of("token", apresChangementPin(maj)));
    }

    /** Jeton neuf pour la personne connectée (l'application le renouvelle à chaque ouverture en ligne). */
    @PostMapping("/jeton")
    public ResponseEntity<?> renouvelerJeton() {
        return io.c4us.masterbackend.securite.Appelant.id()
                .flatMap(appUserRepo::findById)
                .<ResponseEntity<?>>map(u -> ResponseEntity.ok(Map.of("token", jetons.emettre(u))))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(Map.of("code", "CONNEXION_REQUISE", "message", "Connectez-vous pour continuer.")));
    }

    /**
     * PIN oublié : un PIN temporaire est envoyé par email et devra être changé à la connexion.
     * Répond toujours 200, que le compte existe ou non (on ne révèle pas quels comptes existent).
     * Un même compte ne peut recevoir qu'un PIN toutes les 5 minutes.
     */
    @PostMapping("/forgot-password")
    public ResponseEntity<?> forgotPassword(@RequestBody Map<String, String> request) {
        String identifiant = request.getOrDefault("identifier", "").trim();
        AppUser user = identifiant.isEmpty() ? null : appUserRepo.findByUserEmail(identifiant);
        if (user == null && !identifiant.isEmpty()) user = appUserRepo.findByUserPhone(identifiant);
        if (user == null && !identifiant.isEmpty()) user = appUserRepo.findByCodeUser(identifiant);

        if (user != null && user.getUserEmail() != null && !user.getUserEmail().isBlank()
                && Boolean.TRUE.equals(user.getActive()) && delaiPinTemporaireEcoule(user.getId())) {
            String pin = String.format("%04d", ALEATOIRE.nextInt(10_000));
            user.setUserPassword(passwordEncoder.encode(pin));
            user.setFirstLogin(true); // l'application impose alors un nouveau PIN
            appUserRepo.save(user);
            emailService.sendTemporaryPinEmail(user, pin);
        }
        return ResponseEntity.ok(Map.of("message",
                "Si ce compte a une adresse email, un code PIN temporaire vient d'y être envoyé."));
    }

    private static final java.security.SecureRandom ALEATOIRE = new java.security.SecureRandom();
    private static final java.util.concurrent.ConcurrentHashMap<String, java.time.Instant> DERNIER_PIN_TEMPORAIRE =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static boolean delaiPinTemporaireEcoule(String userId) {
        java.time.Instant maintenant = java.time.Instant.now();
        java.time.Instant precedent = DERNIER_PIN_TEMPORAIRE.get(userId);
        if (precedent != null && precedent.isAfter(maintenant.minus(java.time.Duration.ofMinutes(5)))) {
            return false;
        }
        DERNIER_PIN_TEMPORAIRE.put(userId, maintenant);
        return true;
    }

    private static boolean pinValide(String pin) {
        return pin != null && pin.matches("\\d{4}");
    }

    @GetMapping("/check-email")
    public ResponseEntity<Map<String, Boolean>> checkEmailAvailability(@RequestParam String email) {
        return ResponseEntity.ok(Map.of("available", appUserService.isEmailUnique(email)));
    }

    @GetMapping("/check-phone")
    public ResponseEntity<Map<String, Boolean>> checkPhoneAvailability(@RequestParam String phone) {
        return ResponseEntity.ok(Map.of("available", appUserService.isPhoneUnique(phone)));
    }

    @PatchMapping("/change-password/{id}")
    public ResponseEntity<?> changeFirstPassword(@PathVariable String id, @RequestBody Map<String, String> request) {
        io.c4us.masterbackend.securite.Appelant.exigerSoiMeme(id);
        AppUser user = appUserRepo.findById(id).orElse(null);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body("Utilisateur non trouvé");
        }

        // Réservé au premier PIN (ou après « PIN oublié ») : sinon n'importe qui pourrait
        // changer le PIN d'un compte dont il connaît l'identifiant.
        if (!Boolean.TRUE.equals(user.getFirstLogin())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body("Utilisez « Changer mon code PIN » avec votre ancien code");
        }
        // Les versions récentes de l'application envoient le PIN temporaire utilisé pour se connecter
        String ancien = request.get("oldPassword");
        if (ancien != null && (user.getUserPassword() == null || !passwordEncoder.matches(ancien, user.getUserPassword()))) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Code PIN temporaire incorrect");
        }

        String newPassword = request.get("newPassword");
        if (!pinValide(newPassword)) {
            return ResponseEntity.badRequest().body("Le code PIN doit contenir exactement 4 chiffres");
        }

        user.setUserPassword(passwordEncoder.encode(newPassword));
        user.setFirstLogin(false); // ✅ Mis à jour (setFirstLogin au lieu de setIsFirstLogin)
        String jeton = apresChangementPin(user);

        return ResponseEntity.ok(Map.of("message", "Mot de passe mis à jour avec succès", "token", jeton));
    }

    /**
     * Supprimer l'affectation d'un utilisateur à une structure
     */
    @DeleteMapping("/{userId}/structure/{structureId}")
    public ResponseEntity<Void> removeUserFromStructure(@PathVariable String userId, @PathVariable String structureId) {
        if (io.c4us.masterbackend.securite.Appelant.id().filter(userId::equals).isEmpty()) {
            acces.droit(structureId, Fonctionnalite.EQUIPE);
            acces.gererMembre(userId);
        }
        appUserService.removeUserFromStructure(userId, structureId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/user-structures/{userId}")
public List<UserStructure> getUserStructures(@PathVariable String userId) {
    io.c4us.masterbackend.securite.Appelant.exigerSoiMeme(userId);
    return appUserService.getUserStructuresByUserId(userId);
}
@PostMapping("/{userId}/update-sync-date")
    public ResponseEntity<String> updateSyncDate(@PathVariable String userId) {
        io.c4us.masterbackend.securite.Appelant.exigerSoiMeme(userId);
        appUserService.updateLastSyncDate(userId);
        return ResponseEntity.ok("Date de synchronisation mise à jour avec succès.");
    }

    @GetMapping("/{id}")
    public ResponseEntity<AppUser> getUserById(@PathVariable String id) {
        acces.collegue(id);
        try {
            AppUser user = appUserService.getAppUser(id);
            return ResponseEntity.ok(user);
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
    }

    /** Photo de profil de l'utilisateur (JPEG, PNG ou WebP, 5 Mo au plus). Renvoie {"userPhoto": nom}. */
    @PutMapping(path = "/{id}/photo", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, String>> changerPhoto(@PathVariable String id,
            @RequestParam("file") org.springframework.web.multipart.MultipartFile file) {
        io.c4us.masterbackend.securite.Appelant.exigerSoiMeme(id);
        return ResponseEntity.ok(Map.of("userPhoto", appUserService.changerPhoto(id, file)));
    }

    @DeleteMapping("/{id}/photo")
    public ResponseEntity<Void> retirerPhoto(@PathVariable String id) {
        io.c4us.masterbackend.securite.Appelant.exigerSoiMeme(id);
        appUserService.retirerPhoto(id);
        return ResponseEntity.noContent().build();
    }

    /** Photo de profil à la largeur {@code w} (160, 480 ou 1080 px ; 1080 par défaut). */
    @GetMapping("/image/{filename}")
    public ResponseEntity<byte[]> photo(@PathVariable String filename,
            @RequestParam(required = false) Integer w) throws java.io.IOException {
        if (filename == null || !filename.startsWith("user-")) return ResponseEntity.notFound().build();
        return io.c4us.masterbackend.constant.Images.servir(filename, w);
    }
}
