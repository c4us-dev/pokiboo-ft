package io.c4us.masterbackend.saas.web;

import io.c4us.masterbackend.saas.dto.FormulaireDtos.FormulairePublicDto;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.SoumissionPubliqueResponse;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.SoumissionRequest;
import io.c4us.masterbackend.saas.service.LogoStorage;
import io.c4us.masterbackend.saas.service.SoumissionService;
import jakarta.validation.Valid;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

/** Endpoints sans authentification : affichage et envoi des formulaires, logos. */
@RestController
@RequestMapping("/api/public")
public class PublicController {

    private final SoumissionService soumissions;
    private final LogoStorage logos;
    private final io.c4us.masterbackend.saas.service.PartageService partage;

    public PublicController(SoumissionService soumissions, LogoStorage logos,
                            io.c4us.masterbackend.saas.service.PartageService partage) {
        this.soumissions = soumissions;
        this.logos = logos;
        this.partage = partage;
    }

    @GetMapping("/f/{org}/{formulaire}")
    public FormulairePublicDto formulaire(@PathVariable String org, @PathVariable String formulaire) {
        return soumissions.lirePublic(org, formulaire);
    }

    @PostMapping("/f/{org}/{formulaire}")
    @ResponseStatus(HttpStatus.CREATED)
    public SoumissionPubliqueResponse soumettre(@PathVariable String org, @PathVariable String formulaire,
                                                @Valid @RequestBody SoumissionRequest req) {
        return soumissions.soumettre(org, formulaire, req.donnees());
    }

    /** Page lue par les réseaux sociaux (aperçu riche), qui redirige ensuite vers le formulaire. */
    @GetMapping(value = "/partage/{org}/{formulaire}", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> partage(@PathVariable String org, @PathVariable String formulaire) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(10)).cachePublic())
                .contentType(new MediaType("text", "html", java.nio.charset.StandardCharsets.UTF_8))
                .body(partage.page(org, formulaire));
    }

    /** Les noms de fichiers sont aléatoires et jamais réutilisés : cache long. */
    @GetMapping("/logos/{fichier}")
    public ResponseEntity<Resource> logo(@PathVariable String fichier) {
        return logos.lire(fichier)
                .map(p -> ResponseEntity.ok()
                        .contentType(fichier.endsWith(".png") ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG)
                        .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic())
                        .header("X-Content-Type-Options", "nosniff")
                        .<Resource>body(new FileSystemResource(p)))
                .orElse(ResponseEntity.notFound().build());
    }
}
