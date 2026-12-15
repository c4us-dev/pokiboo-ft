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
        throw new RuntimeException("Le numéro de téléphone '" + user.getUserPhone() + "' est déjà utilisé.");
    }

    String clearPassword = user.getUserPassword();

    Structure structureCible = null;

    // 🔹 VÉRIFICATION DE LA STRUCTURE ET DU QUOTA
    if (!proprietaire) {
        String cleanCodeStruct = codeStructureCible.trim().toUpperCase();
        
        structureCible = structureRepo.findByCodeStructure(cleanCodeStruct)
                .stream().findFirst()
                .orElseThrow(() -> new RuntimeException("Structure introuvable avec le code: " + cleanCodeStruct));

        // Vérification de la limite du quota d'utilisateurs
        checkUserQuotaForStructure(structureCible);
        // Le profil ne peut pas donner ce que l'offre du business n'inclut pas
        profilService.verifierOffre(user.getUserProfile(), List.of(structureCible));
    }

    // 3. Chiffrement et Token
    user.setUserPassword(passwordEncoder.encode(user.getUserPassword()));
    user.setConfirmationToken(generateAndSetToken(user));

    // 4. Génération séquentielle du Code Utilisateur
    if (proprietaire) {
        long globalAdminCount = appUserRepo.countByCodeUserStartingWith("ROOT_") + 1;
        user.setCodeUser(String.format("ROOT_%04d", globalAdminCount));
    } else {
        String cleanCodeStruct = codeStructureCible.trim().toUpperCase();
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
        profilService.verifierOffre(user.getUserProfile(), List.of(structure));

        Optional<UserStructure> existingLink = userStructureRepo.findByUser_IdAndStructure_IdStructure(user.getId(), structure.getIdStructure());

        if (existingLink.isPresent()) {
            UserStructure link = existingLink.get();
            // Si la liaison était supprimée et qu'on la réactive, il faut ré-appliquer la vérification de quota
            if (Boolean.TRUE.equals(link.getDeleted())) {
                checkUserQuotaForStructure(structure);
            }
            link.setDeleted(false);
            link.setRoleInStructure(role); 
            link.setUpdatedAt(LocalDateTime.now());
            userStructureRepo.save(link);
        } else {
            // 🔹 Vérification du quota pour une nouvelle association
            checkUserQuotaForStructure(structure);

            UserStructure newLink = new UserStructure();
            newLink.setUser(user);
            newLink.setStructure(structure);
            newLink.setRoleInStructure(role); 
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
public List<AppUserDTO> getAllUsersByStructure(String structureId) {
    return userStructureRepo.findUsersByStructureId(structureId)
            .stream()
            .map(this::convertToDTO) // Conversion ici
            .collect(Collectors.toList());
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

    public AppUser updateUser(String id, AppUser userDetails) {
        AppUser user = appUserRepo.findById(id)
                .orElseThrow(() -> new RuntimeException("Utilisateur non trouvé"));
        user.setUserName(userDetails.getUserName());
        String tel = userDetails.getUserPhone() == null ? null : userDetails.getUserPhone().trim();
        if (tel != null && !tel.isEmpty() && !tel.equals(user.getUserPhone())
                && appUserRepo.findAllByUserPhone(tel).stream().anyMatch(u -> !u.getId().equals(id))) {
            throw new RuntimeException("Le numéro de téléphone '" + tel + "' est déjà utilisé.");
        }
        user.setUserPhone(tel);
        if (userDetails.getSalaireBase() != null) user.setSalaireBase(salaire(userDetails.getSalaireBase()));
        // Route sans authentification : un membre ne peut pas recevoir le profil propriétaire
        String profil = userDetails.getUserProfile();
        if (profil != null && !profil.equalsIgnoreCase(user.getUserProfile())) {
            String nouveau = profilService.nomMembre(profil);
            profilService.verifierOffre(nouveau, userStructureRepo.findByUser_Id(id).stream()
                    .filter(us -> !us.isDeleted()).map(UserStructure::getStructure).toList());
            user.setUserProfile(nouveau);
        }
        return appUserRepo.save(user);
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
            throw new QuotaExceededException(
                String.format("Quota d'utilisateurs atteint pour la structure %s. Nombre actuel : %d, Limite autorisée : %d",
                    structure.getCodeStructure(), currentCount, maxAllowed)
            );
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
