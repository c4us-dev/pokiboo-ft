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

    /** Code QR de validation de l'utilisateur (droit Encaisser), créé au premier appel. */
    @GetMapping("/{id}/code-validation")
    public ResponseEntity<java.util.Map<String, String>> codeValidation(@PathVariable String id) {
        return ResponseEntity.ok(java.util.Map.of("code", codesValidation.code(id)));
    }

    /** Nouveau code QR : l'ancien ne valide plus rien. */
    @PostMapping("/{id}/code-validation")
    public ResponseEntity<java.util.Map<String, String>> regenererCodeValidation(@PathVariable String id) {
        return ResponseEntity.ok(java.util.Map.of("code", codesValidation.regenerer(id)));
    }

    /** Caissiers de la boutique et empreintes de leur code, pour vérifier un QR hors connexion. */
    @GetMapping("/structure/{structureId}/validateurs")
    public ResponseEntity<List<io.c4us.masterbackend.service.CodeValidationService.Validateur>> validateurs(@PathVariable String structureId) {
        return ResponseEntity.ok(codesValidation.validateurs(structureId));
    }


    @PostMapping
    public ResponseEntity<?> createAppUser(
            @RequestBody AppUser user,
            @RequestParam(required = false) String codeStructure,
            @RequestParam(required = false, defaultValue = "COLLABORATEUR") String role) {
        try {
            AppUser createdUser = appUserService.createAppUser(user, codeStructure, role);
            return ResponseEntity.created(URI.create("/user/" + createdUser.getId()))
                    .body(createdUser);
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

        AppUser user = appUserRepo.findByUserEmail(identifier);
        if (user == null) {
            user = appUserRepo.findByUserPhone(identifier);
            if (user == null) {
                user = appUserRepo.findByCodeUser(identifier);
            }
        }

        if (user == null || !passwordEncoder.matches(password, user.getUserPassword())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Identifiants incorrects");
        }

        if (!Boolean.TRUE.equals(user.getActive())) { // ✅ Mis à jour (getActive au lieu de getIsActive)
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body("Veuillez confirmer votre compte avant de vous connecter.");
        }

        // Extraction des structures associées pour l'application mobile PB-M
        List<Map<String, Object>> structuresAssociees = user.getStructures().stream()
                .filter(link -> !Boolean.TRUE.equals(link.getDeleted()))
                .map(link -> {
                    Map<String, Object> sMap = new HashMap<>();
                    sMap.put("idStructure", link.getStructure().getIdStructure());
                    sMap.put("nomStructure", link.getStructure().getNomStructure());
                    sMap.put("codeStructure", link.getStructure().getCodeStructure());
                    sMap.put("roleInStructure", link.getRoleInStructure());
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

        return ResponseEntity.ok(response);
    }

    // Dans StructureRessource.java
   @GetMapping("/users/{codeStructure}")
public ResponseEntity<List<AppUserDTO>> getUsersByStructure(@PathVariable String codeStructure) {
    return ResponseEntity.ok(appUserService.getAllUsersByStructure(codeStructure));
}

    @PutMapping("/update/{id}")
    public ResponseEntity<AppUser> updateAppUser(@PathVariable String id, @RequestBody AppUser user) {
        return ResponseEntity.ok(appUserService.updateUser(id, user));
    }

    @PatchMapping("/disable/{id}")
    public ResponseEntity<Void> disableAppUser(@PathVariable String id) {
        appUserService.disableUser(id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/delete/{id}")
    public ResponseEntity<Void> deleteAppUser(@PathVariable String id) {
        appUserService.deleteUser(id);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/enable/{id}")
    public ResponseEntity<Void> enableAppUser(@PathVariable String id) {
        AppUser user = appUserService.getAppUser(id);
        user.setActive(true); // ✅ Mis à jour (setActive au lieu de setIsActive)
        appUserRepo.save(user);
        return ResponseEntity.noContent().build();
    }

    /** Changement de PIN depuis l'application : l'ancien PIN est obligatoire. */
    @PatchMapping("/reset-password/{id}")
    public ResponseEntity<?> resetPassword(@PathVariable String id, @RequestBody Map<String, String> request) {
        AppUser user = appUserRepo.findById(id).orElse(null);
        String ancien = request.get("oldPassword");
        String nouveau = request.get("newPassword");
        if (user == null || ancien == null || user.getUserPassword() == null
                || !passwordEncoder.matches(ancien, user.getUserPassword())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Ancien code PIN incorrect");
        }
        if (!pinValide(nouveau)) {
            return ResponseEntity.badRequest().body("Le code PIN doit contenir exactement 4 chiffres");
        }
        appUserService.changePassword(id, nouveau);
        return ResponseEntity.ok().build();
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
        appUserRepo.save(user);

        return ResponseEntity.ok(Map.of("message", "Mot de passe mis à jour avec succès"));
    }

    /**
     * Supprimer l'affectation d'un utilisateur à une structure
     */
    @DeleteMapping("/{userId}/structure/{structureId}")
    public ResponseEntity<Void> removeUserFromStructure(@PathVariable String userId, @PathVariable String structureId) {
        appUserService.removeUserFromStructure(userId, structureId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/user-structures/{userId}")
public List<UserStructure> getUserStructures(@PathVariable String userId) {
    return appUserService.getUserStructuresByUserId(userId);
}
@PostMapping("/{userId}/update-sync-date")
    public ResponseEntity<String> updateSyncDate(@PathVariable String userId) {
        appUserService.updateLastSyncDate(userId);
        return ResponseEntity.ok("Date de synchronisation mise à jour avec succès.");
    }

    @GetMapping("/{id}")
    public ResponseEntity<AppUser> getUserById(@PathVariable String id) {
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
        return ResponseEntity.ok(Map.of("userPhoto", appUserService.changerPhoto(id, file)));
    }

    @DeleteMapping("/{id}/photo")
    public ResponseEntity<Void> retirerPhoto(@PathVariable String id) {
        appUserService.retirerPhoto(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/image/{filename}")
    public ResponseEntity<byte[]> photo(@PathVariable String filename) throws java.io.IOException {
        var fichier = io.c4us.masterbackend.constant.Constant.photo(filename);
        if (fichier.isEmpty() || !filename.startsWith("user-")) return ResponseEntity.notFound().build();
        String n = filename.toLowerCase();
        org.springframework.http.MediaType type = n.endsWith(".png") ? org.springframework.http.MediaType.IMAGE_PNG
                : n.endsWith(".webp") ? org.springframework.http.MediaType.parseMediaType("image/webp")
                : org.springframework.http.MediaType.IMAGE_JPEG;
        return ResponseEntity.ok().contentType(type)
                .cacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofDays(30)))
                .body(java.nio.file.Files.readAllBytes(fichier.get()));
    }
}
