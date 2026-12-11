package io.c4us.masterbackend.repo;


import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import io.c4us.masterbackend.domain.AppUser;

@Repository
public interface AppUserRepo extends JpaRepository<AppUser, String> {
    
    Optional<AppUser> findByConfirmationToken(String confirmationToken);

    // Optional<AppUser> findById(String id);

    AppUser findByUserEmail(String email);

    AppUser findByUserPhone(String phone); 

    AppUser findByCodeUser(String code);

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