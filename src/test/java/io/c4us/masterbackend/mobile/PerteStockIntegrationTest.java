package io.c4us.masterbackend.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.Product;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.domain.UserStructure;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.repo.DepenseRepo;
import io.c4us.masterbackend.repo.ProductRepo;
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

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Perte de stock : la quantité sort du stock et sa valeur au prix d'achat devient une dépense « PERTES ». */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class PerteStockIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired StructureRepo structures;
    @Autowired AppUserRepo users;
    @Autowired UserStructureRepo membres;
    @Autowired ProductRepo produits;
    @Autowired DepenseRepo depenses;
    @MockitoBean JavaMailSender mailSender;

    @Test
    void unePerteSortDuStockDevientUneDepenseEtSAnnule() throws Exception {
        Structure nouvelle = new Structure();
        nouvelle.setNomStructure("Boutique pertes " + UUID.randomUUID());
        nouvelle.setCodeStructure("P" + UUID.randomUUID().toString().substring(0, 5));
        final Structure s = structures.save(nouvelle);
        AppUser gerant = membre(s);
        Product biere = produit(s, "Bière", 1000, 600.0, 10);
        Product soda = produit(s, "Soda", 500, null, 10);
        try {
            // 3 bières cassées : stock 7, dépense 3 × 600 (prix d'achat)
            JsonNode d = lire(perte(biere, 3, "Casse", "Caisse tombée", gerant).andExpect(status().isOk()));
            assertThat(stock(biere)).isEqualTo(7);
            assertThat(d.get("amount").asText()).isEqualTo("1800");
            assertThat(d.get("categorie").asText()).isEqualTo("PERTES");
            assertThat(d.get("intitule").asText()).contains("Casse").contains("3 × Bière").contains("Caisse tombée");
            assertThat(d.get("createdBy").asText()).isEqualTo(gerant.getId());

            // sans prix d'achat : valeur au prix de vente
            JsonNode d2 = lire(perte(soda, 2, "Périmé", null, gerant).andExpect(status().isOk()));
            assertThat(d2.get("amount").asText()).isEqualTo("1000");

            // plus que le stock, ou quantité nulle : refusé, rien ne change
            perte(biere, 8, "Vol / manquant", null, gerant).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("La perte dépasse le stock actuel (7)."));
            perte(biere, 0, "Casse", null, gerant).andExpect(status().isBadRequest());
            assertThat(stock(biere)).isEqualTo(7);

            // supprimer la dépense remet la quantité en stock
            mvc.perform(delete("/depense/" + d.get("id").asLong())).andExpect(status().isNoContent());
            assertThat(stock(biere)).isEqualTo(10);
            assertThat(depenses.findById(d.get("id").asLong())).isEmpty();
            depenses.deleteById(d2.get("id").asLong());
        } finally {
            produits.deleteById(biere.getId());
            produits.deleteById(soda.getId());
            users.deleteById(gerant.getId());
        }
    }

    private ResultActions perte(Product p, double quantite, String motif, String note, AppUser u) throws Exception {
        Map<String, Object> corps = new HashMap<>();
        corps.put("productId", p.getId());
        corps.put("quantity", quantite);
        corps.put("motif", motif);
        corps.put("note", note);
        corps.put("userId", u.getId());
        return mvc.perform(post("/product/perte").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(corps)));
    }

    private JsonNode lire(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private double stock(Product p) {
        return produits.findById(p.getId()).orElseThrow().getProductQte();
    }

    private Product produit(Structure s, String nom, double prix, Double achat, double quantite) {
        Product p = new Product();
        p.setProductName(nom);
        p.setProductPrice(prix);
        p.setPrixAchat(achat);
        p.setProductQte(quantite);
        p.setCodeStructure(s.getIdStructure());
        return produits.save(p);
    }

    private AppUser membre(Structure s) {
        AppUser u = new AppUser();
        u.setUserName("Gérant " + UUID.randomUUID().toString().substring(0, 4));
        u.setUserPhone("7" + String.valueOf(System.nanoTime()).substring(5));
        u.setUserProfile("Gérant");
        u = users.save(u);
        UserStructure us = new UserStructure();
        us.setUser(u);
        us.setStructure(s);
        us.setRoleInStructure("USER");
        membres.save(us);
        return u;
    }
}
