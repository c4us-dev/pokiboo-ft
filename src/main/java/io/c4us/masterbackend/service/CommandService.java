package io.c4us.masterbackend.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.c4us.masterbackend.DTOs.CommandDto;
import io.c4us.masterbackend.DTOs.UserSalesDto;
import io.c4us.masterbackend.config.EmailService;
import io.c4us.masterbackend.constant.Fonctionnalite;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.Command;
import io.c4us.masterbackend.domain.CommandLine;
import io.c4us.masterbackend.domain.ReglementCommande;
import io.c4us.masterbackend.exception.ResourceNotFoundException;
import io.c4us.masterbackend.repo.CommandRepo;
import io.c4us.masterbackend.repo.ProductRepo;
import io.c4us.masterbackend.repo.ReglementCommandeRepo;
import io.c4us.masterbackend.repo.StructureRepo;
import io.c4us.masterbackend.domain.Product;
import io.c4us.masterbackend.domain.Structure;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@Slf4j
@jakarta.transaction.Transactional(rollbackOn = Exception.class)
@RequiredArgsConstructor
public class CommandService {

    private final CommandRepo commandRepo;
    private final ProductRepo productRepo;
    private final StructureRepo structureRepo;
    private final FideliteService fidelite;
    private final CodeValidationService codesValidation;
    private final io.c4us.masterbackend.repo.AppUserRepo utilisateurs;
    private final EmailService emailService;
    private final ProfilService profils;
    private final ProfilParBusiness parBusiness;
    private final ReglementCommandeRepo reglements;

    // --- CRÉATION & LOGIQUE MÉTIER ---

    // Transactionnel : si l'enregistrement échoue, le stock et les points ne sont pas modifiés
    // (sinon chaque nouvel essai de l'application retirait le stock une fois de plus).
    @Transactional
    public Command createCommand(CommandDto commandDto) {
        log.info("Réception d'une commande avec l'ID: {}", commandDto.getId());

        // 1. VERIFICATION D'EXISTENCE (Idempotence)
        Optional<Command> existing = commandRepo.findById(commandDto.getId());
        if (existing.isPresent()) {
            log.warn("La commande {} existe déjà. Ignorer l'insertion.", commandDto.getId());
            return existing.get();
        }

        // 2. MAPPING DTO -> ENTITY
        Command command = new Command();
        command.setId(commandDto.getId());
        command.setVersion(0L);

        command.setCustomerName(commandDto.getCustomerName());
        command.setCustomerNum(commandDto.getCustomerNum());
        command.setCodeStructure(commandDto.getCodeStructure());
        command.setPaymentMethod(commandDto.getPaymentMethod());
        command.setUserId(commandDto.getUserId());
        command.setUserName(commandDto.getUserName());
        command.setLastUpdated(LocalDateTime.now());
        command.setOrderDate(dateDeVente(commandDto.getOrderDate()));

        // 3. GESTION DES LIGNES
        if (commandDto.getItems() != null) {
            for (var itemDto : commandDto.getItems()) {
                CommandLine line = new CommandLine();
                line.setProductId(itemDto.getProductId());
                line.setProductName(itemDto.getProductName());
                line.setQuantity(itemDto.getQuantity());
                line.setUnitPrice(itemDto.getUnitPrice());
                line.setCodeStructure(commandDto.getCodeStructure());

                command.addLigneCommande(line);

                updateStockAndCheckAlert(
                        itemDto.getProductId(),
                        itemDto.getProductName(),
                        itemDto.getQuantity(),
                        commandDto.getCodeStructure());
            }
        }

        // 4. CONFIGURATION DES MONTANTS (Crédit vs Cash)
        configurerMontants(command, commandDto);

        // Infos du client gardées seulement si l'admin a activé leur collecte pour ce business
        // (protège aussi contre les anciennes versions des applications qui les envoient toujours).
        if (!collecteClient(commandDto.getCodeStructure())) {
            command.setCustomerNum(null);
            command.setCustomerName(null);
        }

        // 5. FIDÉLITÉ : client de la boutique (créé au besoin), points sur le montant payé, ristourne du vendeur
        fidelite.client(command.getCustomerNum(), command.getCustomerName(), commandDto.getCodeStructure())
                .ifPresent(client -> crediterPoints(command, client, command.getTotalAmount()));
        // Ristourne sur ce qui est payé à la vente ; la partie à crédit en donne au fur et à mesure des règlements
        double taux = fidelite.tauxRistourne(commandDto.getCodeStructure());
        command.setTauxRistourne(taux);
        command.setRistourne(ristourneSur(valeur(command.getTotalAmount()), taux));
        command.setRistourneReglements(0.0);
        command.setRistourneSurEncaisse(true);

        // 6. SAUVEGARDE
        try {
            Command saved = commandRepo.saveAndFlush(command);
            log.info("✅ Commande enregistrée avec succès: {}", saved.getId());
            return saved;
        } catch (Exception e) {
            log.error("❌ Erreur lors de l'enregistrement SQL: {}", e.getMessage());
            throw e;
        }
    }

    /** Points gagnés pour {@code montantPaye}, ajoutés au client et notés sur la vente (pour l'annulation). */
    private void crediterPoints(Command command, io.c4us.masterbackend.domain.Customer client, Double montantPaye) {
        double points = fidelite.points(command.getCodeStructure(), valeur(montantPaye));
        if (points <= 0) return;
        fidelite.crediter(client, points);
        command.setPointsAttribues(valeur(command.getPointsAttribues()) + points);
        log.info("⭐ {} point(s) pour le client {} (boutique {})", points, client.getNumCust(), command.getCodeStructure());
    }

    private static double valeur(Double d) {
        return d == null ? 0 : d;
    }

    private static double ristourneSur(double montant, double taux) {
        return Math.round(montant * taux) / 100.0;
    }

    /**
     * Garde la trace du règlement et ajoute au vendeur la ristourne sur le montant réglé, au taux de la vente.
     * Les ventes d'avant ce changement avaient déjà leur ristourne sur la partie à crédit : rien n'est ajouté.
     */
    private void enregistrerReglement(Command command, double montant, String regleParId) {
        if (montant <= 0) return;
        double r = Boolean.TRUE.equals(command.getRistourneSurEncaisse()) ? ristourneSur(montant, valeur(command.getTauxRistourne())) : 0;
        if (r > 0) {
            command.setRistourne(Math.round((valeur(command.getRistourne()) + r) * 100) / 100.0);
            command.setRistourneReglements(Math.round((valeur(command.getRistourneReglements()) + r) * 100) / 100.0);
        }
        ReglementCommande reglement = new ReglementCommande();
        reglement.setId(java.util.UUID.randomUUID().toString());
        reglement.setCommandId(command.getId());
        reglement.setStructureId(command.getCodeStructure());
        reglement.setVendeurId(command.getUserId());
        reglement.setVendeurNom(command.getUserName());
        reglement.setMontant(montant);
        reglement.setRistourne(r);
        reglement.setTauxRistourne(valeur(command.getTauxRistourne()));
        reglement.setRegleParId(command.getReglePar() != null ? command.getReglePar() : regleParId);
        reglement.setDateReglement(LocalDateTime.now());
        reglements.save(reglement);
    }

    private void configurerMontants(Command command, CommandDto dto) {
        String method = dto.getPaymentMethod() != null ? dto.getPaymentMethod().toLowerCase() : "";
        if (method.contains("credit") || method.contains("crédit") || method.contains("pending")
                || method.contains("PENDING ")) {
            command.setTotalAmount(0.0);
            command.setTotalCredit(dto.getTotalAmount());
            command.setStatus("PENDING");
        } else {
            command.setTotalAmount(dto.getTotalAmount());
            command.setTotalCredit(0.0);
            command.setStatus("COMPLETED");
        }
    }

    // --- AUTRES MÉTHODES (Inchangées) ---

    public List<Command> findAllCommand() {
        return commandRepo.findAll();
    }

    public Command findCommandById(String id) {
        return commandRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Command not found with id " + id));
    }

    public List<Command> findCommandsByStructure(String codeStructure) {
        return commandRepo.findByCodeStructure(codeStructure);
    }

    @Transactional
    public Command updateStatus(String id, String newStatus) {
        Command order = findCommandById(id);
        order.setStatus(newStatus);
        order.setLastUpdated(LocalDateTime.now());
        return commandRepo.save(order);
    }

    @Transactional
    public void deleteOrder(String id) {
        if (!commandRepo.existsById(id)) {
            throw new ResourceNotFoundException("Command not found with id " + id);
        }
        commandRepo.deleteById(id);
    }

    @Transactional
    public Command cancelOrder(String commandId) {
        return cancelOrder(commandId, null);
    }

    /**
     * Annulation. Le droit « Annuler une vente » permet d'annuler toute vente ; sans ce droit, un vendeur
     * peut annuler sa propre commande tant qu'elle n'est pas validée (non réglée, rien encaissé).
     * {@code userId} absent (anciennes versions des applications) : seule une commande non validée
     * peut être annulée ; une vente déjà réglée exige de savoir qui annule.
     */
    public Command cancelOrder(String commandId, String userId) {
        Command command = findCommandById(commandId);
        if ("CANCELLED".equals(command.getStatus()))
            return command;

        if (userId != null && !userId.isBlank()) {
            AppUser u = utilisateurs.findById(userId)
                    .orElseThrow(() -> new IllegalArgumentException("Utilisateur inconnu."));
            if (!peutAnnulerToutes(u, command.getCodeStructure())) {
                if (!userId.equals(command.getUserId()))
                    throw new IllegalArgumentException("Vous ne pouvez annuler que vos propres commandes.");
                if (!nonValidee(command))
                    throw new IllegalArgumentException("Commande déjà payée : seul le gérant peut l'annuler.");
            }
            command.setAnnuleePar(u.getId());
            command.setAnnuleeParNom(u.getUserName());
        } else if (!nonValidee(command)) {
            throw new IllegalArgumentException(
                    "Commande déjà validée : mettez l'application à jour pour l'annuler (réservé au gérant).");
        }

        for (CommandLine item : command.getItems()) {
            trouverProduit(item.getProductId(), item.getProductName(), command.getCodeStructure())
                    .ifPresent(product -> {
                        product.setProductQte(product.getProductQte() + item.getQuantity());
                        product.setLastUpdated(LocalDateTime.now());
                        productRepo.save(product);
                    });
        }
        // Points de cette vente retirés au client
        double points = valeur(command.getPointsAttribues());
        if (points > 0) {
            fidelite.client(command.getCustomerNum(), command.getCustomerName(), command.getCodeStructure())
                    .ifPresent(client -> fidelite.crediter(client, -points));
            command.setPointsAttribues(0.0);
        }
        command.setStatus("CANCELLED");
        command.setLastUpdated(LocalDateTime.now());
        return commandRepo.save(command);
    }

    /**
     * Qui peut modifier : tant que la commande n'est pas validée (non réglée, rien encaissé), sa vendeuse
     * et le caissier (droit « Encaisser ») ; une fois validée, seul le caissier, et le jour même de la vente.
     * Renvoie null si c'est permis, sinon la raison du refus.
     */
    public String refusModification(Command command, String userId) {
        if ("CANCELLED".equals(command.getStatus())) return "Commande annulée : elle ne peut plus être modifiée.";
        if (userId == null || userId.isBlank()) return "Mettez l'application à jour pour modifier une commande.";
        boolean caissier = parBusiness.peut(userId, command.getCodeStructure(), Fonctionnalite.CAISSE);
        if (!nonValidee(command) && command.getOrderDate() != null
                && !command.getOrderDate().toLocalDate().equals(LocalDate.now()))
            return caissier ? "Commande validée un jour précédent : elle ne peut plus être modifiée."
                    : "Commande déjà validée : seul le caissier peut la modifier.";
        if (caissier) return null;
        if (!userId.equals(command.getUserId())) return "Vous ne pouvez modifier que vos propres commandes.";
        if (!nonValidee(command)) return "Commande déjà validée : seul le caissier peut la modifier.";
        return null;
    }

    /**
     * Modification des articles d'une commande. Les articles déjà présents gardent leur prix de vente,
     * les nouveaux prennent le prix du catalogue. Le stock suit la différence.
     * Commande validée : si le total monte, la différence reste à encaisser ; s'il baisse sous ce qui a été
     * payé, l'excédent est rendu au client (enregistré comme un règlement négatif, ristourne et points
     * retirés d'autant le jour du remboursement).
     */
    @Transactional
    public Command modifier(String commandId, List<io.c4us.masterbackend.DTOs.CommandLineDTO> lignes, String userId) {
        Command command = findCommandById(commandId);
        String refus = refusModification(command, userId);
        if (refus != null) throw new IllegalArgumentException(refus);
        if (lignes == null || lignes.stream().noneMatch(l -> l.getQuantity() > 0))
            throw new IllegalArgumentException("Une commande garde au moins un article : annulez-la plutôt.");
        String business = command.getCodeStructure();

        // Prix déjà pratiqués dans cette commande, par produit
        Map<String, Double> prixVendus = new HashMap<>();
        for (CommandLine l : command.getItems()) prixVendus.put(cleProduit(l.getProductId(), l.getProductName()), l.getUnitPrice());

        // Quantités avant / après, par produit, pour le stock
        Map<String, double[]> mouvements = new java.util.LinkedHashMap<>();
        Map<String, String[]> noms = new HashMap<>();
        for (CommandLine l : command.getItems()) {
            String k = cleProduit(l.getProductId(), l.getProductName());
            mouvements.computeIfAbsent(k, x -> new double[2])[0] += l.getQuantity();
            noms.put(k, new String[] { l.getProductId(), l.getProductName() });
        }

        List<CommandLine> nouvelles = new ArrayList<>();
        Map<String, CommandLine> parProduit = new java.util.LinkedHashMap<>();
        for (var dto : lignes) {
            if (dto.getQuantity() <= 0) continue;
            String k = cleProduit(dto.getProductId(), dto.getProductName());
            CommandLine existante = parProduit.get(k);
            if (existante != null) { // même produit envoyé deux fois : quantités additionnées
                existante.setQuantity(existante.getQuantity() + dto.getQuantity());
            } else {
                Double prix = prixVendus.get(k);
                Optional<Product> produit = trouverProduit(dto.getProductId(), dto.getProductName(), business);
                if (prix == null) {
                    prix = produit.map(Product::getProductPrice).orElse(null);
                    if (prix == null) throw new IllegalArgumentException("Produit introuvable : " + dto.getProductName());
                }
                CommandLine l = new CommandLine();
                l.setProductId(produit.map(Product::getId).orElse(dto.getProductId()));
                l.setProductName(produit.map(Product::getProductName).orElse(dto.getProductName()));
                l.setQuantity(dto.getQuantity());
                l.setUnitPrice(prix);
                l.setCodeStructure(business);
                parProduit.put(k, l);
                nouvelles.add(l);
                noms.putIfAbsent(k, new String[] { l.getProductId(), l.getProductName() });
            }
            mouvements.computeIfAbsent(k, x -> new double[2])[1] += dto.getQuantity();
        }

        // Stock : ce qui sort en plus est déduit, ce qui est retiré revient
        mouvements.forEach((k, q) -> {
            double ecart = q[1] - q[0];
            if (ecart == 0) return;
            String[] n = noms.get(k);
            if (ecart > 0) {
                updateStockAndCheckAlert(n[0], n[1], ecart, business);
            } else {
                trouverProduit(n[0], n[1], business).ifPresent(p -> {
                    p.setProductQte(valeur(p.getProductQte()) - ecart);
                    p.setLastUpdated(LocalDateTime.now());
                    productRepo.save(p);
                });
            }
        });

        command.getItems().clear();
        for (CommandLine l : nouvelles) command.addLigneCommande(l);

        double total = nouvelles.stream().mapToDouble(l -> l.getQuantity() * l.getUnitPrice()).sum();
        double paye = valeur(command.getTotalAmount());
        double dejaARendre = valeur(command.getMontantARestituer());
        if (total >= paye) {
            double manque = total - paye;
            // Somme pas encore rendue au client : elle couvre d'abord la hausse
            double compense = Math.min(manque, dejaARendre);
            if (compense > 0) {
                command.setTotalAmount(paye + compense);
                command.setMontantARestituer(dejaARendre - compense);
                enregistrerReglement(command, compense, userId);
                manque -= compense;
            }
            command.setTotalCredit(manque);
            command.setStatus(manque > 0 ? "PENDING" : "COMPLETED");
        } else {
            double rendu = paye - total;
            command.setTotalAmount(total);
            command.setTotalCredit(0.0);
            command.setStatus("COMPLETED");
            command.setMontantARestituer(dejaARendre + rendu);
            rembourser(command, rendu, userId);
        }

        AppUser auteur = utilisateurs.findById(userId).orElse(null);
        command.setModifieePar(userId);
        command.setModifieeParNom(auteur != null ? auteur.getUserName() : null);
        command.setModifieeLe(LocalDateTime.now());
        command.setNombreModifications((command.getNombreModifications() == null ? 0 : command.getNombreModifications()) + 1);
        command.setLastUpdated(LocalDateTime.now());
        return commandRepo.save(command);
    }

    /** Le caissier a rendu au client la somme due après une modification. */
    @Transactional
    public Command restituer(String commandId, String userId) {
        Command command = findCommandById(commandId);
        if (userId == null || !parBusiness.peut(userId, command.getCodeStructure(), Fonctionnalite.CAISSE))
            throw new IllegalArgumentException("Seul le caissier peut confirmer que l'argent a été rendu.");
        if (valeur(command.getMontantARestituer()) <= 0) return command;
        command.setMontantARestituer(0.0);
        command.setRestituePar(userId);
        command.setRestitueParNom(utilisateurs.findById(userId).map(AppUser::getUserName).orElse(null));
        command.setRestitueLe(LocalDateTime.now());
        command.setLastUpdated(LocalDateTime.now());
        return commandRepo.save(command);
    }

    private static String cleProduit(String productId, String productName) {
        return productId != null && !productId.isBlank() ? "id:" + productId : "nom:" + (productName == null ? "" : productName.trim().toLowerCase());
    }

    /** Argent rendu au client : règlement négatif, ristourne et points retirés d'autant. */
    private void rembourser(Command command, double montant, String parId) {
        double r = Boolean.TRUE.equals(command.getRistourneSurEncaisse())
                ? ristourneSur(montant, valeur(command.getTauxRistourne()))
                : 0;
        r = Math.min(r, valeur(command.getRistourne()));
        if (r > 0) {
            command.setRistourne(Math.round((valeur(command.getRistourne()) - r) * 100) / 100.0);
            command.setRistourneReglements(Math.round((valeur(command.getRistourneReglements()) - r) * 100) / 100.0);
        }
        ReglementCommande remboursement = new ReglementCommande();
        remboursement.setId(java.util.UUID.randomUUID().toString());
        remboursement.setCommandId(command.getId());
        remboursement.setStructureId(command.getCodeStructure());
        remboursement.setVendeurId(command.getUserId());
        remboursement.setVendeurNom(command.getUserName());
        remboursement.setMontant(-montant);
        remboursement.setRistourne(-r);
        remboursement.setTauxRistourne(valeur(command.getTauxRistourne()));
        remboursement.setRegleParId(parId);
        remboursement.setDateReglement(LocalDateTime.now());
        reglements.save(remboursement);

        double points = Math.min(fidelite.points(command.getCodeStructure(), montant), valeur(command.getPointsAttribues()));
        if (points > 0) {
            fidelite.client(command.getCustomerNum(), command.getCustomerName(), command.getCodeStructure())
                    .ifPresent(client -> fidelite.crediter(client, -points));
            command.setPointsAttribues(valeur(command.getPointsAttribues()) - points);
        }
    }

    public boolean collecteClient(String structureId) {
        return structureId != null && structureRepo.findById(structureId)
                .map(s -> Boolean.TRUE.equals(s.getCollecteClient())).orElse(false);
    }

    /** Droit « Annuler une vente » dans le business de la vente. */
    private boolean peutAnnulerToutes(AppUser u, String business) {
        return parBusiness.peut(u.getId(), business, Fonctionnalite.VENTE_ANNULER);
    }

    /** Commande non réglée, sans rien d'encaissé. */
    static boolean nonValidee(Command c) {
        return "PENDING".equals(c.getStatus()) && valeur(c.getTotalAmount()) <= 0;
    }

    @Transactional
    public Command settleCredit(String commandId, Double amountPaid, String newPaymentMethod) {
        return settleCredit(commandId, amountPaid, newPaymentMethod, null, null);
    }

    /**
     * Règlement d'une commande. {@code userId} : qui l'enregistre (caissier). {@code codeValidation} : code QR
     * du caissier scanné par le vendeur ; le règlement est toujours enregistré (l'argent a été reçu), mais
     * signalé si le code n'est plus valable.
     */
    @Transactional
    public Command settleCredit(String commandId, Double amountPaid, String newPaymentMethod, String userId, String codeValidation) {
        Command command = findCommandById(commandId);
        if (codeValidation != null && !codeValidation.isBlank()) {
            var verif = codesValidation.verifier(codeValidation, command.getCodeStructure());
            command.setValideParQr(true);
            command.setValidationSignalee(verif.map(v -> !v.valide()).orElse(true));
            command.setReglePar(verif.map(v -> v.caissier().getId()).orElse(userId));
            command.setRegleParNom(verif.map(v -> v.caissier().getUserName()).orElse(null));
        } else if (userId != null && !userId.isBlank()) {
            command.setReglePar(userId);
            command.setRegleParNom(utilisateurs.findById(userId).map(u -> u.getUserName()).orElse(null));
            command.setValideParQr(false);
        }

        double currentCredit = (command.getTotalCredit() != null) ? command.getTotalCredit() : 0.0;
        double currentAmount = (command.getTotalAmount() != null) ? command.getTotalAmount() : 0.0;

        if (amountPaid > currentCredit)
            amountPaid = currentCredit;

        command.setTotalCredit(currentCredit - amountPaid);
        command.setTotalAmount(currentAmount + amountPaid);
        command.setPaymentMethod(newPaymentMethod);
        command.setLastUpdated(LocalDateTime.now());

        if (command.getTotalCredit() <= 0) {
            command.setStatus("COMPLETED");
        }

        enregistrerReglement(command, amountPaid, userId);

        // Points sur le montant réglé
        final double regle = amountPaid;
        fidelite.client(command.getCustomerNum(), command.getCustomerName(), command.getCodeStructure())
                .ifPresent(client -> crediterPoints(command, client, regle));

        return commandRepo.save(command);
    }

    public List<Command> getCommandsUpdates(String codeStructure, LocalDateTime lastSync) {
        if (lastSync == null)
            return commandRepo.findByCodeStructure(codeStructure);
        return commandRepo.findByCodeStructureAndLastUpdatedAfter(codeStructure, lastSync);
    }

    public Double getSumByDate(java.sql.Date date, String code) {
        LocalDate localDate = date.toLocalDate();
        LocalDateTime startOfDay = localDate.atStartOfDay();
        LocalDateTime endOfDay = localDate.atTime(23, 59, 59);

        Double sum1 = commandRepo.sumCommandesByDate(startOfDay, endOfDay, code);
        Double sum2 = commandRepo.sumTotalCreditByDate(startOfDay, endOfDay, code);

        return (sum1 != null ? sum1 : 0.0) + (sum2 != null ? sum2 : 0.0);
    }

    public Map<String, Double> getSumByPaymentMethod(java.sql.Date dateSql, String code) {
        java.time.LocalDate date = dateSql.toLocalDate();
        LocalDateTime start = date.atStartOfDay();
        LocalDateTime end = date.atTime(23, 59, 59);

        List<Object[]> results = commandRepo.sumByPaymentMethod(start, end, code);
        Map<String, Double> stats = new HashMap<>();
        for (Object[] row : results) {
            stats.put(row[0] != null ? (String) row[0] : "Inconnu", row[1] != null ? (Double) row[1] : 0.0);
        }
        return stats;
    }

    public List<UserSalesDto> getSalesByUserForStructure(String codeStructure) {
        return commandRepo.getSalesGroupedByUser(codeStructure);
    }

    private void updateStockAndCheckAlert(String productId, String productName, double quantitySold, String codeStructure) {
        trouverProduit(productId, productName, codeStructure).ifPresent(product -> {
            product.setProductQte(product.getProductQte() - quantitySold);
            product.setLastUpdated(LocalDateTime.now());

            double seuil = product.getStockAlert() != null ? product.getStockAlert() : 0.0;
            if (product.getProductQte() <= seuil) {
                String email = emailStructure(codeStructure);
                if (email != null) {
                    emailService.sendStockAlertEmail(email, product.getProductName(), product.getProductQte(), seuil);
                } else {
                    log.debug("Alerte stock {} : pas d'e-mail (adresse absente ou non incluse dans l'offre) pour {}", product.getProductName(), codeStructure);
                }
            }
            productRepo.save(product);
        });
    }

    /** Produit par identifiant (fiable), sinon par nom pour les anciennes lignes sans identifiant. */
    private Optional<Product> trouverProduit(String productId, String productName, String codeStructure) {
        if (productId != null && !productId.isBlank()) {
            Optional<Product> parId = productRepo.findById(productId).filter(p -> !p.isDeleted());
            if (parId.isPresent()) return parId;
        }
        return productRepo.findByProductNameAndCodeStructureAndDeletedFalse(productName, codeStructure);
    }

    /** Email de la structure ; l'application envoie son identifiant ou son code dans codeStructure. */
    /** Adresse où envoyer l'alerte de stock ; aucune si l'offre n'inclut pas les alertes par e-mail. */
    private String emailStructure(String codeStructure) {
        if (codeStructure == null) return null;
        Optional<Structure> s = structureRepo.findById(codeStructure);
        if (s.isEmpty()) s = structureRepo.findByCodeStructure(codeStructure).stream().findFirst();
        return s.filter(x -> Boolean.TRUE.equals(x.getStockAlerte()) && Boolean.TRUE.equals(x.getEmailAlerte()))
                .map(Structure::getEmailStructure).filter(e -> e != null && !e.isBlank()).orElse(null);
    }

    /** Date envoyée par le téléphone (vente hors ligne), bornée pour éviter les dates absurdes. */
    public static LocalDateTime dateDeVente(String brute) {
        LocalDateTime maintenant = LocalDateTime.now();
        if (brute == null || brute.isBlank()) return maintenant;
        LocalDateTime d;
        try {
            d = LocalDateTime.parse(brute);
        } catch (Exception e) {
            try {
                d = java.time.OffsetDateTime.parse(brute).atZoneSameInstant(java.time.ZoneId.systemDefault()).toLocalDateTime();
            } catch (Exception e2) {
                return maintenant;
            }
        }
        if (d.isAfter(maintenant.plusDays(1)) || d.isBefore(maintenant.minusDays(90))) return maintenant;
        return d;
    }

    public Map<String, Double> getDailySalesForMonth(String codeStructure, String yearMonth) {
        Map<String, Double> salesMap = new HashMap<>();

        for (int i = 1; i <= 31; i++) {
            String day = String.format("%02d", i);
            salesMap.put(day, 0.0);
        }

        List<Object[]> results = commandRepo.findDailySalesForMonth(codeStructure, yearMonth);

        for (Object[] row : results) {
            String day = (String) row[0];
            Double total = ((Number) row[1]).doubleValue();
            salesMap.put(day, total);
        }

        return salesMap;
    }
}