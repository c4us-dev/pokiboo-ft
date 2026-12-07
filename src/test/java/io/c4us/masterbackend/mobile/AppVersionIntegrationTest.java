package io.c4us.masterbackend.mobile;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Versions de l'app mobile et page de confidentialité (exigée par le Play Store). */
@SpringBootTest(properties = {
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false",
        "app.mobile.android.min-build=3",
        "app.mobile.android.latest-build=2",
        "app.mobile.android.latest-version=1.2.0"})
@AutoConfigureMockMvc
class AppVersionIntegrationTest {

    @Autowired MockMvc mvc;
    @MockitoBean JavaMailSender mailSender;

    @Test
    void laVersionEstPubliqueEtLaDerniereNeDescendJamaisSousLaMinimale() throws Exception {
        mvc.perform(get("/app/version"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.minBuild").value(3))
                .andExpect(jsonPath("$.latestBuild").value(3))
                .andExpect(jsonPath("$.latestVersion").value("1.2.0"))
                .andExpect(jsonPath("$.storeUrl").value(containsString("com.c4uslabs.pokiboo")));
    }

    @Test
    void laPageDeConfidentialiteEstServie() throws Exception {
        mvc.perform(get("/pokiboo/confidentialite.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Supprimer votre compte")));
    }
}
