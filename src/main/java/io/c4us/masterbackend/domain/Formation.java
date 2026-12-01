package io.c4us.masterbackend.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "formation")
@Getter @Setter
public class Formation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String code;

    @Column(nullable = false)
    private String titre;

    @Column(length = 1000)
    private String description;

    @Column(length = 5000)
    private String details;

    private LocalDate dateDebut;   // null = "À définir"
    private LocalDate dateFin;
    private String lieu;           // null = "À définir"

    @Column(precision = 12, scale = 2)
    private BigDecimal cout;       // null ou 0 = gratuit

    @Column(length = 10)
    private String devise;

    @Column(length = 500)
    private String lien;           // lien de la session, envoyé par email uniquement

    // columnDefinition : permet à Hibernate d'ajouter la colonne sur une table déjà remplie
    @Column(nullable = false, columnDefinition = "boolean default true")
    private boolean actif = true;
}