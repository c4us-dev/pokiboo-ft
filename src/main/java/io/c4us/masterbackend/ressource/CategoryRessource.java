package io.c4us.masterbackend.ressource;

import static io.c4us.masterbackend.constant.Fonctionnalite.*;

import static io.c4us.masterbackend.constant.Constant.PHOTO_DIRECTORY;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.http.MediaType;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import io.c4us.masterbackend.DTOs.CategoryStatusUpdateDTO;
import io.c4us.masterbackend.domain.Category;
import io.c4us.masterbackend.service.CategoryService;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/category")
@RequiredArgsConstructor
public class CategoryRessource {

    private final CategoryService categoryService;
    private final io.c4us.masterbackend.securite.Acces acces;

    /**
     * SYNC : Récupère les catégories modifiées pour une structure donnée.
     * Exemple : /category/sync/STR001?lastSync=2026-03-13T10:00:00
     */
    @GetMapping("/sync/{codeStructure}")
    public ResponseEntity<List<Category>> syncCategories(
            @PathVariable String codeStructure,
            @RequestParam(value = "lastSync", required = false) 
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime lastSync) {
        
        acces.membre(codeStructure);
        return ResponseEntity.ok(categoryService.getCategoriesUpdates(codeStructure, lastSync));
    }

@PostMapping
    public ResponseEntity<?> createCategory(@RequestBody Category category) {
        acces.droit(category.getCodeStructure(), CATALOGUE);
        try {
            Category created = categoryService.createCategory(category);
            return ResponseEntity.created(URI.create("/category/" + created.getId()))
                    .body(created);
        } catch (Exception e) {
            e.printStackTrace(); // Log l'erreur complète dans les logs du serveur
            // Renvoie le message d'erreur exact (ex: "Limite atteinte...") au lieu d'un 400 vide
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PatchMapping("/updateStatus/{id}")
    public ResponseEntity<Category> updateStatus(
            @PathVariable String id,
            @RequestBody CategoryStatusUpdateDTO dto) {
        acces.categorie(id, CATALOGUE);
        Category updated = categoryService.updateActiveStatus(id, dto.isActive());
        return ResponseEntity.ok(updated);
    }

/*  @GetMapping
public List<Category> getAllCategories() {
    return categoryService.getAllCategories(0, 100).getContent(); 
} */

@GetMapping
public ResponseEntity<org.springframework.data.domain.Page<Category>> getAllCategories(
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "10") int size) {
    
    acces.interdit();
    return ResponseEntity.ok(categoryService.getAllCategories(page, size));
}

    @GetMapping("/{id}")
    public ResponseEntity<Category> getCategory(@PathVariable(value = "id") String id) {
        acces.categorie(id);
        return ResponseEntity.ok().body(categoryService.getCategory(id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Category> delCategory(@PathVariable(value = "id") String id) {
        acces.categorie(id, CATALOGUE);
        return ResponseEntity.ok().body(categoryService.delCategory(id));
    }

    @GetMapping("/structure/{codeStructure}")
    public ResponseEntity<List<Category>> getByStructure(@PathVariable String codeStructure) {
        acces.membre(codeStructure);
        return ResponseEntity.ok(categoryService.getCategoryByStructure(codeStructure));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Category> updateCategory(
            @PathVariable String id,
            @RequestBody Category categoryDetails) {
        // On s'assure que l'ID est bien celui de l'URL
        acces.categorie(id, CATALOGUE);
        if (categoryDetails.getCodeStructure() != null) acces.droit(categoryDetails.getCodeStructure(), CATALOGUE);
        categoryDetails.setId(id);
        Category updatedCategory = categoryService.updateCategory(categoryDetails);
        return ResponseEntity.ok(updatedCategory);
    }

    @PutMapping("/photo")
    public ResponseEntity<String> uploadPhoto(@RequestParam("id") String id, @RequestParam("file") MultipartFile file) {
        acces.categorie(id, CATALOGUE);
        return ResponseEntity.ok().body(categoryService.uploadPhoto(id, file));
    }

    @GetMapping("/exists")
    public ResponseEntity<Boolean> checkCategoryExists(
            @RequestParam String name,
            @RequestParam String codeStructure) {
        
        acces.membre(codeStructure);
        boolean exists = categoryService.isNameDuplicate(name, codeStructure);
        return ResponseEntity.ok(exists);
    }
/** Photo à la largeur {@code w} (160, 480 ou 1080 px ; 1080 par défaut). */
    @GetMapping("/image/{filename}")
    public ResponseEntity<byte[]> getPhoto(@PathVariable("filename") String filename,
            @RequestParam(required = false) Integer w) throws IOException {
        return io.c4us.masterbackend.constant.Images.servir(filename, w);
    }

@GetMapping("/count/structure/{codeStructure}")
    public ResponseEntity<Long> countCategoriesByStructure(@PathVariable String codeStructure) {
        acces.membre(codeStructure);
        long count = categoryService.countCategoriesByStructure(codeStructure);
        return ResponseEntity.ok(count);
    }

}