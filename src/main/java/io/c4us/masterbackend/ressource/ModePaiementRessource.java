package io.c4us.masterbackend.ressource;

import static io.c4us.masterbackend.constant.Fonctionnalite.*;

import io.c4us.masterbackend.DTOs.ModePaiementDto;
import io.c4us.masterbackend.saas.service.LogoStorage;
import io.c4us.masterbackend.service.ModePaiementService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;

/** Modes de paiement pour l'app mobile et le web commerçant. */
@RestController
@RequestMapping("/modepaiement")
public class ModePaiementRessource {

    private final ModePaiementService service;
    private final LogoStorage logos;
    private final io.c4us.masterbackend.securite.Acces acces;

    public ModePaiementRessource(ModePaiementService service, LogoStorage logos, io.c4us.masterbackend.securite.Acces acces) {
        this.acces = acces;
        this.service = service;
        this.logos = logos;
    }

    /** Modes proposés par Pokiboo. */
    @GetMapping
    public List<ModePaiementDto> catalogue() { return service.catalogue(); }

    /** Modes proposés, avec ceux acceptés par le commerce marqués « disponible ». */
    @GetMapping("/structure/{id}")
    public List<ModePaiementDto> pourStructure(@PathVariable String id) {
        acces.membre(id);
        return service.pourStructure(id);
    }

    @PutMapping("/structure/{id}")
    public List<ModePaiementDto> choisir(@PathVariable String id, @RequestBody ModePaiementDto.Selection selection) {
        acces.droit(id, MODES_PAIEMENT);
        return service.choisir(id, selection.ids());
    }

    /** Le nom de fichier change à chaque nouveau logo : il peut être gardé en cache longtemps. */
    @GetMapping("/logo/{nom}")
    public ResponseEntity<byte[]> logo(@PathVariable String nom) throws IOException {
        var fichier = logos.lire(nom);
        if (fichier.isEmpty()) return ResponseEntity.notFound().build();
        return ResponseEntity.ok()
                .contentType(nom.endsWith(".png") ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .body(Files.readAllBytes(fichier.get()));
    }
}
