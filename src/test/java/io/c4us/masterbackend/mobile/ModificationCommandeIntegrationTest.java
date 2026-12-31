package io.c4us.masterbackend.mobile;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.Product;
import io.c4us.masterbackend.domain.ReglementCommande;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.domain.UserStructure;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.repo.CommandRepo;
import io.c4us.masterbackend.repo.ProductRepo;
import io.c4us.masterbackend.repo.ReglementCommandeRepo;
import io.c4us.masterbackend.repo.StructureRepo;
import io.c4us.masterbackend.repo.UserStructureRepo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Modification d'une commande : la vendeuse modifie la sienne tant qu'elle n'est pas validée, le caissier
 * toujours ; le stock suit, la différence est à encaisser ou à rendre.
 */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class ModificationCommandeIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired StructureRepo structures;
    @Autowired AppUserRepo users;
    @Autowired UserStructureRepo membres;
    @Autowired CommandRepo commandes;
    @Autowired ProductRepo produits;
    @Autowired ReglementCommandeRepo reglements;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @MockitoBean JavaMailSender mailSender;

    private final List<String> crees = new ArrayList<>();

    @Test
    void vendeuseAvantValidationPuisCaissierSeul() throws Exception {
        Structure nouvelle = new Structure();
        nouvelle.setNomStructure("Boutique modif " + UUID.randomUUID());
        nouvelle.setCodeStructure("M" + UUID.randomUUID().toString().substring(0, 5));
        final Structure s = structures.save(nouvelle);
        AppUser caissier = membre(s, "Caissier", "Gérant");
        AppUser vendeuse = membre(s, "Vendeuse", "Vente sans caisse " + UUID.randomUUID().toString().substring(0, 4));
        AppUser autre = membre(s, "Autre", "Vente sans caisse " + UUID.randomUUID().toString().substring(0, 4));
        Product biere = produit(s, "Bière", 1000, 50);
        Product soda = produit(s, "Soda", 500, 50);
        try {
            // 2 bières à crédit (2000) : stock 48
            String cmd = commande(s, vendeuse, biere, 2);
            assertThat(stock(biere)).isEqualTo(48);

            // la vendeuse la modifie : 3 bières + 2 sodas = 4000 ; le stock suit
            modifier(cmd, vendeuse, List.of(ligne(biere, 3), ligne(soda, 2))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("PENDING"))
                    .andExpect(jsonPath("$.totalCredit").value(4000.0))
                    .andExpect(jsonPath("$.items.length()").value(2))
                    .andExpect(jsonPath("$.modifieeParNom").value(vendeuse.getUserName()))
                    .andExpect(jsonPath("$.nombreModifications").value(1));
            assertThat(stock(biere)).isEqualTo(47);
            assertThat(stock(soda)).isEqualTo(48);

            // une autre vendeuse : refusé
            modifier(cmd, autre, List.of(ligne(biere, 1))).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Vous ne pouvez modifier que vos propres commandes."));
            // aucun article : refusé (on annule plutôt)
            modifier(cmd, vendeuse, List.of()).andExpect(status().isBadRequest());

            // le prix déjà pratiqué est gardé même si le catalogue change
            Product aJour = produits.findById(biere.getId()).orElseThrow();
            aJour.setProductPrice(1200.0);
            produits.save(aJour);
            modifier(cmd, caissier, List.of(ligne(biere, 3), ligne(soda, 2))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCredit").value(4000.0));

            // validée par le caissier : la vendeuse ne peut plus la modifier
            regler(cmd, caissier, 4000);
            modifier(cmd, vendeuse, List.of(ligne(biere, 1))).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Commande déjà validée : seul le caissier peut la modifier."));

            // le caissier ajoute un soda : 500 restent à encaisser
            modifier(cmd, caissier, List.of(ligne(biere, 3), ligne(soda, 3))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("PENDING"))
                    .andExpect(jsonPath("$.totalAmount").value(4000.0))
                    .andExpect(jsonPath("$.totalCredit").value(500.0));
            assertThat(stock(soda)).isEqualTo(47);

            // il retire 2 bières : total 2500 < 4000 payés → 1500 rendus, réglée
            modifier(cmd, caissier, List.of(ligne(biere, 1), ligne(soda, 3))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.totalAmount").value(2500.0))
                    .andExpect(jsonPath("$.totalCredit").value(0.0))
                    .andExpect(jsonPath("$.montantARestituer").value(1500.0))
                    .andExpect(jsonPath("$.nombreModifications").value(4));
            assertThat(stock(biere)).isEqualTo(49);
            List<ReglementCommande> r = reglements.findAll().stream().filter(x -> cmd.equals(x.getCommandId())).toList();
            assertThat(r).extracting(ReglementCommande::getMontant).containsExactlyInAnyOrder(4000.0, -1500.0);

            // il remet un soda : les 500 viennent de la somme pas encore rendue, rien à encaisser
            modifier(cmd, caissier, List.of(ligne(biere, 1), ligne(soda, 4))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.totalAmount").value(3000.0))
                    .andExpect(jsonPath("$.totalCredit").value(0.0))
                    .andExpect(jsonPath("$.montantARestituer").value(1000.0));

            // argent rendu : seul le caissier le confirme
            restituer(cmd, vendeuse).andExpect(status().isBadRequest());
            restituer(cmd, caissier).andExpect(status().isOk())
                    .andExpect(jsonPath("$.montantARestituer").value(0.0))
                    .andExpect(jsonPath("$.restitueParNom").value(caissier.getUserName()));

            // validée un jour précédent : plus modifiable, même par le caissier
            jdbc.update("update commands set order_date = order_date - interval '1 day' where id = ?", cmd);
            modifier(cmd, caissier, List.of(ligne(biere, 2))).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Commande validée un jour précédent : elle ne peut plus être modifiée."));
            // non validée d'un jour précédent : la vendeuse peut encore la modifier
            String hier = commande(s, vendeuse, biere, 1);
            jdbc.update("update commands set order_date = order_date - interval '1 day' where id = ?", hier);
            modifier(hier, vendeuse, List.of(ligne(biere, 2))).andExpect(status().isOk());

            // annulée : plus modifiable par personne
            mvc.perform(put("/command/" + cmd + "/cancel").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("userId", caissier.getId())))).andExpect(status().isOk());
            modifier(cmd, caissier, List.of(ligne(biere, 1))).andExpect(status().isBadRequest());
        } finally {
            reglements.findAll().stream().filter(x -> s.getIdStructure().equals(x.getStructureId())).forEach(reglements::delete);
            commandes.findByCodeStructure(s.getIdStructure()).forEach(commandes::delete);
            produits.deleteById(biere.getId());
            produits.deleteById(soda.getId());
            membres.findAll().stream().filter(m -> m.getUser() != null && crees.contains(m.getUser().getId())).forEach(membres::delete);
            crees.forEach(users::deleteById);
        }
    }

    private ResultActions restituer(String cmd, AppUser u) throws Exception {
        return mvc.perform(put("/command/" + cmd + "/restitue").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("userId", u.getId()))));
    }

    private double stock(Product p) {
        return produits.findById(p.getId()).orElseThrow().getProductQte();
    }

    private Map<String, Object> ligne(Product p, int quantite) {
        return Map.of("productId", p.getId(), "productName", p.getProductName(), "quantity", quantite, "unitPrice", p.getProductPrice());
    }

    private ResultActions modifier(String cmd, AppUser u, List<Map<String, Object>> lignes) throws Exception {
        Map<String, Object> corps = new HashMap<>();
        corps.put("userId", u.getId());
        corps.put("items", lignes);
        return mvc.perform(put("/command/" + cmd + "/modifier").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(corps)));
    }

    private Product produit(Structure s, String nom, double prix, double quantite) {
        Product p = new Product();
        p.setProductName(nom + " " + UUID.randomUUID().toString().substring(0, 4));
        p.setProductPrice(prix);
        p.setProductQte(quantite);
        p.setCodeStructure(s.getIdStructure());
        return produits.save(p);
    }

    private AppUser membre(Structure s, String nom, String profil) {
        AppUser u = new AppUser();
        u.setUserName(nom + " " + UUID.randomUUID().toString().substring(0, 4));
        u.setUserPhone("7" + String.valueOf(System.nanoTime()).substring(5));
        u.setUserProfile(profil);
        u = users.save(u);
        crees.add(u.getId());
        UserStructure us = new UserStructure();
        us.setUser(u);
        us.setStructure(s);
        us.setRoleInStructure("USER");
        membres.save(us);
        return u;
    }

    private String commande(Structure s, AppUser vendeur, Product p, int quantite) throws Exception {
        String id = "CMD-" + UUID.randomUUID();
        Map<String, Object> c = new HashMap<>();
        c.put("id", id);
        c.put("paymentMethod", "PENDING");
        c.put("codeStructure", s.getIdStructure());
        c.put("totalAmount", p.getProductPrice() * quantite);
        c.put("userId", vendeur.getId());
        c.put("userName", vendeur.getUserName());
        c.put("items", List.of(ligne(p, quantite)));
        mvc.perform(post("/command").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(c)))
                .andExpect(status().is2xxSuccessful());
        return id;
    }

    private void regler(String cmd, AppUser u, double montant) throws Exception {
        Map<String, Object> d = new HashMap<>();
        d.put("amountPaid", montant);
        d.put("paymentMethod", "Espèces");
        d.put("userId", u.getId());
        mvc.perform(put("/command/settle/" + cmd).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(d)))
                .andExpect(status().isOk());
    }
}
