package io.c4us.masterbackend.domain;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import org.hibernate.annotations.UuidGenerator;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "users")
public class AppUser {
    
    @Id
    @UuidGenerator
    @Column(name = "id", unique = true, updatable = false)
    private String id;

    // Dans AppUser.java
@Column(name = "last_sync_date")
private LocalDateTime lastSyncDate;

    private String userName;
    private String userEmail;
    private String userPhone;
    
    @Column(name = "created_date", updatable = false)
    private LocalDateTime createdDate;
    
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    private String codeUser;
    
    @Version
    private Long version; 
    
    // ✅ CORRECTION : Supprimer le préfixe 'is' pour avoir getFirstLogin() et setFirstLogin() standardisés
    @Column(name = "is_first_login", nullable = false)
    private Boolean firstLogin = true;
    
    // ✅ CORRECTION : Supprimer le préfixe 'is' pour avoir getActive() et setActive() proprement générés
    @Column(name = "is_active", nullable = false)
    private Boolean active = true;
    
    @Column(nullable = false)
    private Boolean deleted = false; 

    // Accepté à la création du compte, jamais renvoyé dans les réponses (empreinte d'un PIN à 4 chiffres)
    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
    private String userPassword;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String confirmationToken;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private LocalDateTime tokenExpiryDate;
    private String userProfile;

    /** Salaire de base mensuel (FCFA) d'un employé ; la ristourne de ses ventes s'y ajoute en fin de mois. */
    private Double salaireBase;

    /** Nom du fichier de la photo de profil choisie par l'utilisateur (servie par /user/image/{nom}). */
    private String userPhoto;

    /** Secret du code QR de validation (utilisateurs qui peuvent encaisser). Jamais renvoyé dans les listes. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String codeValidation;
    /** Empreinte bcrypt du secret, donnée aux téléphones de la boutique pour vérifier le QR hors connexion. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String codeValidationHash;

    /** Version des jetons de connexion : augmentée quand le PIN change, les jetons des autres appareils ne valent plus. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer versionJetons;
    /** Codes PIN faux consécutifs, et blocage temporaire de la connexion qui en résulte. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    private Integer pinEchecs;
    @com.fasterxml.jackson.annotation.JsonIgnore
    private LocalDateTime pinBloqueJusqua;

    // Relation Many-to-Many via la table d'association
    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @ToString.Exclude 
    @EqualsAndHashCode.Exclude 
    private Set<UserStructure> structures = new HashSet<>();

    @PrePersist
    protected void onCreate() {
        this.createdDate = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
        if (this.firstLogin == null) this.firstLogin = true;
        if (this.active == null) this.active = true;
        if (this.deleted == null) this.deleted = false;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    // 💡 Helper pour ajouter proprement une structure à l'utilisateur
    public void addStructure(UserStructure userStructure) {
        this.structures.add(userStructure);
        userStructure.setUser(this);
    }

    // 💡 Helper pour supprimer proprement une structure de l'utilisateur
    public void removeStructure(UserStructure userStructure) {
        this.structures.remove(userStructure);
        userStructure.setUser(null);
    }
}