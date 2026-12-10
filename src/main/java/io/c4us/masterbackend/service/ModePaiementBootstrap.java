package io.c4us.masterbackend.service;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Au premier démarrage, crée les modes de paiement que l'application proposait jusqu'ici ;
 * à chaque démarrage, réécrit leurs logos si les fichiers ont disparu.
 */
@Component
public class ModePaiementBootstrap implements ApplicationRunner {

    private final ModePaiementService service;

    public ModePaiementBootstrap(ModePaiementService service) { this.service = service; }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        Map<String, byte[]> logos = new HashMap<>();
        logos.put("Orange Money", lire("orange_money.png"));
        logos.put("Moov Money", lire("moov_money.png"));
        logos.put("SANK", lire("sank_money.png"));
        service.initialiser(logos, List.of("Espèces", "Orange Money", "Moov Money", "Wave", "SANK"));
        service.reparerLogos(logos);
    }

    private static byte[] lire(String fichier) throws IOException {
        try (InputStream in = new ClassPathResource("pokiboo/paiement/" + fichier).getInputStream()) {
            return in.readAllBytes();
        }
    }
}
