package io.c4us.masterbackend.mobile;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.domain.SubscriptionPlan;
import io.c4us.masterbackend.repo.AppUserRepo;
import io.c4us.masterbackend.repo.StructureRepo;
import io.c4us.masterbackend.repo.SubscriptionPlanRepo;
import io.c4us.masterbackend.service.StructureService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Règles de l'offre : abonnement expiré (avec délai de grâce), options incluses, propagation, nombre de business. */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class OffreAbonnementIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired StructureRepo structures;
    @Autowired SubscriptionPlanRepo plans;
    @Autowired AppUserRepo users;
    @Autowired StructureService structureService;
    @MockitoBean JavaMailSender mailSender;

    @Test
    void abonnementExpireNeLaisseQueCatalogue() throws Exception {
        LocalDateTime fin = LocalDateTime.now().minusDays(10);
        String id = boutique(fin, 3, true).getIdStructure();

        vendre(id, null).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ABONNEMENT_EXPIRE"));
        mvc.perform(get("/command/structure/" + id)).andExpect(status().isForbidden());
        mvc.perform(get("/depense/structure/" + id)).andExpect(status().isForbidden());
        mvc.perform(get("/product/structure/" + id)).andExpect(status().isOk());
        mvc.perform(get("/category/structure/" + id)).andExpect(status().isOk());

        // vente faite hors ligne avant la fin (délai de grâce compris), envoyée après : acceptée
        vendre(id, fin.plusDays(2).toString()).andExpect(status().is2xxSuccessful());
        vendre(id, fin.plusDays(4).toString()).andExpect(status().isForbidden());
    }

    @Test
    void leDelaiDeGraceProlongeLAcces() throws Exception {
        String id = boutique(LocalDateTime.now().minusDays(1), 3, true).getIdStructure();
        vendre(id, null).andExpect(status().is2xxSuccessful());
        String sansGrace = boutique(LocalDateTime.now().minusDays(1), null, true).getIdStructure();
        vendre(sansGrace, null).andExpect(status().isForbidden());

        // offre gratuite : pas d'expiration (comme dans l'application mobile)
        Structure gratuite = boutique(LocalDateTime.now().minusDays(60), 0, false);
        gratuite.setCout(0);
        vendre(structures.save(gratuite).getIdStructure(), null).andExpect(status().is2xxSuccessful());
    }

    @Test
    void lesOptionsDeLOffreSontAppliquees() throws Exception {
        String id = boutique(LocalDateTime.now().plusDays(30), 0, false).getIdStructure();
        vendre(id, null).andExpect(status().is2xxSuccessful());
        mvc.perform(get("/command/structure/" + id + "/sales-by-user")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("OFFRE_NON_INCLUSE"));
        mvc.perform(get("/tableau-de-bord/" + id)).andExpect(status().isForbidden());
        mvc.perform(get("/user/users/" + id)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("OFFRE_NON_INCLUSE"));
        mvc.perform(get("/fidelite/" + id + "/ristournes")).andExpect(status().isForbidden());
    }

    @Test
    void uneOffreModifieeSAppliqueAuxBusinessExistants() {
        SubscriptionPlan p = plan(5);
        Structure s = boutique(LocalDateTime.now().plusDays(30), 0, false);
        s.setPlanStructure(p.getName());
        structures.save(s);

        p.setDashboard(true);
        p.setUserManagement(true);
        p.setGracePeriode(7);
        p.setNombreCategorieParBusiness(12);
        assertThat(structureService.appliquerOffreAuxBusiness(plans.save(p))).isEqualTo(1);

        Structure apres = structures.findById(s.getIdStructure()).orElseThrow();
        assertThat(apres.getDashboard()).isTrue();
        assertThat(apres.getUserManagement()).isTrue();
        assertThat(apres.getGracePeriode()).isEqualTo(7);
        assertThat(apres.getNombreCategorieParBusiness()).isEqualTo(12);
        assertThat(apres.getEndSub()).isEqualTo(s.getEndSub()); // dates inchangées
    }

    @Test
    void leNombreDeBusinessEstLimiteParLOffre() {
        SubscriptionPlan p = plan(1);
        AppUser u = new AppUser();
        u.setUserName("Proprio limite");
        u.setUserPhone("5" + String.valueOf(System.nanoTime()).substring(6));
        u.setActive(true);
        u = users.save(u);

        structureService.createStructure(nouvelle(p), u.getId());
        String uid = u.getId();
        assertThatThrownBy(() -> structureService.createStructure(nouvelle(p), uid))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Limite atteinte");
    }

    // ---

    private Structure boutique(LocalDateTime fin, Integer grace, boolean options) {
        Structure s = new Structure();
        s.setNomStructure("Offre " + UUID.randomUUID());
        s.setCodeStructure("O" + UUID.randomUUID().toString().substring(0, 6));
        s.setEndSub(fin.truncatedTo(java.time.temporal.ChronoUnit.SECONDS)); // la base garde des microsecondes, Linux donne des nanosecondes
        s.setGracePeriode(grace);
        s.setCout(5000);
        s.setDashboard(options);
        s.setUserManagement(options);
        s.setLoyaltyAccess(options);
        return structures.save(s);
    }

    private SubscriptionPlan plan(int nombreBusiness) {
        SubscriptionPlan p = new SubscriptionPlan();
        p.setName("Offre test " + UUID.randomUUID().toString().substring(0, 6));
        p.setNombreBusiness(nombreBusiness);
        p.setNombreJourSouscription(30);
        p.setIsActive(true);
        return plans.save(p);
    }

    private Structure nouvelle(SubscriptionPlan p) {
        Structure s = new Structure();
        s.setNomStructure("Nouvelle " + UUID.randomUUID());
        s.setPlanStructure(p.getName());
        return s;
    }

    private ResultActions vendre(String boutique, String date) throws Exception {
        Map<String, Object> c = new HashMap<>();
        c.put("id", "CMD-" + UUID.randomUUID());
        c.put("paymentMethod", "Espèces");
        c.put("codeStructure", boutique);
        c.put("totalAmount", 1000);
        c.put("userId", "U1");
        c.put("userName", "Binta");
        if (date != null) c.put("orderDate", date);
        c.put("items", List.of(Map.of("productName", "Article", "quantity", 1, "unitPrice", 1000)));
        return mvc.perform(post("/command").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(c)));
    }
}
