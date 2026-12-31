package io.c4us.masterbackend.domain;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.Persistable;
import com.fasterxml.jackson.annotation.JsonManagedReference;
import jakarta.persistence.*;
import lombok.Data;

@Entity
@Data
@Table(name = "commands")
public class Command implements Serializable, Persistable<String> {

    @Id
    private String id; // L'ID généré par Flutter (ex: CMD-123456)

    private String customerName;
    private String customerNum;
    private String status = "PENDING";
    private Double totalAmount;
    private Double totalCredit = 0.0;
    private String codeStructure;
    private String paymentMethod;
    private String userId;
    private String userName;
    private LocalDateTime orderDate = LocalDateTime.now();
    private LocalDateTime lastUpdated = LocalDateTime.now();
    private boolean deleted = false;

    /** Points de fidélité donnés au client pour cette vente (retirés si elle est annulée). */
    private Double pointsAttribues = 0.0;
    /**
     * Ristourne gagnée par le vendeur sur cette vente (FCFA), au taux de la boutique le jour de la vente :
     * sur le montant payé à la vente, puis sur chaque règlement d'un crédit (voir {@link ReglementCommande}).
     */
    private Double ristourne = 0.0;
    private Double tauxRistourne = 0.0;
    /** Part de {@link #ristourne} venue des règlements du crédit ; le reste est gagné le jour de la vente. */
    private Double ristourneReglements = 0.0;
    /**
     * Ristourne calculée sur l'encaissé (ventes enregistrées depuis ce changement). Vide pour les ventes d'avant,
     * dont la ristourne comptait déjà la partie à crédit : leurs règlements n'en ajoutent pas.
     */
    private Boolean ristourneSurEncaisse;

    /** Ristourne gagnée le jour de la vente (sans celle des règlements). */
    @jakarta.persistence.Transient
    @com.fasterxml.jackson.annotation.JsonIgnore
    public double ristourneALaVente() {
        double r = ristourne == null ? 0 : ristourne, regl = ristourneReglements == null ? 0 : ristourneReglements;
        return Math.max(0, r - regl);
    }

    /** Qui a encaissé le règlement de la commande (caissier), et comment. */
    private String reglePar;
    private String regleParNom;
    /** Règlement validé en scannant le code QR du caissier sur le téléphone du vendeur. */
    private Boolean valideParQr;
    /** Code QR refusé à la synchronisation (code changé, droit retiré…) : à vérifier par l'administrateur. */
    private Boolean validationSignalee;
    /** Qui a annulé la commande (vendeur pour sa commande non validée, ou gérant). */
    private String annuleePar;
    private String annuleeParNom;

    /** Dernière modification des articles : qui, quand, combien de fois. */
    private String modifieePar;
    private String modifieeParNom;
    private LocalDateTime modifieeLe;
    private Integer nombreModifications;

    /** Argent à rendre au client après une modification qui a fait baisser une commande déjà payée. */
    private Double montantARestituer;
    private String restituePar;
    private String restitueParNom;
    private LocalDateTime restitueLe;

    @Version
    private Long version = 0L; // Initialisé à 0 pour forcer l'INSERT

    @OneToMany(mappedBy = "command", cascade = CascadeType.ALL, orphanRemoval = true)
    @JsonManagedReference
    private List<CommandLine> items = new ArrayList<>();

    // --- Logique Persistable pour les IDs manuels ---
    @Override
    public String getId() {
        return id;
    }

    @Override
    @Transient // Ne pas stocker ce booléen en base
    public boolean isNew() {
        return version == null || version == 0L;
    }

    public void addLigneCommande(CommandLine ligneCommande) {
        items.add(ligneCommande);
        ligneCommande.setCommand(this);
    }
}