package io.c4us.masterbackend.ressource;

import static io.c4us.masterbackend.constant.Fonctionnalite.*;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import io.c4us.masterbackend.DTOs.PaieDtos.MaPaie;
import io.c4us.masterbackend.DTOs.PaieDtos.PaieDuMois;
import io.c4us.masterbackend.DTOs.PaieDtos.Paiement;
import io.c4us.masterbackend.DTOs.PaieDtos.PaiementRequest;
import io.c4us.masterbackend.DTOs.PaieDtos.TableauDeBord;
import io.c4us.masterbackend.service.PaieService;
import io.c4us.masterbackend.service.TableauDeBordService;
import lombok.RequiredArgsConstructor;

/** Paie des employés (salaire + ristourne) et tableau de bord d'un business. */
@RestController
@RequiredArgsConstructor
public class PaieRessource {

    private final PaieService paie;
    private final TableauDeBordService tableau;
    private final io.c4us.masterbackend.securite.Acces acces;

    /** Paie du mois (AAAA-MM, mois en cours par défaut). */
    @GetMapping("/paie/{structureId}")
    public PaieDuMois mois(@PathVariable String structureId, @RequestParam(required = false) String mois) {
        acces.droit(structureId, PAIE);
        acces.abonnement(structureId);
        return paie.mois(structureId, PaieService.lireMois(mois));
    }

    /** Paiement (avance ou solde) ; crée aussi la dépense « Salaires ». */
    @PostMapping("/paie/{structureId}/paiements")
    public ResponseEntity<Paiement> payer(@PathVariable String structureId, @RequestBody PaiementRequest req) {
        // Qui paie : la personne connectée (jeton), pas un identifiant envoyé dans la requête
        PaiementRequest r = new PaiementRequest(req.userId(), req.mois(), req.montant(), req.modePaiement(), req.note(),
                io.c4us.masterbackend.securite.Appelant.acteur(req.payeParId()));
        acces.droit(structureId, PAIE);
        acces.abonnement(structureId);
        return ResponseEntity.status(HttpStatus.CREATED).body(paie.payer(structureId, r));
    }

    /** Annule un paiement saisi par erreur, et sa dépense. */
    @DeleteMapping("/paie/paiements/{id}")
    public ResponseEntity<Void> annuler(@PathVariable String id, @RequestParam String userId) {
        acces.paiement(id, PAIE);
        acces.abonnementDePaiement(id);
        paie.annuler(id, io.c4us.masterbackend.securite.Appelant.acteur(userId));
        return ResponseEntity.noContent().build();
    }

    /** Ce que l'employé a reçu pour le mois (Mon profil). */
    @GetMapping("/paie/employe/{userId}")
    public MaPaie maPaie(@PathVariable String userId, @RequestParam(required = false) String mois) {
        acces.soiMemeOu(userId, PAIE);
        return paie.maPaie(userId, PaieService.lireMois(mois));
    }

    /** Tableau de bord du business sur [du, au] (mois en cours par défaut). */
    @GetMapping("/tableau-de-bord/{structureId}")
    public TableauDeBord tableauDeBord(@PathVariable String structureId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au) {
        acces.droit(structureId, TABLEAU_BORD);
        acces.offre(structureId, io.c4us.masterbackend.securite.Acces.Option.TABLEAU_DE_BORD);
        return tableau.calculer(structureId, du, au);
    }
}
