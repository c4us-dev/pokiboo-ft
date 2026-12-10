package io.c4us.masterbackend.constant;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.regex.Pattern;

public class Constant {

    /**
     * Dossier des photos (produits, catégories, business), terminé par un séparateur.
     * Avec STORAGE_DIR (volume Docker en production) : STORAGE_DIR/uploads, conservé d'un
     * déploiement à l'autre. Sans : ~/Downloads/Uploads, comme avant (postes de développement).
     */
    public static final String PHOTO_DIRECTORY = dossierPhotos();

    private static final Pattern NOM_PHOTO = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,120}$");

    private static String dossierPhotos() {
        String stockage = System.getenv("STORAGE_DIR");
        Path dossier = stockage != null && !stockage.isBlank()
                ? Path.of(stockage, "uploads")
                : Path.of(System.getProperty("user.home"), "Downloads", "Uploads");
        dossier = dossier.toAbsolutePath().normalize();
        try {
            Files.createDirectories(dossier);
        } catch (Exception ignored) {
            // créé au premier envoi de photo
        }
        return dossier + File.separator;
    }

    /** Fichier photo existant pour ce nom, sans sortir du dossier des photos. */
    public static Optional<Path> photo(String nom) {
        if (nom == null || !NOM_PHOTO.matcher(nom).matches() || nom.contains("..")) return Optional.empty();
        Path p = Path.of(PHOTO_DIRECTORY, nom).normalize();
        return p.startsWith(Path.of(PHOTO_DIRECTORY)) && Files.isRegularFile(p) ? Optional.of(p) : Optional.empty();
    }
}
