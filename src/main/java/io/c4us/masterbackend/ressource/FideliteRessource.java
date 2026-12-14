package io.c4us.masterbackend.ressource;

import static io.c4us.masterbackend.constant.Fonctionnalite.*;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.c4us.masterbackend.DTOs.FideliteDtos.ClientPoints;
import io.c4us.masterbackend.DTOs.FideliteDtos.MonMois;
import io.c4us.masterbackend.DTOs.FideliteDtos.Programme;
import io.c4us.masterbackend.DTOs.FideliteDtos.RistourneVendeur;
import io.c4us.masterbackend.service.FideliteService;
import lombok.RequiredArgsConstructor;

/** Programme de fidélité d'une boutique (web et mobile) : réglages, clients et points, ristournes des vendeurs. */
@RestController
@RequestMapping("/fidelite")
@RequiredArgsConstructor
public class FideliteRessource {

    private final FideliteService service;
    private final io.c4us.masterbackend.securite.Acces acces;

    /** Mois de l'utilisateur connecté : ventes, ristourne, salaire de base et total (menu « Mon profil »). */
    @GetMapping("/vendeur/{userId}")
    public MonMois monMois(@PathVariable String userId, @RequestParam(required = false) String mois) {
        acces.soiMemeOu(userId, PAIE, TABLEAU_BORD);
        return service.monMois(userId, mois == null || mois.isBlank() ? null : YearMonth.parse(mois));
    }

    @GetMapping("/{structureId}")
    public Programme lire(@PathVariable String structureId) {
        acces.membre(structureId);
        return service.lire(structureId);
    }

    @PutMapping("/{structureId}")
    public Programme enregistrer(@PathVariable String structureId, @RequestBody Programme programme) {
        acces.droit(structureId, FIDELITE);
        acces.offre(structureId, io.c4us.masterbackend.securite.Acces.Option.FIDELITE);
        return service.enregistrer(structureId, programme);
    }

    @GetMapping("/{structureId}/clients")
    public List<ClientPoints> clients(@PathVariable String structureId) {
        acces.droit(structureId, FIDELITE);
        acces.offre(structureId, io.c4us.masterbackend.securite.Acces.Option.FIDELITE);
        return service.clients(structureId);
    }

    /** Ristournes par vendeur, du 1er du mois à aujourd'hui par défaut. */
    @GetMapping("/{structureId}/ristournes")
    public List<RistourneVendeur> ristournes(@PathVariable String structureId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate du,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate au) {
        acces.droit(structureId, FIDELITE, PAIE, TABLEAU_BORD);
        acces.offre(structureId, io.c4us.masterbackend.securite.Acces.Option.FIDELITE);
        return service.ristournes(structureId, du, au);
    }
}
