package io.c4us.masterbackend.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.domain.UserStructure;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.repo.CommandRepo;
import io.c4us.masterbackend.repo.StructureRepo;
import io.c4us.masterbackend.repo.UserStructureRepo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Code QR du caissier : le vendeur fait passer sa commande à « réglée » en le scannant, même hors connexion. */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class CodeValidationIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired StructureRepo structures;
    @Autowired AppUserRepo users;
    @Autowired UserStructureRepo membres;
    @Autowired CommandRepo commandes;
    @Autowired PasswordEncoder encodeur;
    @MockitoBean JavaMailSender mailSender;

    private final List<String> crees = new ArrayList<>();

    @Test
    void leVendeurFaitReglerSaCommandeAvecLeQrDuCaissier() throws Exception {
        Structure s = new Structure();
        s.setNomStructure("Boutique QR " + UUID.randomUUID());
        s.setCodeStructure("Q" + UUID.randomUUID().toString().substring(0, 5));
        s = structures.save(s);
        AppUser caissier = membre(s, "Caissière", "Gérant");
        AppUser vendeur = membre(s, "Vendeur", "Vente sans caisse " + UUID.randomUUID().toString().substring(0, 4));
        try {
            // QR réservé aux profils qui encaissent
            mvc.perform(get("/user/" + vendeur.getId() + "/code-validation")).andExpect(status().isBadRequest());
            String code = json.readTree(mvc.perform(get("/user/" + caissier.getId() + "/code-validation"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("code").asText();
            assertThat(code).startsWith("PKB1:" + caissier.getId() + ":");
            // même code au second appel
            mvc.perform(get("/user/" + caissier.getId() + "/code-validation")).andExpect(jsonPath("$.code").value(code));

            // le téléphone du vendeur reçoit l'empreinte et vérifie le secret sans connexion
            JsonNode v = json.readTree(mvc.perform(get("/user/structure/" + s.getIdStructure() + "/validateurs"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            assertThat(v).hasSize(1);
            assertThat(v.get(0).get("userId").asText()).isEqualTo(caissier.getId());
            assertThat(encodeur.matches(code.split(":", 3)[2], v.get(0).get("empreinte").asText())).isTrue();
            assertThat(v.toString()).doesNotContain(code.split(":", 3)[2]);

            // commande validée par QR : réglée, encaissée par le caissier, vente au vendeur
            String cmd = commande(s, vendeur);
            regler(cmd, vendeur.getId(), code)
                    .andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.reglePar").value(caissier.getId()))
                    .andExpect(jsonPath("$.regleParNom").value(caissier.getUserName()))
                    .andExpect(jsonPath("$.userId").value(vendeur.getId()))
                    .andExpect(jsonPath("$.valideParQr").value(true))
                    .andExpect(jsonPath("$.validationSignalee").value(false));

            // nouveau code : l'ancien, scanné hors connexion, est enregistré mais signalé
            mvc.perform(post("/user/" + caissier.getId() + "/code-validation")).andExpect(status().isOk());
            String cmd2 = commande(s, vendeur);
            regler(cmd2, vendeur.getId(), code)
                    .andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.validationSignalee").value(true));

            // caissier qui règle lui-même : noté comme encaisseur, sans QR
            String cmd3 = commande(s, vendeur);
            regler(cmd3, caissier.getId(), null)
                    .andExpect(jsonPath("$.reglePar").value(caissier.getId()))
                    .andExpect(jsonPath("$.valideParQr").value(false));
        } finally {
            commandes.findByCodeStructure(s.getIdStructure()).forEach(commandes::delete);
            membres.findAll().stream().filter(m -> m.getUser() != null && crees.contains(m.getUser().getId())).forEach(membres::delete);
            crees.forEach(users::deleteById);
        }
    }

    @Test
    void leVendeurAnnuleSaCommandeTantQuElleNEstPasValidee() throws Exception {
        Structure s = new Structure();
        s.setNomStructure("Boutique annulation " + UUID.randomUUID());
        s.setCodeStructure("A" + UUID.randomUUID().toString().substring(0, 5));
        s = structures.save(s);
        AppUser gerant = membre(s, "Gérante", "Gérant");
        AppUser vendeur = membre(s, "Vendeur", "Vente sans caisse " + UUID.randomUUID().toString().substring(0, 4));
        AppUser autre = membre(s, "Autre vendeur", "Vente sans caisse " + UUID.randomUUID().toString().substring(0, 4));
        try {
            // sa commande non validée : annulée, avec la trace
            String cmd = commande(s, vendeur);
            annuler(cmd, vendeur.getId()).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"))
                    .andExpect(jsonPath("$.annuleeParNom").value(vendeur.getUserName()));
            annuler(cmd, vendeur.getId()).andExpect(status().isOk());   // deuxième envoi (synchro) sans erreur

            // la commande d'un autre : refusée
            String cmd2 = commande(s, vendeur);
            annuler(cmd2, autre.getId()).andExpect(status().isBadRequest());

            // payée : refusée au vendeur, acceptée pour le gérant
            regler(cmd2, gerant.getId(), null);
            annuler(cmd2, vendeur.getId()).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Commande déjà payée : seul le gérant peut l'annuler."));
            // profil « Vente » par défaut : pas d'annulation d'une vente validée
            AppUser vente = membre(s, "Vendeuse", "Vente");
            annuler(cmd2, vente.getId()).andExpect(status().isBadRequest());
            // sans identité (anciennes applications) : vente validée refusée
            mvc.perform(put("/command/" + cmd2 + "/cancel")).andExpect(status().isBadRequest());
            annuler(cmd2, gerant.getId()).andExpect(status().isOk())
                    .andExpect(jsonPath("$.annuleePar").value(gerant.getId()));
            // sans identité : une commande non validée reste annulable
            String cmd3 = commande(s, vendeur);
            mvc.perform(put("/command/" + cmd3 + "/cancel")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CANCELLED"));
        } finally {
            commandes.findByCodeStructure(s.getIdStructure()).forEach(commandes::delete);
            membres.findAll().stream().filter(m -> m.getUser() != null && crees.contains(m.getUser().getId())).forEach(membres::delete);
            crees.forEach(users::deleteById);
        }
    }

    private org.springframework.test.web.servlet.ResultActions annuler(String cmd, String userId) throws Exception {
        return mvc.perform(put("/command/" + cmd + "/cancel").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("userId", userId))));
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

    private String commande(Structure s, AppUser vendeur) throws Exception {
        String id = "CMD-" + UUID.randomUUID();
        Map<String, Object> c = new HashMap<>();
        c.put("id", id);
        c.put("customerName", "Awa");
        c.put("paymentMethod", "PENDING");
        c.put("codeStructure", s.getIdStructure());
        c.put("totalAmount", 5000);
        c.put("userId", vendeur.getId());
        c.put("userName", vendeur.getUserName());
        c.put("items", List.of(Map.of("productName", "Article", "quantity", 1, "unitPrice", 5000)));
        mvc.perform(post("/command").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(c)))
                .andExpect(status().is2xxSuccessful());
        return id;
    }

    private org.springframework.test.web.servlet.ResultActions regler(String cmd, String userId, String code) throws Exception {
        Map<String, Object> d = new HashMap<>();
        d.put("amountPaid", 5000);
        d.put("paymentMethod", "Espèces");
        d.put("userId", userId);
        if (code != null) d.put("codeValidation", code);
        return mvc.perform(put("/command/settle/" + cmd).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(d)))
                .andExpect(status().isOk());
    }
}
