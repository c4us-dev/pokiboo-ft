package io.c4us.masterbackend.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Profil d'utilisateur de l'app (Vente, Administrateur…), géré par le super-admin de la plateforme.
 * Les utilisateurs portent le nom du profil (users.user_profile) ; ses fonctionnalités décident
 * de ce que le web et le mobile leur montrent.
 */
@Entity
@Getter
@Setter
@NoArgsConstructor
@Table(name = "profil")
public class Profil {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private String id;

    @Column(nullable = false, unique = true)
    private String nom;

    @Column(length = 300)
    private String description;

    /** Profil du propriétaire (« Super admin ») : toutes les fonctionnalités, ni renommé ni supprimé. */
    private boolean systeme;

    /** Un profil inactif n'est plus proposé pour les nouveaux membres ; ceux qui l'ont le gardent. */
    private boolean actif = true;

    private int ordre;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "profil_fonctionnalite", joinColumns = @JoinColumn(name = "profil_id"))
    @Column(name = "fonctionnalite", nullable = false)
    private Set<String> fonctionnalites = new LinkedHashSet<>();
}
