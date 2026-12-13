package io.c4us.masterbackend.mobile;

import io.c4us.masterbackend.constant.Constant;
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
import org.springframework.test.web.servlet.MvcResult;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Photos en 3 tailles (160, 480, 1080 px), cache long pour les noms versionnés. */
@SpringBootTest(properties = {
        "app.superadmin.email=root@pokiboo.test",
        "app.superadmin.password=motdepasse-super-admin",
        "app.jwt.secret=secret-de-test-suffisamment-long-0123456789",
        "spring.jpa.show-sql=false"})
@AutoConfigureMockMvc
class ImagesIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ProductRepo produits;
    @MockitoBean JavaMailSender mailSender;

    @Test
    void laPhotoEstServieALaTailleDeLEcran() throws Exception {
        Product p = new Product();
        p.setProductName("Produit photo " + UUID.randomUUID());
        p = produits.save(p);
        try {
            byte[] png = image(2400, 1800);
            String url = mvc.perform(multipart("/product/photo").file(new MockMultipartFile("file", "photo.PNG", "image/png", png))
                            .param("id", p.getId()).with(r -> { r.setMethod("PUT"); return r; }))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            String nom = url.substring(url.lastIndexOf('/') + 1);
            assertThat(nom).startsWith(p.getId() + "-v").endsWith(".png");

            assertThat(largeur(get160(nom, "160"))).isEqualTo(160);
            assertThat(largeur(get160(nom, "300"))).isEqualTo(480);   // taille juste au-dessus
            assertThat(largeur(get160(nom, null))).isEqualTo(1080);   // anciennes applications : grande taille
            assertThat(largeur(get160(nom, "5000"))).isEqualTo(1080);
            MvcResult r = mvc.perform(get("/product/image/" + nom).param("w", "480")).andExpect(status().isOk())
                    .andExpect(content().contentType("image/jpeg")).andReturn();
            assertThat(r.getResponse().getHeader("Cache-Control")).contains("immutable").contains("max-age=31536000");
            assertThat(r.getResponse().getContentAsByteArray().length).isLessThan(png.length);

            // nouvelle photo : l'ancienne et ses tailles disparaissent
            String url2 = mvc.perform(multipart("/product/photo").file(new MockMultipartFile("file", "b.jpg", "image/jpeg", image(800, 800)))
                            .param("id", p.getId()).with(rq -> { rq.setMethod("PUT"); return rq; }))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(url2).isNotEqualTo(url);
            mvc.perform(get("/product/image/" + nom)).andExpect(status().isNotFound());
            // photo plus petite que la taille demandée : jamais agrandie
            assertThat(largeur(get160(url2.substring(url2.lastIndexOf('/') + 1), null))).isEqualTo(800);

            // photo envoyée avant ce système (nom sans version) : tailles préparées à la demande, cache court
            String ancien = p.getId() + ".png";
            Files.write(Path.of(Constant.PHOTO_DIRECTORY, ancien), image(1200, 900));
            MvcResult a = mvc.perform(get("/category/image/" + ancien).param("w", "160")).andExpect(status().isOk()).andReturn();
            assertThat(largeur(a.getResponse().getContentAsByteArray())).isEqualTo(160);
            assertThat(a.getResponse().getHeader("Cache-Control")).doesNotContain("immutable");
            io.c4us.masterbackend.constant.Images.supprimer(ancien);
            io.c4us.masterbackend.constant.Images.supprimer(url2.substring(url2.lastIndexOf('/') + 1));
        } finally {
            produits.deleteById(p.getId());
        }
    }

    private byte[] get160(String nom, String w) throws Exception {
        var req = get("/product/image/" + nom);
        if (w != null) req = req.param("w", w);
        return mvc.perform(req).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
    }

    private static int largeur(byte[] octets) throws Exception {
        return ImageIO.read(new ByteArrayInputStream(octets)).getWidth();
    }

    private static byte[] image(int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(224, 89, 11));
        g.fillRect(0, 0, w / 2, h);
        g.setColor(new Color(20, 120, 200, 128));
        g.fillOval(w / 4, h / 4, w / 2, h / 2);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }
}
