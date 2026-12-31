package io.c4us.masterbackend.mobile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.Profil;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.repo.ProfilRepo;
import io.c4us.masterbackend.service.ProfilService;
import io.c4us.masterbackend.service.ProfilBootstrap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Profils gérés par le super-admin, et fonctionnalités renvoyées à l'app. */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class ProfilIntegrationTest {

    private static final String ADMIN = "/api/saas/plateforme/pokiboo/profils";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AppUserRepo users;
    @Autowired PasswordEncoder encoder;
    @Autowired ProfilBootstrap bootstrap;
    @Autowired ProfilRepo profils;
    @Autowired ProfilService service;
    @MockitoBean JavaMailSender mailSender;

    private final String s = UUID.randomUUID().toString().substring(0, 6);
    private final List<String> aSupprimer = new ArrayList<>();

    @AfterEach
    void menage() { users.deleteAllById(aSupprimer); }

    @Test
    void lesProfilsDeDepartExistentAvecLeursDroits() throws Exception {
        JsonNode tous = lire(mvc.perform(auth(get(ADMIN), token(), null)).andExpect(status().isOk()));
        assertThat(tous.findValuesAsText("nom")).contains("Administrateur", "Gérant", "Gestionnaire de stock", "Vente").doesNotContain("Super admin");
        mvc.perform(auth(get("/api/saas/plateforme/pokiboo/fonctionnalites"), token(), null))
                .andExpect(jsonPath("$[?(@.code == 'VENTE_ANNULER')].libelle").value("Annuler une vente"));

        // le profil propriétaire n'est pas proposé pour un membre d'équipe
        JsonNode proposes = lire(mvc.perform(get("/profil")).andExpect(status().isOk()));
        assertThat(proposes.findValuesAsText("nom")).contains("Vente", "Gérant").doesNotContain("Administrateur");

        JsonNode vente = lire(mvc.perform(get("/profil/droits").param("profil", "vente")).andExpect(status().isOk()));
        assertThat(vente.get("nom").asText()).isEqualTo("Vente");
        assertThat(codes(vente)).contains("CAISSE").doesNotContain("VENTE_ANNULER", "EQUIPE");
        assertThat(codes(lire(mvc.perform(get("/profil/droits").param("profil", "Administrateur")))))
                .contains("BUSINESS", "EQUIPE", "VENTE_ANNULER");
        assertThat(codes(lire(mvc.perform(get("/profil/droits").param("profil", "inconnu-" + s))))).isEmpty();
    }

    @Test
    void lesProfilsCaissierEtManagerSontProposesAvecLeursDroits() throws Exception {
        // recréés au démarrage avec leurs droits de départ (un autre test retire des droits à tous les profils)
        for (String nom : List.of("Caissier", "Manager")) profils.findByNomIgnoreCase(nom).ifPresent(profils::delete);
        profils.flush();
        bootstrap.run(null);

        JsonNode proposes = lire(mvc.perform(get("/profil")).andExpect(status().isOk()));
        assertThat(proposes.findValuesAsText("nom")).contains("Caissier", "Manager");

        JsonNode caissier = lire(mvc.perform(get("/profil/droits").param("profil", "caissier")).andExpect(status().isOk()));
        assertThat(caissier.get("nom").asText()).isEqualTo("Caissier");
        assertThat(codes(caissier)).containsExactlyInAnyOrder("CAISSE", "VENTE_CREDIT", "VENTES_HISTORIQUE", "VENTE_ANNULER",
                "STOCK_VOIR", "MINI_TABLEAU_BORD");

        JsonNode manager = lire(mvc.perform(get("/profil/droits").param("profil", "Manager")).andExpect(status().isOk()));
        assertThat(codes(manager)).contains("CAISSE", "VENTE_ANNULER", "STOCK", "CATALOGUE", "DEPENSES", "TABLEAU_BORD", "FIDELITE")
                .doesNotContain("EQUIPE", "PAIE", "REGLAGES", "MODES_PAIEMENT", "INFOS_CLIENTS", "BUSINESS");
    }

    @Test
    void leSuperAdminGereUnProfilEtLesDroitsSuiventALaConnexion() throws Exception {
        mvc.perform(get(ADMIN)).andExpect(status().isUnauthorized());
        String t = token();
        String nom = "Caissier " + s;
        String id = lire(mvc.perform(auth(post(ADMIN), t, Map.of("nom", "  " + nom + " ", "fonctionnalites", List.of("CAISSE"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nom").value(nom))
                .andExpect(jsonPath("$.utilisateurs").value(0))).get("id").asText();
        mvc.perform(auth(post(ADMIN), t, Map.of("nom", nom.toUpperCase()))).andExpect(status().isConflict());
        mvc.perform(auth(post(ADMIN), t, Map.of("nom", "Autre " + s, "fonctionnalites", List.of("VOLER"))))
                .andExpect(status().isBadRequest());

        String tel = "6" + String.valueOf(System.nanoTime()).substring(7);
        AppUser u = new AppUser();
        u.setUserName("Test " + s);
        u.setUserPhone(tel);
        u.setUserPassword(encoder.encode("1234"));
        u.setUserProfile(nom);
        u.setActive(true);
        aSupprimer.add(users.save(u).getId());

        assertThat(codes(connexion(tel))).containsExactly("CAISSE");

        // nouveaux droits et nouveau nom : l'utilisateur suit
        mvc.perform(auth(put(ADMIN + "/" + id), t, Map.of("nom", nom + " bis", "fonctionnalites", List.of("CAISSE", "VENTE_ANNULER"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.utilisateurs").value(1));
        JsonNode apres = connexionComplete(tel);
        assertThat(apres.get("userProfile").asText()).isEqualTo(nom + " bis");
        assertThat(codes(apres)).containsExactly("CAISSE", "VENTE_ANNULER");

        // attribué : pas de suppression ; désactivé : plus proposé, mais l'utilisateur garde ses droits
        mvc.perform(auth(delete(ADMIN + "/" + id), t, null)).andExpect(status().isConflict());
        mvc.perform(auth(put(ADMIN + "/" + id), t, Map.of("nom", nom + " bis", "actif", false))).andExpect(status().isOk());
        assertThat(lire(mvc.perform(get("/profil"))).findValuesAsText("nom")).doesNotContain(nom + " bis");
        assertThat(codes(connexion(tel))).contains("CAISSE");

        users.deleteAllById(aSupprimer);
        aSupprimer.clear();
        mvc.perform(auth(delete(ADMIN + "/" + id), t, null)).andExpect(status().isNoContent());
    }

    @Test
    void leProfilProprietaireEstProtege() throws Exception {
        String t = token();
        String id = null;
        for (JsonNode p : lire(mvc.perform(auth(get(ADMIN), t, null)))) if (p.get("systeme").asBoolean()) id = p.get("id").asText();
        assertThat(id).isNotNull();
        mvc.perform(auth(put(ADMIN + "/" + id), t, Map.of("nom", "Patron"))).andExpect(status().isBadRequest());
        mvc.perform(auth(delete(ADMIN + "/" + id), t, null)).andExpect(status().isConflict());
        // ses droits restent complets même si on tente d'en retirer
        mvc.perform(auth(put(ADMIN + "/" + id), t, Map.of("nom", "Administrateur", "fonctionnalites", List.of("CAISSE"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fonctionnalites.length()").value(io.c4us.masterbackend.constant.Fonctionnalite.values().length));
    }

    @Test
    void unProfilEcritLibrementEstRattacheAuDemarrage() throws Exception {
        AppUser u = new AppUser();
        u.setUserName("Ancien " + s);
        u.setUserPhone("5" + String.valueOf(System.nanoTime()).substring(7));
        u.setUserProfile("ADMIN-" + s);
        aSupprimer.add(users.save(u).getId());

        bootstrap.run(null);

        assertThat(users.findById(aSupprimer.get(0)).orElseThrow().getUserProfile()).isEqualTo("Gérant");
    }

    @Test
    void lesFonctionnalitesSepareesSontDonneesAuxProfilsQuiAvaientLAncienne() throws Exception {
        List<String> nouvelles = List.of("MODES_PAIEMENT", "INFOS_CLIENTS", "FIDELITE", "ASSISTANT_IA", "MINI_TABLEAU_BORD");
        // état d'avant : aucune des nouvelles fonctionnalités n'existe
        profils.findAll().forEach(p -> { if (p.getFonctionnalites().removeAll(nouvelles)) profils.saveAndFlush(p); });
        Profil reglages = new Profil();
        reglages.setNom("Avec réglages " + System.nanoTime());
        reglages.setFonctionnalites(new java.util.HashSet<>(List.of("REGLAGES", "TABLEAU_BORD")));
        reglages = profils.saveAndFlush(reglages);
        Profil caisse = new Profil();
        caisse.setNom("Caisse seule " + System.nanoTime());
        caisse.setFonctionnalites(new java.util.HashSet<>(List.of("CAISSE")));
        caisse = profils.saveAndFlush(caisse);
        try {
            bootstrap.run(null);
            assertThat(profils.findById(reglages.getId()).orElseThrow().getFonctionnalites()).containsAll(nouvelles);
            assertThat(profils.findById(caisse.getId()).orElseThrow().getFonctionnalites()).containsExactly("CAISSE");

            // une seule fois : ensuite, une fonctionnalité retirée par le super-admin le reste
            Profil r = profils.findById(reglages.getId()).orElseThrow();
            r.getFonctionnalites().remove("FIDELITE");
            profils.saveAndFlush(r);
            bootstrap.run(null);
            assertThat(profils.findById(reglages.getId()).orElseThrow().getFonctionnalites()).doesNotContain("FIDELITE");
        } finally {
            profils.deleteAllById(List.of(reglages.getId(), caisse.getId()));
        }
    }

    @Test
    void lAncienSuperAdminDevientAdministrateurEtLAncienAdministrateurGerant() throws Exception {
        // état d'avant : profil système « Super admin » et profil d'équipe « Administrateur »
        // la reprise renomme tous les comptes : ceux qui existent déjà sont remis en état à la fin
        Map<String, String> avant = new java.util.HashMap<>();
        users.findAll().forEach(x -> avant.put(x.getId(), String.valueOf(x.getUserProfile())));
        Profil systeme = profils.findAll().stream().filter(Profil::isSysteme).findFirst().orElseThrow();
        systeme.setNom("Super admin");
        profils.saveAndFlush(systeme);
        Profil equipe = new Profil();
        equipe.setNom("Administrateur");
        equipe.setFonctionnalites(new java.util.HashSet<>(List.of("CAISSE")));
        profils.saveAndFlush(equipe);
        String proprietaire = compte("Super admin");
        String membre = compte("Administrateur");

        bootstrap.run(null);

        assertThat(users.findById(proprietaire).orElseThrow().getUserProfile()).isEqualTo("Administrateur");
        assertThat(users.findById(membre).orElseThrow().getUserProfile()).isEqualTo("Gérant");
        assertThat(profils.findByNomIgnoreCase("Administrateur").orElseThrow().isSysteme()).isTrue();
        assertThat(profils.findByNomIgnoreCase("Super admin")).isEmpty();

        users.findAll().forEach(x -> {
            String p = avant.get(x.getId());
            if (p != null && !"null".equals(p) && !p.equals(x.getUserProfile())) { x.setUserProfile(p); users.save(x); }
        });
    }

    @Test
    void lInscriptionDonneLeProfilAdministrateurEtUnMembreNeLObtientPas() throws Exception {
        String tel = "3" + String.valueOf(System.nanoTime()).substring(7);
        String id = lire(mvc.perform(post("/user").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                        "userName", "Patron " + s, "userPhone", tel, "userPassword", "1234", "userProfile", "Super admin"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userProfile").value("Administrateur"))).get("id").asText();
        aSupprimer.add(id);
        // un ancien écran d'équipe qui demande « Administrateur » ou « Super admin » obtient « Gérant »
        assertThat(service.nomMembre("Administrateur")).isEqualTo("Gérant");
        assertThat(service.nomMembre("SUPER_ADMIN")).isEqualTo("Gérant");
        assertThat(service.nomMembre(null)).isEqualTo("Vente");
        // et la modification d'un membre ne peut pas le passer propriétaire
        AppUser m = users.findById(compte("Vente")).orElseThrow();
        mvc.perform(put("/user/update/" + m.getId()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                "userName", m.getUserName(), "userPhone", m.getUserPhone(), "userProfile", "Administrateur")))).andExpect(status().isOk());
        assertThat(users.findById(m.getId()).orElseThrow().getUserProfile()).isEqualTo("Gérant");
    }

    private String compte(String profil) {
        AppUser u = new AppUser();
        u.setUserName("Compte " + s);
        u.setUserPhone("2" + String.valueOf(System.nanoTime()).substring(6));
        u.setUserProfile(profil);
        String id = users.save(u).getId();
        aSupprimer.add(id);
        return id;
    }

    @Test
    void unMembreNePeutPasRecevoirUnProfilInconnu() throws Exception {
        mvc.perform(post("/user").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                        "userName", "X", "userPhone", "4" + s, "userPassword", "1234", "userProfile", "Pirate " + s))).param("codeStructure", "INCONNU"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Profil inconnu : Pirate " + s));
    }

    // ---

    private JsonNode connexion(String tel) throws Exception { return connexionComplete(tel); }

    private JsonNode connexionComplete(String tel) throws Exception {
        return lire(mvc.perform(post("/user/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("identifier", tel, "password", "1234")))).andExpect(status().isOk()));
    }

    private static List<String> codes(JsonNode n) {
        List<String> r = new ArrayList<>();
        n.get("fonctionnalites").forEach(x -> r.add(x.asText()));
        return r;
    }

    private String token() throws Exception {
        String body = json.writeValueAsString(Map.of("email", "root@pokiboo.test", "motDePasse", "motdepasse-super-admin"));
        return lire(mvc.perform(post("/api/saas/auth/connexion").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())).get("token").asText();
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder r, String token, Object corps) throws Exception {
        r.header("Authorization", "Bearer " + token);
        if (corps != null) r.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(corps));
        return r;
    }

    private JsonNode lire(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }
}
