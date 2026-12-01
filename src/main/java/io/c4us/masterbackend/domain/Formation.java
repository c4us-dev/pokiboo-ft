package io.c4us.masterbackend.domain;


import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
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

    private LocalDate dateDebut;   // null = "À définir"
    private String lieu;           // null = "À définir"
}