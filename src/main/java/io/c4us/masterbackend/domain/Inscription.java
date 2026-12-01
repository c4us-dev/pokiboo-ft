package io.c4us.masterbackend.domain;


import io.c4us.masterbackend.constant.ProfilParticipant;
import io.c4us.masterbackend.constant.StatutInscription;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "inscription")
@Getter @Setter
public class Inscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String nom;

    @Column(nullable = false)
    private String prenom;

    @Column(nullable = false, unique = true)
    private String email;

    private String telephone;
    private String organisation;
    private String fonction;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ProfilParticipant profil;

    @ManyToMany
    @JoinTable(name = "inscription_formation",
            joinColumns = @JoinColumn(name = "inscription_id"),
            inverseJoinColumns = @JoinColumn(name = "formation_id"))
    private Set<Formation> formations = new HashSet<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private StatutInscription statut = StatutInscription.EN_ATTENTE;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();
}