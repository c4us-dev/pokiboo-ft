package io.c4us.masterbackend.repo;


import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import io.c4us.masterbackend.domain.AppUser;

@Repository
public interface AppUserRepo extends JpaRepository<AppUser, String> {
    
    Optional<AppUser> findByConfirmationToken(String confirmationToken);

    // Optional<AppUser> findById(String id);

    // Des doublons peuvent exister en base (aucune contrainte d'unicité) : on lit une liste et on garde
    // un seul compte, au lieu de l'erreur « Query did not return a unique result ».
    java.util.List<AppUser> findAllByUserEmail(String email);

    java.util.List<AppUser> findAllByUserPhone(String phone);

    java.util.List<AppUser> findAllByCodeUser(String code);

    default AppUser findByUserEmail(String email) { return premier(findAllByUserEmail(email)); }

    default AppUser findByUserPhone(String phone) { return premier(findAllByUserPhone(phone)); }

    default AppUser findByCodeUser(String code) { return premier(findAllByCodeUser(code)); }

    /** Comptes répondant à un identifiant de connexion (e-mail, puis téléphone, puis code utilisateur). */
    default java.util.List<AppUser> parIdentifiant(String identifiant) {
        if (identifiant == null || identifiant.isBlank()) return java.util.List.of();
        String id = identifiant.trim();
        java.util.List<AppUser> l = findAllByUserEmail(id);
        if (l.isEmpty()) l = findAllByUserPhone(id);
        if (l.isEmpty()) l = findAllByCodeUser(id);
        return l;
    }

    /** En cas de doublon : le compte actif, puis le plus récent. */
    static AppUser premier(java.util.List<AppUser> comptes) {
        return comptes.stream()
                .sorted(java.util.Comparator
                        .comparing((AppUser u) -> !Boolean.TRUE.equals(u.getActive()))
                        .thenComparing(AppUser::getCreatedDate, java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
                .findFirst().orElse(null);
    }

    long countByCodeUserStartingWith(String prefix);

    boolean existsByUserEmail(String email);

    boolean existsByUserPhone(String phone);

    // --- Profils
    long countByUserProfileIgnoreCase(String profil);

    @org.springframework.data.jpa.repository.Query("select distinct u.userProfile from AppUser u")
    java.util.List<String> profilsUtilises();

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update AppUser u set u.userProfile = :nouveau where lower(u.userProfile) = lower(:ancien)")
    int renommerProfil(@org.springframework.data.repository.query.Param("ancien") String ancien,
                       @org.springframework.data.repository.query.Param("nouveau") String nouveau);

    

    // ❌ Les méthodes findByCodeStructure, findByCodeStructureAndIsActiveTrue 
    // ❌ et countByCodeStructure ont été définitivement supprimées.
}