package io.c4us.masterbackend.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.c4us.masterbackend.domain.*;
import io.c4us.masterbackend.repo.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Contrôle d'accès côté serveur : membre du business concerné, et droit du profil pour les actions
 * réservées. Deux boutiques A et B ; A a un propriétaire et une vendeuse, B un propriétaire.
 */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class ControleAccesIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired PasswordEncoder encoder;
    @Autowired AppUserRepo users;
    @Autowired StructureRepo structures;
    @Autowired UserStructureRepo membres;
    @Autowired CommandRepo commandes;
    @Autowired CustomerRepo clients;
    @Autowired ProductRepo produits;
    @Autowired DepenseRepo depenses;
    @Autowired ProfilRepo profils;
    @Autowired SubscriptionPlanRepo plans;
    @MockitoBean JavaMailSender mailSender;

    private final List<String> comptes = new ArrayList<>();
    private Structure a, b;
    private AppUser proprioA, vendeuseA, proprioB;
    private String jProprioA, jVendeuseA, jProprioB;
    private Profil vendeur;
    private final List<String> profilsCrees = new ArrayList<>();
    private final List<Structure> creees = new ArrayList<>();
    private final List<SubscriptionPlan> offres = new ArrayList<>();

    @BeforeEach
    void preparer() throws Exception {
        a = boutique("A");
        b = boutique("B");
        // Profil de vendeuse propre au test : vendre, sans voir les ventes de l'équipe
        vendeur = new Profil();
        vendeur.setNom("Vendeuse test " + UUID.randomUUID().toString().substring(0, 6));
        vendeur.setOrdre(50);
        vendeur.setFonctionnalites(new java.util.LinkedHashSet<>(List.of("CAISSE", "VENTE_CREDIT", "STOCK_VOIR")));
        vendeur = profils.save(vendeur);
        proprioA = membre(a, "Proprio A", "Administrateur");
        vendeuseA = membre(a, "Vendeuse A", vendeur.getNom());
        proprioB = membre(b, "Proprio B", "Administrateur");
        jProprioA = jeton(proprioA);
        jVendeuseA = jeton(vendeuseA);
        jProprioB = jeton(proprioB);
    }

    @AfterEach
    void nettoyer() {
        List<Structure> toutes = new ArrayList<>(List.of(a, b));
        toutes.addAll(creees);
        for (Structure s : toutes) {
            String id = s.getIdStructure();
            commandes.findByCodeStructure(id).forEach(commandes::delete);
            depenses.findByCodeStructure(id).forEach(depenses::delete);
            clients.findAll().stream().filter(c -> id.equals(c.getCodeStructure())).forEach(clients::delete);
            produits.findAll().stream().filter(p -> id.equals(p.getCodeStructure())).forEach(produits::delete);
            membres.findByStructure_IdStructureAndDeletedFalse(id).forEach(membres::delete);
            structures.deleteById(id);
        }
        users.deleteAllById(comptes);
        profils.delete(vendeur);
        profils.deleteAllById(profilsCrees);
        plans.deleteAll(offres);
    }

    @Test
    void unEmployeCreeSonPropreBusinessEtEnEstLAdministrateur() throws Exception {
        SubscriptionPlan offre = new SubscriptionPlan();
        offre.setName("Offre test " + UUID.randomUUID().toString().substring(0, 6));
        offre.setNombreBusiness(1);
        offre.setNombreJourSouscription(30);
        offre.setIsActive(true);
        offre.setUserManagement(true); // l'équipe est dans l'offre : le droit vient alors du profil
        offres.add(offre = plans.save(offre));
        String nouveau = "{\"nomStructure\":\"Boutique de la vendeuse\",\"planStructure\":\"" + offre.getName() + "\"}";

        // La vendeuse de A (profil sans « Gérer les business ») crée son business
        JsonNode cree = json.readTree(mvc.perform(avec(post("/structure").param("userId", vendeuseA.getId()), jVendeuseA)
                        .contentType(MediaType.APPLICATION_JSON).content(nouveau))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        Structure c = structures.findById(cree.get("idStructure").asText()).orElseThrow();
        assertThat(cree.get("monProfil").asText()).isEqualTo("Administrateur");
        assertThat(cree.get("mesFonctionnalites").toString()).contains("BUSINESS", "EQUIPE");
        creees.add(c);
        assertThat(membres.findByUser_IdAndStructure_IdStructure(vendeuseA.getId(), c.getIdStructure()).orElseThrow()
                .getProfil()).isEqualTo("Administrateur");
        // Son compte garde son profil : Administrateur dans son business, toujours vendeuse dans A
        assertThat(users.findById(vendeuseA.getId()).orElseThrow().getUserProfile()).isEqualTo(vendeur.getNom());
        mvc.perform(avec(get("/user/users/" + c.getIdStructure()), jVendeuseA)).andExpect(status().isOk());
        mvc.perform(avec(put("/structure/update-plan").param("id", c.getIdStructure()).param("plan", offre.getName()), jVendeuseA))
                .andExpect(status().is(org.hamcrest.Matchers.not(403)));
        mvc.perform(avec(get("/user/users/" + a.getIdStructure()), jVendeuseA)).andExpect(status().isForbidden());

        // On ne renvoie pas un business qu'on ne gère pas (ce serait l'écraser)
        String ecraser = "{\"idStructure\":\"" + a.getIdStructure() + "\",\"nomStructure\":\"Prise\",\"planStructure\":\""
                + offre.getName() + "\"}";
        mvc.perform(avec(post("/structure").param("userId", vendeuseA.getId()), jVendeuseA)
                .contentType(MediaType.APPLICATION_JSON).content(ecraser)).andExpect(status().isForbidden());
        mvc.perform(avec(post("/structure").param("userId", proprioB.getId()), jProprioB)
                .contentType(MediaType.APPLICATION_JSON).content(ecraser)).andExpect(status().isForbidden());
        assertThat(structures.findById(a.getIdStructure()).orElseThrow().getNomStructure()).isEqualTo(a.getNomStructure());

        // Un envoi répété de son propre business ne la rattache pas deux fois
        String renvoi = "{\"idStructure\":\"" + c.getIdStructure() + "\",\"nomStructure\":\"Boutique de la vendeuse\",\"planStructure\":\""
                + offre.getName() + "\"}";
        mvc.perform(avec(post("/structure").param("userId", vendeuseA.getId()), jVendeuseA)
                .contentType(MediaType.APPLICATION_JSON).content(renvoi)).andExpect(status().isCreated());
        assertThat(membres.findByUser_Id(vendeuseA.getId()).stream()
                .filter(l -> c.getIdStructure().equals(l.getStructure().getIdStructure()))).hasSize(1);
    }

    @Test
    void lesDonneesDUnAutreBusinessSontRefusees() throws Exception {
        mvc.perform(avec(get("/product/structure/" + a.getIdStructure()), jProprioB))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Vous n'avez pas accès à ce business."));
        mvc.perform(avec(get("/command/sync/" + a.getIdStructure()), jProprioB)).andExpect(status().isForbidden());
        mvc.perform(avec(get("/structure/" + a.getIdStructure()), jProprioB)).andExpect(status().isForbidden());
        // Désigné par son code plutôt que son identifiant : même règle
        mvc.perform(avec(get("/structure/structure/" + a.getCodeStructure()), jProprioB)).andExpect(status().isForbidden());

        mvc.perform(avec(get("/product/structure/" + a.getIdStructure()), jProprioA)).andExpect(status().isOk());
        mvc.perform(avec(get("/product/structure/" + a.getIdStructure()), jVendeuseA)).andExpect(status().isOk());
        mvc.perform(avec(get("/structure/structure/" + a.getCodeStructure()), jProprioA)).andExpect(status().isOk());
    }

    @Test
    void uneDonneeDesigneeParSonIdentifiantSuitSonBusiness() throws Exception {
        Product p = new Product();
        p.setProductName("Savon " + UUID.randomUUID().toString().substring(0, 4));
        p.setCodeStructure(a.getIdStructure());
        p = produits.save(p);

        mvc.perform(avec(delete("/product/" + p.getId()), jProprioB)).andExpect(status().isForbidden());
        mvc.perform(avec(post("/product/update-stock"), jProprioB).contentType(MediaType.APPLICATION_JSON)
                .content("{\"productId\":\"" + p.getId() + "\",\"deductQuantity\":-5}")).andExpect(status().isForbidden());
        // Membre de A mais sans le droit Gérer le catalogue
        mvc.perform(avec(delete("/product/" + p.getId()), jVendeuseA)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Votre profil ne donne pas accès à « Gérer le catalogue »")));
        mvc.perform(avec(get("/product/" + p.getId()), jVendeuseA)).andExpect(status().isOk());
        assertThat(produits.findById(p.getId()).orElseThrow().isDeleted()).isFalse();
    }

    @Test
    void lesActionsReserveesDemandentLeDroitDuProfil() throws Exception {
        String depense = "{\"codeStructure\":\"" + a.getIdStructure() + "\",\"amount\":\"1000\",\"intitule\":\"Eau\"}";
        mvc.perform(avec(post("/depense"), jVendeuseA).contentType(MediaType.APPLICATION_JSON).content(depense))
                .andExpect(status().isForbidden());
        mvc.perform(avec(get("/tableau-de-bord/" + a.getIdStructure()), jVendeuseA)).andExpect(status().isForbidden());
        mvc.perform(avec(get("/user/users/" + a.getIdStructure()), jVendeuseA)).andExpect(status().isForbidden());

        mvc.perform(avec(post("/depense"), jProprioA).contentType(MediaType.APPLICATION_JSON).content(depense))
                .andExpect(status().isOk());
        mvc.perform(avec(get("/user/users/" + a.getIdStructure()), jProprioA)).andExpect(status().isOk());
    }

    @Test
    void chaqueReglageDeLAdministrationADonDroit() throws Exception {
        // Informations du business seulement : ni modes de paiement, ni infos clients, ni fidélité
        AppUser infos = membre(a, "Infos seules", profil("REGLAGES"));
        String j = jeton(infos);
        String id = a.getIdStructure();
        mvc.perform(avec(put("/modepaiement/structure/" + id), j).contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[]}"))
                .andExpect(status().isForbidden());
        mvc.perform(avec(put("/structure/" + id + "/collecte-client"), j).contentType(MediaType.APPLICATION_JSON).content("{\"actif\":true}"))
                .andExpect(status().isForbidden());
        mvc.perform(avec(put("/fidelite/" + id), j).contentType(MediaType.APPLICATION_JSON).content("{\"pointsActifs\":false}"))
                .andExpect(status().isForbidden());

        // Chaque droit ouvre son réglage
        String jm = jeton(membre(a, "Modes", profil("MODES_PAIEMENT")));
        String mode = json.readTree(mvc.perform(get("/modepaiement")).andReturn().getResponse().getContentAsString()).get(0).get("id").asText();
        mvc.perform(avec(put("/modepaiement/structure/" + id), jm).contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[\"" + mode + "\"]}"))
                .andExpect(status().isOk());
        String jc = jeton(membre(a, "Clients", profil("INFOS_CLIENTS")));
        mvc.perform(avec(put("/structure/" + id + "/collecte-client"), jc).contentType(MediaType.APPLICATION_JSON).content("{\"actif\":true}"))
                .andExpect(status().isOk());
        String jf = jeton(membre(a, "Fidélité", profil("FIDELITE")));
        mvc.perform(avec(put("/fidelite/" + id), jf).contentType(MediaType.APPLICATION_JSON).content("{\"pointsActifs\":false}"))
                .andExpect(status().isOk());
    }

    @Test
    void uneFonctionnaliteSOuvreSiLOffreLInclutPuisSiLeProfilLaCochee() throws Exception {
        // A : offre avec le mini tableau de bord seulement ; B : ni l'un ni l'autre
        a.setDashboard(false);
        a.setMiniDashboard(true);
        a = structures.save(a);
        b.setDashboard(false);
        b.setMiniDashboard(false);
        b = structures.save(b);
        String resume = "/command/dashboard/summary?date=2026-12-01&code=";

        // offre et profil : ouvert
        String mini = jeton(membre(a, "Mini", profil("MINI_TABLEAU_BORD")));
        mvc.perform(avec(get(resume + a.getIdStructure()), mini)).andExpect(status().isOk());
        // le tableau de bord complet n'est pas dans l'offre : fermé, même pour ce profil
        mvc.perform(avec(get("/tableau-de-bord/" + a.getIdStructure()), mini))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("OFFRE_NON_INCLUSE"));
        // dans l'offre mais pas dans le profil : fermé
        String complet = jeton(membre(a, "Complet", profil("TABLEAU_BORD")));
        mvc.perform(avec(get(resume + a.getIdStructure()), complet))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.not("OFFRE_NON_INCLUSE")));
        // coché dans le profil mais pas dans l'offre : jamais ouvert
        String tout = jeton(membre(b, "Tout", profil("TABLEAU_BORD", "MINI_TABLEAU_BORD")));
        mvc.perform(avec(get(resume + b.getIdStructure()), tout))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("OFFRE_NON_INCLUSE"));
    }

    /** Profil de test avec ces seules fonctionnalités ; renvoie son nom. */
    private String profil(String... codes) {
        Profil p = new Profil();
        p.setNom("Test " + String.join("-", codes) + " " + UUID.randomUUID().toString().substring(0, 6));
        p.setOrdre(60);
        p.setFonctionnalites(new java.util.LinkedHashSet<>(List.of(codes)));
        profilsCrees.add(profils.save(p).getId());
        return p.getNom();
    }

    @Test
    void sansLeDroitHistoriqueOnNeVoitQueSesVentes() throws Exception {
        vente(vendeuseA);
        vente(proprioA);

        JsonNode siennes = lire(avec(get("/command/structure/" + a.getIdStructure()), jVendeuseA));
        assertThat(siennes.size()).isEqualTo(1);
        assertThat(siennes.get(0).get("userId").asText()).isEqualTo(vendeuseA.getId());
        assertThat(lire(avec(get("/command/sync/" + a.getIdStructure()), jVendeuseA)).size()).isEqualTo(1);

        assertThat(lire(avec(get("/command/structure/" + a.getIdStructure()), jProprioA)).size()).isEqualTo(2);
    }

    @Test
    void equipeOnNeTouchePasAuxComptesDesAutres() throws Exception {
        // La vendeuse ne gère pas l'équipe, ni le compte du propriétaire
        mvc.perform(avec(patch("/user/disable/" + proprioA.getId()), jVendeuseA)).andExpect(status().isForbidden());
        // Un propriétaire d'un autre business ne gère pas les membres de A
        mvc.perform(avec(patch("/user/disable/" + vendeuseA.getId()), jProprioB)).andExpect(status().isForbidden());
        mvc.perform(avec(get("/user/" + vendeuseA.getId()), jProprioB)).andExpect(status().isForbidden());

        // Sur son propre compte, la vendeuse change son nom mais pas son profil
        mvc.perform(avec(put("/user/update/" + vendeuseA.getId()), jVendeuseA).contentType(MediaType.APPLICATION_JSON)
                .content("{\"userName\":\"Awa\",\"userPhone\":\"" + vendeuseA.getUserPhone() + "\",\"userProfile\":\"Gérant\"}"))
                .andExpect(status().isOk());
        AppUser apres = users.findById(vendeuseA.getId()).orElseThrow();
        assertThat(apres.getUserName()).isEqualTo("Awa");
        assertThat(apres.getUserProfile()).isEqualTo(vendeur.getNom());

        mvc.perform(avec(patch("/user/disable/" + vendeuseA.getId()), jProprioA)).andExpect(status().isNoContent());
    }

    @Test
    void unMemeNumeroRejointPlusieursBusinessAvecUnProfilDansChacun() throws Exception {
        // Le propriétaire de B ajoute le numéro de la vendeuse de A, comme Gérante payée 50 000 F
        String ajout = "{\"userName\":\"Autre nom\",\"userPhone\":\"" + vendeuseA.getUserPhone()
                + "\",\"userPassword\":\"1357\",\"userProfile\":\"Gérant\",\"salaireBase\":50000}";
        JsonNode r = lire(avec(post("/user").param("codeStructure", b.getIdStructure()), jProprioB)
                .contentType(MediaType.APPLICATION_JSON).content(ajout));
        assertThat(r.get("rattache").asBoolean()).isTrue();
        assertThat(r.get("id").asText()).isEqualTo(vendeuseA.getId());
        assertThat(users.findAllByUserPhone(vendeuseA.getUserPhone())).hasSize(1);
        // Une seconde fois : déjà dans l'équipe
        mvc.perform(avec(post("/user").param("codeStructure", b.getIdStructure()), jProprioB)
                .contentType(MediaType.APPLICATION_JSON).content(ajout)).andExpect(status().isBadRequest());

        // Même PIN qu'avant ; à la connexion, un profil par business
        JsonNode connexion = lire(post("/user/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"identifier\":\"" + vendeuseA.getUserPhone() + "\",\"password\":\"2468\"}"));
        java.util.Map<String, String> profilPar = new java.util.HashMap<>();
        connexion.get("structures").forEach(s -> profilPar.put(s.get("idStructure").asText(), s.get("monProfil").asText()));
        assertThat(profilPar).containsEntry(a.getIdStructure(), vendeur.getNom()).containsEntry(b.getIdStructure(), "Gérant");
        String j = connexion.get("token").asText();
        JsonNode liste = lire(avec(get("/structure/user/" + vendeuseA.getId()), j));
        assertThat(liste).hasSize(2);

        // Gérante dans B (elle gère l'équipe), vendeuse dans A (non)
        mvc.perform(avec(get("/user/users/" + b.getIdStructure()), j)).andExpect(status().isOk());
        mvc.perform(avec(get("/user/users/" + a.getIdStructure()), j)).andExpect(status().isForbidden());
        JsonNode equipeB = lire(avec(get("/user/users/" + b.getIdStructure()), jProprioB));
        JsonNode elleDansB = java.util.stream.StreamSupport.stream(equipeB.spliterator(), false)
                .filter(m -> m.get("id").asText().equals(vendeuseA.getId())).findFirst().orElseThrow();
        assertThat(elleDansB.get("userProfile").asText()).isEqualTo("Gérant");
        assertThat(elleDansB.get("salaireBase").asDouble()).isEqualTo(50000.0);
        JsonNode equipeA = lire(avec(get("/user/users/" + a.getIdStructure()), jProprioA));
        JsonNode elleDansA = java.util.stream.StreamSupport.stream(equipeA.spliterator(), false)
                .filter(m -> m.get("id").asText().equals(vendeuseA.getId())).findFirst().orElseThrow();
        assertThat(elleDansA.get("userProfile").asText()).isEqualTo(vendeur.getNom());

        // B change son salaire chez lui seulement, mais pas son nom (elle est aussi dans A)
        mvc.perform(avec(put("/user/update/" + vendeuseA.getId()).param("business", b.getIdStructure()), jProprioB)
                .contentType(MediaType.APPLICATION_JSON).content("{\"userName\":\"" + vendeuseA.getUserName()
                        + "\",\"userPhone\":\"" + vendeuseA.getUserPhone() + "\",\"salaireBase\":55000}"))
                .andExpect(status().isOk());
        assertThat(membres.findByUser_IdAndStructure_IdStructure(vendeuseA.getId(), b.getIdStructure()).orElseThrow()
                .getSalaireBase()).isEqualTo(55000.0);
        mvc.perform(avec(put("/user/update/" + vendeuseA.getId()).param("business", b.getIdStructure()), jProprioB)
                .contentType(MediaType.APPLICATION_JSON).content("{\"userName\":\"Renommée\",\"userPhone\":\""
                        + vendeuseA.getUserPhone() + "\"}"))
                .andExpect(status().isBadRequest());
        assertThat(users.findById(vendeuseA.getId()).orElseThrow().getUserName()).isEqualTo(vendeuseA.getUserName());

        // B la désactive chez lui : elle garde A
        mvc.perform(avec(patch("/user/disable/" + vendeuseA.getId()).param("business", b.getIdStructure()), jProprioB))
                .andExpect(status().isNoContent());
        mvc.perform(avec(get("/product/structure/" + b.getIdStructure()), j)).andExpect(status().isForbidden());
        mvc.perform(avec(get("/product/structure/" + a.getIdStructure()), j)).andExpect(status().isOk());
        assertThat(lire(avec(get("/structure/user/" + vendeuseA.getId()), j))).hasSize(1);
        // B ne peut rien sur elle dans A
        mvc.perform(avec(patch("/user/disable/" + vendeuseA.getId()).param("business", a.getIdStructure()), jProprioB))
                .andExpect(status().isForbidden());
    }

    @Test
    void laLimiteDEquipeDitCeQuiBloqueEtQuoiFaire() throws Exception {
        a.setNombreUsers(2); // déjà 2 personnes dans A (propriétaire et vendeuse)
        a.setPlanStructure("BASE");
        structures.save(a);
        mvc.perform(avec(post("/user").param("codeStructure", a.getIdStructure()), jProprioA).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userName\":\"Moussa\",\"userPhone\":\"5" + String.valueOf(System.nanoTime()).substring(7)
                                + "\",\"userPassword\":\"1357\",\"userProfile\":\"Vente\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("Votre offre BASE permet 2 personnes"),
                        org.hamcrest.Matchers.containsString("en compte déjà 2"),
                        org.hamcrest.Matchers.containsString("retirez d'abord un membre"),
                        org.hamcrest.Matchers.containsString("+226 61 61 61 34"))));
    }

    @Test
    void unClientChercheParNumeroResteDansSesBusiness() throws Exception {
        Customer c = new Customer();
        c.setId("CUS-" + UUID.randomUUID());
        c.setNumCust("7" + String.valueOf(System.nanoTime()).substring(6));
        c.setCodeStructure(a.getIdStructure());
        clients.save(c);

        mvc.perform(avec(get("/customer/number/" + c.getNumCust()), jProprioB)).andExpect(status().isNotFound());
        mvc.perform(avec(get("/customer/" + c.getId()), jProprioB)).andExpect(status().isForbidden());
        mvc.perform(avec(get("/customer/number/" + c.getNumCust()), jVendeuseA)).andExpect(status().isOk());
    }

    @Test
    void lesListesDeToutesLesDonneesSontFermees() throws Exception {
        mvc.perform(avec(get("/structure"), jProprioA)).andExpect(status().isForbidden());
        mvc.perform(avec(get("/command"), jProprioA)).andExpect(status().isForbidden());
        mvc.perform(avec(get("/customer"), jProprioA)).andExpect(status().isForbidden());
        mvc.perform(avec(get("/product"), jProprioA)).andExpect(status().isForbidden());
    }

    @Test
    void sansJetonLesAnciennesApplicationsFonctionnentEncore() throws Exception {
        // Mode transition : pas de jeton, pas de contrôle (le mode strict les refusera au filtre)
        mvc.perform(get("/product/structure/" + a.getIdStructure())).andExpect(status().isOk());
    }

    // ---

    private Structure boutique(String nom) {
        Structure s = new Structure();
        s.setNomStructure("Accès " + nom + " " + UUID.randomUUID());
        s.setCodeStructure("X" + UUID.randomUUID().toString().substring(0, 6));
        s.setDashboard(true);
        s.setUserManagement(true);
        s.setLoyaltyAccess(true);
        return structures.save(s);
    }

    private AppUser membre(Structure s, String nom, String profil) {
        AppUser u = new AppUser();
        u.setUserName(nom);
        u.setUserPhone("4" + String.valueOf(System.nanoTime()).substring(6));
        u.setUserPassword(encoder.encode("2468"));
        u.setFirstLogin(false);
        u.setActive(true);
        u.setUserProfile(profil);
        u = users.save(u);
        comptes.add(u.getId());
        UserStructure us = new UserStructure();
        us.setUser(u);
        us.setStructure(s);
        us.setRoleInStructure("USER");
        membres.save(us);
        return u;
    }

    private String jeton(AppUser u) throws Exception {
        String corps = mvc.perform(post("/user/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"" + u.getUserPhone() + "\",\"password\":\"2468\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(corps).get("token").asText();
    }

    private void vente(AppUser vendeur) {
        Command c = new Command();
        c.setId("CMD-" + UUID.randomUUID());
        c.setCodeStructure(a.getIdStructure());
        c.setUserId(vendeur.getId());
        c.setUserName(vendeur.getUserName());
        c.setTotalAmount(1000.0);
        c.setStatus("PAID");
        c.setOrderDate(LocalDateTime.now());
        c.setLastUpdated(LocalDateTime.now());
        commandes.save(c);
    }

    private JsonNode lire(MockHttpServletRequestBuilder requete) throws Exception {
        return json.readTree(mvc.perform(requete).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private static MockHttpServletRequestBuilder avec(MockHttpServletRequestBuilder r, String jeton) {
        return r.header("Authorization", "Bearer " + jeton);
    }
}
