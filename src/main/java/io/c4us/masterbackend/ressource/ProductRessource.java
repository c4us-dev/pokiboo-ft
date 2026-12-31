package io.c4us.masterbackend.ressource;

import static io.c4us.masterbackend.constant.Fonctionnalite.*;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import static io.c4us.masterbackend.constant.Constant.PHOTO_DIRECTORY;

import io.c4us.masterbackend.DTOs.CategoryStatusUpdateDTO;
import io.c4us.masterbackend.domain.Product;
import io.c4us.masterbackend.DTOs.ProductScanResponse;
import io.c4us.masterbackend.DTOs.StockEntryRequest;
import io.c4us.masterbackend.service.ProductService;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/product")
@RequiredArgsConstructor
// @CrossOrigin(origins = "*") // À adapter selon vos besoins
public class ProductRessource {

    private final ProductService productService;
    private final io.c4us.masterbackend.service.PerteService perteService;
    private final io.c4us.masterbackend.securite.Acces acces;

    /**
     * VÉRIFICATION PAR SCAN QR CODE
     * Vérifie si un code QR existe déjà pour la structure donnée.
     */
    @GetMapping("/scan-check")
    public ResponseEntity<ProductScanResponse> checkQrCode(
            @RequestParam String qrCode,
            @RequestParam String codeStructure) {
        acces.membre(codeStructure);
        return ResponseEntity.ok(productService.checkProductByQrCode(qrCode, codeStructure));
    }

    /**
     * ENTRÉE RAPIDE EN STOCK PAR QR CODE
     * Ajoute une quantité spécifique au stock d'un produit déjà enregistré.
     */
    @PostMapping("/stock-entry")
    public ResponseEntity<?> addStockByQrCode(@RequestBody StockEntryRequest request) {
        acces.droit(request.getCodeStructure(), STOCK, CATALOGUE);
        try {
            Product updatedProduct = productService.addStockByQrCode(request);
            return ResponseEntity.ok(updatedProduct);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * ENDPOINT DE SYNCHRONISATION (Crucial pour Flutter)
     * Récupère les produits modifiés/supprimés pour une structure donnée.
     */
    @GetMapping("/sync/{codeStructure}")
    public ResponseEntity<List<Product>> syncProducts(
            @PathVariable String codeStructure,
            @RequestParam(value = "lastSync", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime lastSync) {
        acces.membre(codeStructure);

        return ResponseEntity.ok(productService.getProductsUpdates(codeStructure, lastSync));
    }

    @PostMapping
    public ResponseEntity<?> createProduct(@RequestBody Product product) {
        acces.droit(product.getCodeStructure(), CATALOGUE);
        try {
            Product created = productService.createProduct(product);
            return ResponseEntity.created(URI.create("/product/" + created.getId())).body(created);
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.badRequest().body("Erreur : " + e.getMessage());
        }
    }

    @PutMapping("/{id}")
    public ResponseEntity<Product> updateProduct(@PathVariable String id, @RequestBody Product product) {
        acces.produit(id, CATALOGUE);
        if (product.getCodeStructure() != null) acces.droit(product.getCodeStructure(), CATALOGUE);
        try {
            return ResponseEntity.ok(productService.updateProduct(id, product));
        } catch (Exception e) {
            return ResponseEntity.badRequest().build();
        }
    }

    @GetMapping
    public ResponseEntity<Page<Product>> getProducts(
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "10") int size) {
        acces.interdit();
        return ResponseEntity.ok().body(productService.getAllProduct(page, size));
    }

    @GetMapping("/{id}")
    public ResponseEntity<Product> getProduct(@PathVariable(value = "id") String id) {
        acces.produit(id);
        return ResponseEntity.ok().body(productService.getProduct(id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Product> delProduct(@PathVariable(value = "id") String id) {
        acces.produit(id, CATALOGUE);
        // Le service effectue un Soft Delete
        return ResponseEntity.ok().body(productService.delProduct(id));
    }

    @PutMapping("/photo")
    public ResponseEntity<String> uploadPhoto(@RequestParam("id") String id, @RequestParam("file") MultipartFile file) {
        acces.produit(id, CATALOGUE);
        return ResponseEntity.ok().body(productService.uploadPhoto(id, file));
    }

    /** Photo à la largeur {@code w} (160, 480 ou 1080 px ; 1080 par défaut). */
    @GetMapping("/image/{filename}")
    public ResponseEntity<byte[]> getPhoto(@PathVariable("filename") String filename,
            @RequestParam(required = false) Integer w) throws IOException {
        return io.c4us.masterbackend.constant.Images.servir(filename, w);
    }

    @GetMapping("/category/{categoryId}")
    public ResponseEntity<List<Product>> getProductsByCategoryId(@PathVariable String categoryId) {
        acces.categorie(categoryId);
        return ResponseEntity.ok(productService.getAllProductByCat(categoryId));
    }

    /** Perte de stock : sort du stock et devient une dépense « PERTES ». */
    @PostMapping("/perte")
    public ResponseEntity<?> perte(@RequestBody io.c4us.masterbackend.service.PerteService.Perte perte) {
        String userId = io.c4us.masterbackend.securite.Appelant.acteur(perte.userId());
        acces.produit(perte.productId(), STOCK);
        try {
            return ResponseEntity.ok(perteService.enregistrer(perte, userId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage(), "message", e.getMessage()));
        }
    }

    @PostMapping("/update-stock")
    public ResponseEntity<?> updateStock(@RequestBody Map<String, Object> request) {
        try {
            String productId = (String) request.get("productId");
            acces.produit(productId, STOCK);
            double deductQuantity = Double.parseDouble(request.get("deductQuantity").toString());

            productService.updateStock(productId, deductQuantity);

            return ResponseEntity.ok(Map.of("message", "Stock mis à jour avec succès"));
        } catch (io.c4us.masterbackend.exception.ForbiddenException e) {
            throw e;
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/status/low-stock/{codeStructure}")
    public ResponseEntity<List<Product>> getAlerts(@PathVariable String codeStructure) {
        acces.membre(codeStructure);
        return ResponseEntity.ok(productService.getProductsInAlert(codeStructure));
    }

    @GetMapping("/structure/{codeStructure}")
    public ResponseEntity<List<Product>> getProductsByStructure(@PathVariable String codeStructure) {
        acces.membre(codeStructure);
        return ResponseEntity.ok(productService.getAllProductByStructure(codeStructure));
    }

    @PatchMapping("/updateStatus/{id}")
    public ResponseEntity<Product> updateStatus(
            @PathVariable String id,
            @RequestBody CategoryStatusUpdateDTO dto) {
        acces.produit(id, CATALOGUE);
        Product updated = productService.updateActiveStatus(id, dto.isActive());
        return ResponseEntity.ok(updated);
    }

    @GetMapping("/check-duplicate")
    public ResponseEntity<Boolean> checkDuplicate(
            @RequestParam String name,
            @RequestParam String categoryId,
            @RequestParam String codeStructure) {

        acces.membre(codeStructure);
        boolean exists = productService.checkIfExists(name, categoryId, codeStructure);
        return ResponseEntity.ok(exists);
    }

    @GetMapping("/count/structure/{codeStructure}")
    public ResponseEntity<Long> countProductsByStructure(@PathVariable String codeStructure) {
        acces.membre(codeStructure);
        long count = productService.countProductsByStructure(codeStructure);
        return ResponseEntity.ok(count);
    }
}