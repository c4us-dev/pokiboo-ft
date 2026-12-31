package io.c4us.masterbackend.ressource;

import static io.c4us.masterbackend.constant.Fonctionnalite.*;

import java.sql.Date;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import io.c4us.masterbackend.DTOs.CommandDto;
import io.c4us.masterbackend.DTOs.SettleCreditDto;
import io.c4us.masterbackend.DTOs.UserSalesDto;
import io.c4us.masterbackend.domain.Command;
import io.c4us.masterbackend.service.CommandService;
import io.c4us.masterbackend.service.DepenseService;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/command")
@RequiredArgsConstructor
public class CommandRessource {

    private final CommandService commandService;
    private final DepenseService depenseService;
    private final io.c4us.masterbackend.securite.Acces acces;

    /** Sans le droit « Voir les ventes de toute l'équipe » : seulement ses propres ventes. */
    private List<Command> visibles(String business, List<Command> commandes) {
        if (acces.peutDans(business, VENTES_HISTORIQUE)) return commandes;
        String moi = io.c4us.masterbackend.securite.Appelant.id().orElse("");
        return commandes.stream().filter(c -> moi.equals(c.getUserId())).toList();
    }

    /**
     * ENDPOINT DE SYNCHRONISATION (Crucial pour Flutter)
     * Permet de récupérer les commandes passées par d'autres tablettes/utilisateurs
     */
    @GetMapping("/sync/{codeStructure}")
    public ResponseEntity<List<Command>> syncCommands(
            @PathVariable String codeStructure,
            @RequestParam(value = "lastSync", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime lastSync) {

        acces.membre(codeStructure);
        acces.abonnement(codeStructure);
        return ResponseEntity.ok(visibles(codeStructure, commandService.getCommandsUpdates(codeStructure, lastSync)));
    }

    // POST : Créer une nouvelle commande (ID généré par Flutter)
    @PostMapping
    public ResponseEntity<Command> createCommand(@RequestBody CommandDto commandDto) {
        acces.droit(commandDto.getCodeStructure(), CAISSE, VENTE_CREDIT);
        // Une vente faite hors connexion avant l'expiration reste acceptée quand elle arrive après
        acces.abonnementAu(commandDto.getCodeStructure(), io.c4us.masterbackend.service.CommandService.dateDeVente(commandDto.getOrderDate()));
        // Ce log DOIT apparaître dans votre console IDE si l'appel arrive
        System.out.println(
                ">>> APPEL RECU : Commande ID " + commandDto.getId() + " pour " + commandDto.getCustomerName());

        try {
            Command savedCommand = commandService.createCommand(commandDto);
            return new ResponseEntity<>(savedCommand, HttpStatus.CREATED);
        } catch (Exception e) {
            System.err.println(">>> ERREUR SERVICE : " + e.getMessage());
            return new ResponseEntity<>(null, HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @GetMapping
    public List<Command> getAllCommand() {
        acces.interdit();
        return commandService.findAllCommand();
    }

    // Changement de Long vers String pour l'ID UUID
    @GetMapping("/{id}")
    public Command getOrderById(@PathVariable String id) {
        acces.commande(id);
        acces.abonnementDeCommande(id);
        return commandService.findCommandById(id);
    }

    @PutMapping("/{id}/status")
    public Command updateOrderStatus(@PathVariable String id, @RequestBody String newStatus) {
        acces.interdit(); // contournait les règles d'annulation ; aucune application ne l'utilise
        return commandService.updateStatus(id, newStatus);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteOrder(@PathVariable String id) {
        acces.interdit(); // une vente s'annule, elle ne se supprime pas
        commandService.deleteOrder(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/structure/{codeStructure}")
    public List<Command> getCommandsByStructure(@PathVariable String codeStructure) {
        acces.membre(codeStructure);
        acces.abonnement(codeStructure);
        return visibles(codeStructure, commandService.findCommandsByStructure(codeStructure));
    }

    @GetMapping("/dashboard/summary")
    public ResponseEntity<Map<String, Double>> getSummary(@RequestParam Date date, @RequestParam String code) {
        // Tableau de bord ou mini tableau de bord (téléphone), chacun selon l'offre et le profil
        acces.fonctionnalite(code, TABLEAU_BORD, MINI_TABLEAU_BORD);
        Double totalDepenses = depenseService.getSumByDate(date, code);
        Double totalCommandes = commandService.getSumByDate(date, code);

        Map<String, Double> summary = new HashMap<>();
        summary.put("totalDepenses", totalDepenses != null ? totalDepenses : 0.0);
        summary.put("totalCommandes", totalCommandes != null ? totalCommandes : 0.0);
        summary.put("benefice",
                (totalCommandes != null ? totalCommandes : 0.0) - (totalDepenses != null ? totalDepenses : 0.0));

        return ResponseEntity.ok(summary);
    }

    @GetMapping("/stats/payment-methods")
    public ResponseEntity<Map<String, Double>> getPaymentStats(
            @RequestParam java.sql.Date date,
            @RequestParam String code) {
        // Tableau de bord ou mini tableau de bord (téléphone), chacun selon l'offre et le profil
        acces.fonctionnalite(code, TABLEAU_BORD, MINI_TABLEAU_BORD);
        return ResponseEntity.ok(commandService.getSumByPaymentMethod(date, code));
    }

    @PutMapping("/{id}/cancel")
    public ResponseEntity<Command> cancelCommand(@PathVariable String id,
            @RequestBody(required = false) java.util.Map<String, String> corps) {
        // Qui annule : la personne connectée (jeton), pas un identifiant envoyé dans la requête
        String userId = io.c4us.masterbackend.securite.Appelant.acteur(corps == null ? null : corps.get("userId"));
        acces.commande(id);
        acces.abonnementDeCommande(id);
        Command updatedCommand = commandService.cancelOrder(id, userId);
        return ResponseEntity.ok(updatedCommand);
    }

    /** Articles modifiés : la vendeuse tant que la commande n'est pas validée, le caissier toujours. */
    @PutMapping("/{id}/modifier")
    public ResponseEntity<Command> modifierCommande(@PathVariable String id, @RequestBody CommandDto corps) {
        String userId = io.c4us.masterbackend.securite.Appelant.acteur(corps.getUserId());
        acces.commande(id);
        acces.abonnementDeCommande(id);
        return ResponseEntity.ok(commandService.modifier(id, corps.getItems(), userId));
    }

        /** Le caissier confirme avoir rendu au client la somme due après une modification. */
    @PutMapping("/{id}/restitue")
    public ResponseEntity<Command> restituer(@PathVariable String id,
            @RequestBody(required = false) java.util.Map<String, String> corps) {
        String userId = io.c4us.masterbackend.securite.Appelant.acteur(corps == null ? null : corps.get("userId"));
        acces.commande(id);
        acces.abonnementDeCommande(id);
        return ResponseEntity.ok(commandService.restituer(id, userId));
    }

        @PutMapping("/settle/{id}")
    public ResponseEntity<Command> settleCredit(@PathVariable String id, @RequestBody SettleCreditDto dto) {
        acces.commande(id);
        acces.abonnementDeCommande(id);
        Command updatedCommand = commandService.settleCredit(
                id,
                dto.getAmountPaid(),
                dto.getPaymentMethod(),
                dto.getUserId(),
                dto.getCodeValidation());
        System.out.println(">>> REQUETE SETTLE RECUE : ID=" + id + ", Montant=" + dto.getAmountPaid());
        return ResponseEntity.ok(updatedCommand);
    }

    @GetMapping("/structure/{codeStructure}/sales-by-user")
    public ResponseEntity<List<UserSalesDto>> getSalesByUser(@PathVariable String codeStructure) {
        // Tableau de bord ou mini tableau de bord (téléphone), chacun selon l'offre et le profil
        acces.fonctionnalite(codeStructure, TABLEAU_BORD, MINI_TABLEAU_BORD);
        try {
            List<UserSalesDto> stats = commandService.getSalesByUserForStructure(codeStructure);
            return ResponseEntity.ok(stats);
        } catch (Exception e) {
            System.err.println(">>> ERREUR STATS AGENTS : " + e.getMessage());
            return new ResponseEntity<>(null, HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @GetMapping("/structure/{codeStructure}/monthly-daily-sales")
public ResponseEntity<Map<String, Double>> getMonthlyDailySales(
        @PathVariable String codeStructure,
        @RequestParam String period) { // period sera au format "YYYY-MM" (ex: "2026-07")
    
    // Tableau de bord ou mini tableau de bord (téléphone), chacun selon l'offre et le profil
    acces.fonctionnalite(codeStructure, TABLEAU_BORD, MINI_TABLEAU_BORD);
    Map<String, Double> salesData = commandService.getDailySalesForMonth(codeStructure, period);
    return ResponseEntity.ok(salesData);
}
}