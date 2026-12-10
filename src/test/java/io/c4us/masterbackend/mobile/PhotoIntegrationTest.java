package io.c4us.masterbackend.mobile;

import io.c4us.masterbackend.domain.Product;
import io.c4us.masterbackend.repo.ProductRepo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Photos des produits : envoi, lecture, fichier absent et nom de fichier piégé. */
@SpringBootTest(properties = {"spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class PhotoIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ProductRepo produits;
    @MockitoBean JavaMailSender mailSender;

    @Test
    void photoDeProduit() throws Exception {
        Product p = new Product();
        p.setProductName("Photo " + UUID.randomUUID());
        p.setCodeStructure("S-" + UUID.randomUUID());
        p.setCategoryId("C-" + UUID.randomUUID());
        p.setProductPrice(100.0);
        p = produits.save(p);

        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0};
        String url = mvc.perform(multipart("/product/photo")
                        .file(new MockMultipartFile("file", "photo.png", "image/png", png))
                        .param("id", String.valueOf(p.getId()))
                        .with(r -> { r.setMethod("PUT"); return r; }))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(url).contains("/product/image/");
        String chemin = url.substring(url.indexOf("/product/image/"));

        mvc.perform(get(chemin)).andExpect(status().isOk()).andExpect(content().bytes(png));
        mvc.perform(get("/product/image/absente-" + UUID.randomUUID() + ".png")).andExpect(status().isNotFound());
        mvc.perform(get("/structure/image/absente.png")).andExpect(status().isNotFound());
        mvc.perform(get("/category/image/absente.png")).andExpect(status().isNotFound());
        mvc.perform(get("/product/image/..%2F..%2Fetc%2Fpasswd")).andExpect(status().is4xxClientError());
        produits.deleteById(p.getId());
    }
}
