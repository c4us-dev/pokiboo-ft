package io.c4us.masterbackend.ressource;

import static io.c4us.masterbackend.constant.Fonctionnalite.*;

import static io.c4us.masterbackend.constant.Constant.PHOTO_DIRECTORY;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.c4us.masterbackend.DTOs.StructureResponseDTO;
import io.c4us.masterbackend.DTOs.StructureStatusUpdateDTO;
import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.service.StructureService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@RestController
@RequestMapping("/structure")
@RequiredArgsConstructor
@Slf4j
public class StructureRessource {

    private final StructureService structureService;
    private final io.c4us.masterbackend.securite.Acces acces;

    /**
     * 🔹 Création d'une structure (Sécurisée contre les paramètres manquants)
     */
    @PostMapping
    public ResponseEntity<?> createStructure(
            @RequestBody Structure struct,
            @RequestParam(value = "userId", required = false) String userId) { 
        
        // Validation manuelle propre pour éviter le crash brut DefaultHandlerExceptionResolver
        if (userId == null || userId.trim().isEmpty()) {
            log.error("⚠️ Tentative de création de structure refusée : 'userId' manquant dans les query parameters.");
            return ResponseEntity
                    .status(HttpStatus.BAD_REQUEST)
                    .body("Erreur : Le paramètre 'userId' est obligatoire pour lier cette structure à un utilisateur.");
        }

        // Tout compte crée un business pour lui-même (un employé ailleurs aussi) : il en devient l'Administrateur.
        // Un business déjà enregistré (envoi répété du mobile) ne se renvoie que par qui le gère.
        io.c4us.masterbackend.securite.Appelant.acteur(userId.trim());
        if (struct.getIdStructure() != null && structureService.existe(struct.getIdStructure())) {
            acces.droit(struct.getIdStructure(), BUSINESS);
        }
        try {
            Structure created = structureService.createStructure(struct, userId.trim());
            return ResponseEntity.created(URI.create("/structure/" + created.getIdStructure()))
                    .body(created);
        } catch (IllegalStateException e) {
            // Limite de l'offre (nombre de business)
            return ResponseEntity.status(HttpStatus.CONFLICT).body(java.util.Map.of("message", e.getMessage()));
        } catch (Exception e) {
            log.error("❌ Erreur lors de la création de la structure : {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(e.getMessage());
        }
    }

    @GetMapping("/sync/{userId}")
    public ResponseEntity<List<Structure>> syncStructures(
            @PathVariable String userId,
            @RequestParam(value = "lastSync", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime lastSync) {
        io.c4us.masterbackend.securite.Appelant.exigerSoiMeme(userId);
        return ResponseEntity.ok(structureService.getUpdatesForSync(userId, lastSync));
    }

    /** Photo à la largeur {@code w} (160, 480 ou 1080 px ; 1080 par défaut). */
    @GetMapping("/image/{filename}")
    public ResponseEntity<byte[]> getPhoto(@PathVariable("filename") String filename,
            @RequestParam(required = false) Integer w) throws IOException {
        return io.c4us.masterbackend.constant.Images.servir(filename, w);
    }

    @PutMapping("/photo")
    public ResponseEntity<String> uploadPhoto(@RequestParam("id") String id, @RequestParam("file") MultipartFile file) {
        acces.droit(id, REGLAGES, BUSINESS);
        return ResponseEntity.ok().body(structureService.uploadPhoto(id, file));
    }

    /** Business de la personne (où elle est active), avec son profil et ses fonctionnalités dans chacun. */
    @GetMapping("/user/{userId}")
    public ResponseEntity<List<Structure>> getByUser(@PathVariable String userId) {
        io.c4us.masterbackend.securite.Appelant.exigerSoiMeme(userId);
        return ResponseEntity.ok(structureService.getStructuresByUser(userId));
    }

    @GetMapping("/structure/{codeStructure}")
    public ResponseEntity<List<Structure>> getByCodeStructure(@PathVariable String codeStructure) {
        acces.membre(codeStructure);
        return ResponseEntity.ok(structureService.getStructuresByCodeStructure(codeStructure));
    }

    @GetMapping
    public ResponseEntity<List<Structure>> getAllStructure() {
        acces.interdit();
        return ResponseEntity.ok(structureService.getAllStructure());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Structure> delStructure(@PathVariable(value = "id") String id) {
        acces.droit(id, BUSINESS);
        return ResponseEntity.ok().body(structureService.delStructure(id));
    }

 

    @PutMapping("/update-plan")
    public ResponseEntity<Structure> updateStructurePlan(
            @RequestParam String id,
            @RequestParam String plan) {
        acces.droit(id, BUSINESS);
        try {
            return ResponseEntity.ok(structureService.updateStructurePlan(id, plan));
        } catch (Exception e) {
            return ResponseEntity.badRequest().build();
        }
    }

    @GetMapping("/exists")
    public ResponseEntity<Boolean> checkName(@RequestParam String nom) {
        boolean exists = structureService.checkIfNameExists(nom);
        return ResponseEntity.ok(exists);
    }

      @PatchMapping("/updateStatus/{id}")
    public ResponseEntity<Structure> updateStatus(
            @PathVariable String id,
            @RequestBody StructureStatusUpdateDTO dto) {
        acces.droit(id, BUSINESS);
        Structure updated = structureService.updateActiveStatus(id, dto.isActive());
        return ResponseEntity.ok(updated);
    }



    @PutMapping("/{id}")
    public ResponseEntity<?> updateStructure(
            @PathVariable String id,
            @RequestParam(value = "structure", required = false) String structureJson,
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(required = false) java.util.Map<String, String> allParams) {
        
        acces.droit(id, REGLAGES, BUSINESS);
        // Log de contrôle pour vérifier ce qui arrive réellement du client Flutter
        log.info("📥 [DEBUG] ID: {}, Fichier reçu: {}, Taille: {} octets, JSON structure présent: {}", 
            id, 
            (file != null ? file.getOriginalFilename() : "AUCUN FICHIER"), 
            (file != null ? file.getSize() : 0), 
            (structureJson != null));

        try {
            Structure structureDetails = new Structure();
            
            if (structureJson != null && !structureJson.isEmpty()) {
                ObjectMapper objectMapper = new ObjectMapper();
                structureDetails = objectMapper.readValue(structureJson, Structure.class);
            } else {
                if (allParams.containsKey("nomStructure")) structureDetails.setNomStructure(allParams.get("nomStructure"));
                if (allParams.containsKey("typeStructure")) structureDetails.setTypeStructure(allParams.get("typeStructure"));
                if (allParams.containsKey("descriptionStructure")) structureDetails.setDescriptionStructure(allParams.get("descriptionStructure"));
                if (allParams.containsKey("villeStructure")) structureDetails.setVilleStructure(allParams.get("villeStructure"));
                if (allParams.containsKey("codePoste")) structureDetails.setCodePoste(allParams.get("codePoste"));
                if (allParams.containsKey("rueStructure")) structureDetails.setRueStructure(allParams.get("rueStructure"));
                if (allParams.containsKey("geoLocStructure")) structureDetails.setGeoLocStructure(allParams.get("geoLocStructure"));
            }

            // Appel de la méthode unifiée du service
            Structure updated = structureService.updateStructureAndPhoto(id, structureDetails, file);
            return ResponseEntity.ok(updated);
            
        } catch (Exception e) {
            log.error("❌ Erreur lors de la mise à jour de la structure : {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Erreur serveur : " + e.getMessage());
        }
    }
 @GetMapping("/{id}") // {id} est défini uniquement ici
    public ResponseEntity<StructureResponseDTO> getStructureById(@PathVariable("id") String id) {
        acces.membre(id);
        StructureResponseDTO response = structureService.getStructureById(id);
        return ResponseEntity.ok(response);
    }
}