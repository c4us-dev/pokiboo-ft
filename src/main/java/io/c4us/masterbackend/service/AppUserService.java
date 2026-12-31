package io.c4us.masterbackend.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import io.c4us.masterbackend.DTOs.AppUserDTO;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.domain.UserStructure;
import io.c4us.masterbackend.exception.QuotaExceededException;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.repo.StructureRepo;
import io.c4us.masterbackend.repo.UserStructureRepo;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
@Transactional(rollbackOn = Exception.class)
@RequiredArgsConstructor
public class AppUserService {

    private final AppUserRepo appUserRepo;
    private final StructureRepo structureRepo;
    private final UserStructureRepo userStructureRepo;
    private final PasswordEncoder passwordEncoder;
    private final ProfilService profilService;
    private final ProfilParBusiness parBusiness;

    /** Résultat de l'ajout d'un membre : compte créé, ou compte existant (même numéro) rattaché au business. */
    public record Ajout(AppUser user, boolean rattache) {}

    /**
     * Ajout d'une personne : inscription (sans business) ou membre d'un business. Un numéro qui a déjà un
     * compte Pokiboo n'en crée pas un second : le compte est rattaché au business, avec le profil et le
     * salaire choisis ; la personne garde son code PIN et se connecte comme d'habitude.
     */
    public Ajout creerOuRattacher(AppUser user, String codeStructureCible, String roleInitial) {
        String tel = user.getUserPhone() == null ? null : user.getUserPhone().trim();
        boolean membre = codeStructureCible != null && !codeStructureCible.isBlank();
        if (membre && tel != null && !tel.isEmpty()) {
            Optional<AppUser> existant = appUserRepo.findAllByUserPhone(tel).stream()
                    .filter(u -> !Boolean.TRUE.equals(u.getDeleted())).findFirst();
            if (existant.isPresent()) {
                rattacher(existant.get(), codeStructureCible, roleInitial, user.getUserProfile(), user.getSalaireBase());
                return new Ajout(existant.get(), true);
            }
        }
        return new Ajout(createAppUser(user, codeStructureCible, roleInitial), false);
    }

    /** Business désigné par son code (comme avant) ou par son identifiant. */
    private Structure business(String codeOuId) {
        String code = codeOuId.trim();
        return structureRepo.findByCodeStructure(code.toUpperCase()).stream().findFirst()
                .or(() -> structureRepo.findById(code))
                .orElseThrow(() -> new RuntimeException("Structure introuvable avec le code: " + code));
    }

    /** Rattache un compte existant au business, avec son profil et son salaire dans ce business. */
    private void rattacher(AppUser user, String codeStructure, String role, String profil, Double salaireBase) {
        Structure structure = business(codeStructure);
        Optional<UserStructure> lien = userStructureRepo.findByUser_IdAndStructure_IdStructure(user.getId(), structure.getIdStructure());
        if (lien.isPresent() && !lien.get().isDeleted()) {
            throw new RuntimeException(lien.get().enVigueur()
                    ? "Le numéro '" + user.getUserPhone() + "' fait déjà partie de l'équipe de ce business."
                    : "Le numéro '" + user.getUserPhone() + "' fait déjà partie de l'équipe, mais il est désactivé : réactivez-le.");
        }
        checkUserQuotaForStructure(structure);
        UserStructure l = lien.orElseGet(UserStructure::new);
        l.setUser(user);
        l.setStructure(structure);
        l.setDeleted(false);
        l.setActif(null);
        l.setRoleInStructure(role != null ? role : "COLLABORATEUR");
        l.setProfil(profilService.nomMembre(profil));
        l.setSalaireBase(salaireBase == null ? null : salaire(salaireBase));
        l.setUpdatedAt(LocalDateTime.now());
        userStructureRepo.save(l);
        log.info("Compte existant {} rattaché au business {} (profil {})", user.getId(), structure.getIdStructure(), l.getProfil());
    }

    /**
     * Création d'un utilisateur et affectation à sa première structure
     */
/**
     * Création d'un utilisateur et affectation à sa première structure
     */
public AppUser createAppUser(AppUser user, String codeStructureCible, String roleInitial) {
    // 1. Nettoyage des chaînes vides (convertir "" en null pour éviter les violations de contrainte SQL unique)
    if (user.getUserEmail() != null && user.getUserEmail().trim().isEmpty()) {
        user.setUserEmail(null);
    }
    if (user.getUserPhone() != null) {
        user.setUserPhone(user.getUserPhone().trim());
    }
    // Inscription (sans business) : compte propriétaire, profil « Administrateur ». Le seul super-admin est
    // le compte de la plateforme défini dans l'environnement. Membre d'un business : un profil d'équipe.
    boolean proprietaire = codeStructureCible == null || codeStructureCible.trim().isEmpty();
    user.setUserProfile(proprietaire ? profilService.nomValide(ProfilService.PROPRIETAIRE)
            : profilService.nomMembre(user.getUserProfile()));

    user.setSalaireBase(proprietaire || user.getSalaireBase() == null ? null : salaire(user.getSalaireBase()));

    // 2. Double sécurité d'unicité
    if (user.getUserEmail() != null && !isEmailUnique(user.getUserEmail())) {
        throw new RuntimeException("L'adresse email '" + user.getUserEmail() + "' est déjà utilisée.");
    }
    if (!isPhoneUnique(user.getUserPhone())) {
        throw new RuntimeException(proprietaire
                ? "Le numéro '" + user.getUserPhone() + "' a déjà un compte Pokiboo : connectez-vous avec votre code PIN, "
                        + "puis créez votre business depuis l'application."
                : "Le numéro de téléphone '" + user.getUserPhone() + "' est déjà utilisé.");
    }

    String clearPassword = user.getUserPassword();

    Structure structureCible = null;

    // 🔹 VÉRIFICATION DE LA STRUCTURE ET DU QUOTA
    if (!proprietaire) {
        String cleanCodeStruct = codeStructureCible.trim().toUpperCase();
        
        structureCible = business(codeStructureCible);

        // Vérification de la limite du quota d'utilisateurs
        checkUserQuotaForStructure(structureCible);
    }

    // 3. Chiffrement et Token
    user.setUserPassword(passwordEncoder.encode(user.getUserPassword()));
    user.setConfirmationToken(generateAndSetToken(user));

    // 4. Génération séquentielle du Code Utilisateur
    if (proprietaire) {
        long globalAdminCount = appUserRepo.countByCodeUserStartingWith("ROOT_") + 1;
        user.setCodeUser(String.format("ROOT_%04d", globalAdminCount));
    } else {
        String cleanCodeStruct = structureCible.getCodeStructure();
        long nextAgentSequence = userStructureRepo.countByStructure_CodeStructure(cleanCodeStruct) + 1;
        user.setCodeUser(String.format("%s_%03d", cleanCodeStruct, nextAgentSequence));
    }

    // 5. Enregistrement initial de l'utilisateur
    AppUser savedUser = appUserRepo.save(user);

    // 6. Création du lien associatif si ce n'est pas un Super Admin
    if (!proprietaire && structureCible != null) {
        UserStructure link = new UserStructure();
        link.setUser(savedUser);
        link.setStructure(structureCible);
        link.setRoleInStructure(roleInitial != null ? roleInitial : "COLLABORATEUR"); 
        link.setProfil(savedUser.getUserProfile());
        link.setSalaireBase(savedUser.getSalaireBase());

        userStructureRepo.save(link);

        // Notification WhatsApp
        this.sendCredentialsViaWhatsApp(savedUser.getUserPhone(), structureCible.getCodeStructure(), clearPassword);
    }

    return savedUser;
}

    /**
     * Associer un utilisateur existant à une nouvelle structure supplémentaire (Multi-structure)
     */
    public void associateUserToStructure(String userId, String codeStructure, String role) {
        AppUser user = getAppUser(userId);
        Structure structure = structureRepo.findByCodeStructure(codeStructure.trim().toUpperCase())
                .stream().findFirst()
                .orElseThrow(() -> new RuntimeException("Structure introuvable"));

        Optional<UserStructure> existingLink = userStructureRepo.findByUser_IdAndStructure_IdStructure(user.getId(), structure.getIdStructure());

        if (existingLink.isPresent()) {
            UserStructure link = existingLink.get();
            // Si la liaison était supprimée et qu'on la réactive, il faut ré-appliquer la vérification de quota
            if (Boolean.TRUE.equals(link.getDeleted())) {
                checkUserQuotaForStructure(structure);
            }
            link.setDeleted(false);
            link.setActif(null);
            link.setRoleInStructure(role); 
            if (link.getProfil() == null) link.setProfil(user.getUserProfile());
            link.setUpdatedAt(LocalDateTime.now());
            userStructureRepo.save(link);
        } else {
            // 🔹 Vérification du quota pour une nouvelle association
            checkUserQuotaForStructure(structure);

            UserStructure newLink = new UserStructure();
            newLink.setUser(user);
            newLink.setStructure(structure);
            newLink.setRoleInStructure(role); 
            newLink.setProfil(profilService.nomMembre(user.getUserProfile()));
            userStructureRepo.save(newLink);
        }
    }

  

    public List<AppUser> getActiveUsersByStructure(String codeStructure) {
        return userStructureRepo.findByStructure_CodeStructureAndDeletedFalse(codeStructure)
                .stream()
                .filter(link -> link.getUser() != null && Boolean.TRUE.equals(link.getUser().getActive())) // ✅ Filtre propre sur l'utilisateur actif
                .map(UserStructure::getUser)
                .collect(Collectors.toList());
    }
/** Équipe d'un business : profil, salaire et état de chacun dans ce business. */
public List<AppUserDTO> getAllUsersByStructure(String structureId) {
    return parBusiness.equipe(structureId).values().stream()
            .map(this::convertToDTO)
            .collect(Collectors.toList());
}

    /** Active ou désactive la personne dans ces business seulement (ses autres business ne changent pas). */
    public void activerDans(String id, java.util.Set<String> dans, boolean actif) {
        AppUser user = getAppUser(id);
        for (String b : dans) {
            parBusiness.lien(id, b).filter(l -> !l.isDeleted()).ifPresent(l -> {
                l.setActif(actif ? null : false);
                l.setUpdatedAt(LocalDateTime.now());
                userStructureRepo.save(l);
            });
        }
        if (actif && !Boolean.TRUE.equals(user.getActive())) {
            user.setActive(true); // compte désactivé avant le profil par business
            appUserRepo.save(user);
        }
    }

    /**
     * Retire la personne de ces business. Le compte n'est supprimé que s'il ne lui reste aucun business
     * (comme avant, quand un compte n'appartenait qu'à un business).
     */
    public void retirerDe(String id, java.util.Set<String> dans) {
        for (String b : dans) {
            parBusiness.lien(id, b).filter(l -> !l.isDeleted()).ifPresent(l -> {
                l.setDeleted(true);
                l.setUpdatedAt(LocalDateTime.now());
                userStructureRepo.save(l);
            });
        }
        boolean reste = userStructureRepo.findByUser_Id(id).stream().anyMatch(l -> !l.isDeleted());
        if (!reste) deleteUser(id);
    }
    // Retirer un utilisateur d'une structure
    public void removeUserFromStructure(String userId, String structureId) {
        UserStructure link = userStructureRepo.findByUser_IdAndStructure_IdStructure(userId, structureId)
                .orElseThrow(() -> new RuntimeException("Association introuvable"));
        link.setDeleted(true);
        userStructureRepo.save(link);
    }

    private void sendCredentialsViaWhatsApp(String phoneNumber, String codeStructure, String pinCode) {
        log.info("💬 [WhatsApp] Préparation de l'envoi vers {} - Structure: {} - PIN: {}", phoneNumber, codeStructure, pinCode);
    }

    public String generateAndSetToken(AppUser user) {
        String token = UUID.randomUUID().toString();
        user.setConfirmationToken(token);
        user.setTokenExpiryDate(LocalDateTime.now().plusHours(24));
        return token;
    }

    public Optional<AppUser> findByConfirmationToken(String token) {
        return appUserRepo.findByConfirmationToken(token);
    }

    public AppUser getAppUser(String id) {
        return appUserRepo.findById(id).orElseThrow(() -> new RuntimeException("User Not found"));
    }

    public AppUser updateAppUser(AppUser us) {
        AppUser user = getAppUser(us.getId());
        user.setUpdatedAt(LocalDateTime.now());
        return appUserRepo.save(user);
    }

    /**
     * Modifie une personne. Nom et téléphone : sur le compte, seulement si {@code identite} (la personne
     * elle-même, ou un gérant de tous ses business). Profil et salaire : dans les business {@code dans}.
     */
    public AppUser updateUser(String id, AppUser userDetails, java.util.Set<String> dans, boolean identite) {
        AppUser user = appUserRepo.findById(id)
                .orElseThrow(() -> new RuntimeException("Utilisateur non trouvé"));
        String tel = userDetails.getUserPhone() == null ? null : userDetails.getUserPhone().trim();
        boolean nomChange = userDetails.getUserName() != null && !userDetails.getUserName().equals(user.getUserName());
        boolean telChange = tel != null && !tel.isEmpty() && !tel.equals(user.getUserPhone());
        if (!identite && (nomChange || telChange)) {
            throw new RuntimeException("Cette personne utilise aussi Pokiboo dans un autre business : "
                    + "elle seule peut changer son nom ou son numéro, depuis « Mon profil ».");
        }
        String profilDemande = userDetails.getUserProfile();
        for (String b : dans) {
            parBusiness.lien(id, b).filter(l -> !l.isDeleted() && !profilService.estProprietaire(parBusiness.profil(l))).ifPresent(l -> {
                if (userDetails.getSalaireBase() != null) l.setSalaireBase(salaire(userDetails.getSalaireBase()));
                if (profilDemande != null && !profilDemande.isBlank()) l.setProfil(profilService.nomMembre(profilDemande));
                l.setUpdatedAt(LocalDateTime.now());
                userStructureRepo.save(l);
            });
        }
        if (!identite) return user;
        user.setUserName(userDetails.getUserName());
        if (tel != null && !tel.isEmpty() && !tel.equals(user.getUserPhone())
                && appUserRepo.findAllByUserPhone(tel).stream().anyMatch(u -> !u.getId().equals(id))) {
            throw new RuntimeException("Le numéro de téléphone '" + tel + "' est déjà utilisé.");
        }
        user.setUserPhone(tel);
        if (userDetails.getSalaireBase() != null) user.setSalaireBase(salaire(userDetails.getSalaireBase()));
        // Route sans authentification : un membre ne peut pas recevoir le profil propriétaire
        String profil = userDetails.getUserProfile();
        if (profil != null && !profil.equalsIgnoreCase(user.getUserProfile())) {
            user.setUserProfile(profilService.nomMembre(profil));
        }
        return appUserRepo.save(user);
    }

    public record MesInformations(String userName, String userEmail, String userPhone, String pin) {}

    /** Ce qui change dans « Mes informations » : le numéro ou l'e-mail (identifiants de connexion) demandent le PIN. */
    public boolean identifiantChange(AppUser user, MesInformations m) {
        String tel = m.userPhone() == null ? null : texte(m.userPhone().replace(" ", ""));
        String email = texte(m.userEmail());
        return (tel != null && !tel.equals(user.getUserPhone()))
                || !java.util.Objects.equals(email, texte(user.getUserEmail()));
    }

    /**
     * La personne modifie elle-même son nom, son e-mail et son numéro, valables dans tous ses business.
     * Un numéro ou un e-mail déjà pris par un autre compte est refusé.
     */
    public AppUser mesInformations(String id, MesInformations m) {
        AppUser user = appUserRepo.findById(id).orElseThrow(() -> new IllegalArgumentException("Utilisateur non trouvé"));
        String nom = texte(m.userName());
        String tel = m.userPhone() == null ? null : texte(m.userPhone().replace(" ", ""));
        String email = texte(m.userEmail());
        if (nom == null) throw new IllegalArgumentException("Indiquez votre nom.");
        if (nom.length() > 80) throw new IllegalArgumentException("Nom trop long (80 caractères au plus).");
        if (tel == null) throw new IllegalArgumentException("Indiquez votre numéro de téléphone.");
        if (!tel.matches("\\+?[0-9]{8,15}")) throw new IllegalArgumentException("Numéro de téléphone invalide.");
        if (email != null && !email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw new IllegalArgumentException("Adresse e-mail invalide.");
        if (!tel.equals(user.getUserPhone()) && appUserRepo.findAllByUserPhone(tel).stream()
                .anyMatch(u -> !u.getId().equals(id) && !Boolean.TRUE.equals(u.getDeleted()))) {
            throw new IllegalArgumentException("Le numéro " + tel + " a déjà un compte Pokiboo.");
        }
        if (email != null && !email.equalsIgnoreCase(String.valueOf(user.getUserEmail())) && appUserRepo.findAllByUserEmail(email).stream()
                .anyMatch(u -> !u.getId().equals(id) && !Boolean.TRUE.equals(u.getDeleted()))) {
            throw new IllegalArgumentException("L'adresse " + email + " est déjà utilisée par un autre compte.");
        }
        user.setUserName(nom);
        user.setUserPhone(tel);
        user.setUserEmail(email);
        return appUserRepo.save(user);
    }

    private static String texte(String v) {
        return v == null || v.trim().isEmpty() ? null : v.trim();
    }

    public void disableUser(String id) {
        AppUser user = appUserRepo.findById(id)
                .orElseThrow(() -> new RuntimeException("Utilisateur non trouvé"));
        user.setActive(false); 
        appUserRepo.save(user);
    }

    public void deleteUser(String id) {
        appUserRepo.deleteById(id);
    }

    public void changePassword(String userId, String newPassword) {
        AppUser user = appUserRepo.findById(userId)
                .orElseThrow(() -> new RuntimeException("Utilisateur non trouvé"));
        user.setUserPassword(passwordEncoder.encode(newPassword));
        appUserRepo.save(user);
    }

    public void toggleUserActive(String id, boolean status) {
        AppUser user = appUserRepo.findById(id)
                .orElseThrow(() -> new RuntimeException("Utilisateur non trouvé"));
        user.setActive(status); // ✅ Remplacé user.setIsActive par user.setActive
        appUserRepo.save(user);
    }

    public boolean isEmailUnique(String email) {
        if (email == null || email.trim().isEmpty()) return true;
        return !appUserRepo.existsByUserEmail(email.trim());
    }

    public boolean isPhoneUnique(String phone) {
        if (phone == null || phone.trim().isEmpty()) return true;
        return !appUserRepo.existsByUserPhone(phone.trim());
    }

    /** Membre d'un business : profil, salaire et état dans ce business. */
    public AppUserDTO convertToDTO(UserStructure lien) {
        AppUserDTO d = convertToDTO(lien.getUser());
        d.setUserProfile(parBusiness.profil(lien));
        d.setSalaireBase(parBusiness.salaire(lien));
        d.setActive(Boolean.TRUE.equals(lien.getUser().getActive()) && lien.enVigueur());
        return d;
    }

    public AppUserDTO convertToDTO(AppUser user) {
    return AppUserDTO.builder()
            .id(user.getId())
            .userName(user.getUserName())
            .userEmail(user.getUserEmail())
            .userPhone(user.getUserPhone())
            .codeUser(user.getCodeUser())
            .active(user.getActive())
            .userProfile(user.getUserProfile())
            .salaireBase(user.getSalaireBase())
            .userPhoto(user.getUserPhoto())
            .lastSyncDate(user.getLastSyncDate()) 
            .build();
}

public List<UserStructure> getUserStructuresByUserId(String userId) {
        return userStructureRepo.findByUser_Id(userId);

}
public void updateLastSyncDate(String userId) {
    AppUser user = appUserRepo.findById(userId)
            .orElseThrow(() -> new RuntimeException("Utilisateur non trouvé avec l'ID : " + userId));
    
    user.setLastSyncDate(LocalDateTime.now());
    appUserRepo.save(user);
    log.info("🔄 Date de synchronisation mise à jour pour l'utilisateur : {}", userId);
}

private void checkUserQuotaForStructure(Structure structure) {
    Integer maxAllowed = structure.getNombreUsers(); 

    if (maxAllowed != null) {
        long currentCount = userStructureRepo.countByStructure_CodeStructureAndDeletedFalse(structure.getCodeStructure());

        if (currentCount >= maxAllowed) {
            throw new QuotaExceededException(Limites.utilisateurs(structure, currentCount, maxAllowed));
        }
    }
}




    private static double salaire(Double montant) {
        if (montant.isNaN() || montant < 0 || montant > 100_000_000) {
            throw new IllegalArgumentException("Le salaire de base doit être un montant positif.");
        }
        return montant;
    }

    /** Extension d'après le contenu du fichier (le type annoncé par le téléphone n'est pas fiable) ; null si refusé. */
    static String formatPhoto(byte[] b) {
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return ".png";
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return ".jpg";
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return ".webp";
        return null;
    }

    /**
     * Photo de profil choisie par l'utilisateur : remplace la précédente. Le nom change à chaque envoi
     * pour que les téléphones et navigateurs n'affichent pas l'ancienne image gardée en cache.
     */
    public String changerPhoto(String id, org.springframework.web.multipart.MultipartFile fichier) {
        AppUser user = appUserRepo.findById(id).orElseThrow(() -> new io.c4us.masterbackend.exception.ResourceNotFoundException("Utilisateur introuvable."));
        if (fichier == null || fichier.isEmpty()) throw new IllegalArgumentException("Choisissez une photo.");
        if (fichier.getSize() > 5 * 1024 * 1024) throw new IllegalArgumentException("La photo dépasse 5 Mo.");
        String extension;
        try {
            extension = formatPhoto(fichier.getBytes());
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("Photo illisible.");
        }
        if (extension == null) throw new IllegalArgumentException("Format accepté : JPEG, PNG ou WebP.");
        String nom = "user-" + id.replaceAll("[^A-Za-z0-9-]", "") + "-" + System.currentTimeMillis() + extension;
        try {
            java.nio.file.Path dossier = java.nio.file.Paths.get(io.c4us.masterbackend.constant.Constant.PHOTO_DIRECTORY).toAbsolutePath().normalize();
            java.nio.file.Files.createDirectories(dossier);
            java.nio.file.Files.copy(fichier.getInputStream(), dossier.resolve(nom), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("La photo n'a pas pu être enregistrée.", e);
        }
        supprimerFichierPhoto(user.getUserPhoto());
        user.setUserPhoto(nom);
        appUserRepo.save(user);
        return nom;
    }

    public void retirerPhoto(String id) {
        AppUser user = appUserRepo.findById(id).orElseThrow(() -> new io.c4us.masterbackend.exception.ResourceNotFoundException("Utilisateur introuvable."));
        supprimerFichierPhoto(user.getUserPhoto());
        user.setUserPhoto(null);
        appUserRepo.save(user);
    }

    /** Ancienne photo et ses tailles (voir Images). */
    private static void supprimerFichierPhoto(String nom) {
        if (nom != null) io.c4us.masterbackend.constant.Images.supprimer(nom);
    }
}
