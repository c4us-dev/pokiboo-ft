package io.c4us.masterbackend.domain;

import java.sql.Date;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "depense")
public class Depense {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String codeStructure;
    private String amount;
    private Date dateDepense;
    private String intitule;
    private String createdBy;
    /** « SALAIRES » pour une dépense créée par la paie, « PERTES » pour une perte de stock ; sinon vide. */
    private String categorie;
    /** Paiement de salaire à l'origine de la dépense (elle s'annule depuis la Paie). */
    private String paiementSalaireId;
    /** Perte de stock (catégorie « PERTES ») : produit et quantité retirés ; supprimer la dépense les remet en stock. */
    private String produitId;
    private Double quantitePerdue;
   @Version
    private Long version; //
}
