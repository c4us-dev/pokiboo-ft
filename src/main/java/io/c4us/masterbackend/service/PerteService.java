package io.c4us.masterbackend.service;

import io.c4us.masterbackend.domain.Depense;
import io.c4us.masterbackend.domain.Product;
import io.c4us.masterbackend.repo.DepenseRepo;
import io.c4us.masterbackend.repo.ProductRepo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Perte de stock (casse, produit périmé, vol…) : la quantité sort du stock et sa valeur, au prix d'achat
 * (au prix de vente s'il manque), devient une dépense « PERTES ». Supprimer la dépense remet la quantité en stock.
 */
@Service
@RequiredArgsConstructor
public class PerteService {

    public static final String CATEGORIE_PERTES = "PERTES";

    private final ProductRepo produits;
    private final DepenseRepo depenses;

    public record Perte(String productId, Double quantity, String motif, String note, String userId) {}

    @Transactional
    public Depense enregistrer(Perte perte, String userId) {
        Product p = produits.findById(perte.productId() == null ? "" : perte.productId())
                .orElseThrow(() -> new IllegalArgumentException("Produit introuvable."));
        double q = perte.quantity() == null ? 0 : perte.quantity();
        if (q <= 0) throw new IllegalArgumentException("Indiquez la quantité perdue.");
        double stock = p.getProductQte() == null ? 0 : p.getProductQte();
        if (q > stock) throw new IllegalArgumentException("La perte dépasse le stock actuel (" + nombre(stock) + ").");

        double prix = p.getPrixAchat() != null && p.getPrixAchat() > 0 ? p.getPrixAchat()
                : p.getProductPrice() == null ? 0 : p.getProductPrice();
        long montant = Math.round(q * prix);

        p.setProductQte(stock - q);
        p.setLastUpdated(LocalDateTime.now());
        produits.save(p);

        String motif = perte.motif() == null || perte.motif().isBlank() ? "Perte" : perte.motif().trim();
        String note = perte.note() == null || perte.note().isBlank() ? "" : " · " + perte.note().trim();
        Depense d = new Depense();
        d.setCodeStructure(p.getCodeStructure());
        d.setAmount(String.valueOf(montant));
        d.setDateDepense(Date.valueOf(LocalDate.now()));
        d.setIntitule("Perte (" + motif + ") : " + nombre(q) + " × " + p.getProductName() + note);
        d.setCreatedBy(userId);
        d.setCategorie(CATEGORIE_PERTES);
        d.setProduitId(p.getId());
        d.setQuantitePerdue(q);
        return depenses.save(d);
    }

    private static String nombre(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v).replace('.', ',');
    }
}
