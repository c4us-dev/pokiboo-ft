package io.c4us.masterbackend.saas.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Stockage des logos sur disque (monter un volume sur app.storage.dir en production).
 * Seuls PNG et JPEG sont acceptés (vérifiés par décodage) : pas de SVG, qui peut contenir du script.
 */
@Service
public class LogoStorage {

    private static final long TAILLE_MAX = 2 * 1024 * 1024;
    private static final Pattern NOM = Pattern.compile("^[0-9a-f-]{36}\\.(png|jpg)$");

    private final Path dossier;

    public LogoStorage(@Value("${app.storage.dir:./data}") String dir) throws IOException {
        this.dossier = Path.of(dir, "logos").toAbsolutePath().normalize();
        Files.createDirectories(dossier);
    }

    /** Enregistre le logo et renvoie le nom du fichier créé. */
    public String enregistrer(MultipartFile fichier) {
        if (fichier.isEmpty()) throw new IllegalArgumentException("Fichier vide.");
        if (fichier.getSize() > TAILLE_MAX) throw new IllegalArgumentException("Logo trop volumineux (2 Mo max).");
        try {
            return enregistrer(fichier.getBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Enregistre une image PNG ou JPEG (vérifiée par décodage) et renvoie le nom du fichier créé. */
    public String enregistrer(byte[] octets) {
        if (octets.length == 0) throw new IllegalArgumentException("Fichier vide.");
        if (octets.length > TAILLE_MAX) throw new IllegalArgumentException("Logo trop volumineux (2 Mo max).");
        try {
            String extension = extension(octets);
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(octets));
            if (image == null) throw new IllegalArgumentException("Image illisible.");
            if (image.getWidth() > 4000 || image.getHeight() > 4000) {
                throw new IllegalArgumentException("Image trop grande (4000 px max).");
            }
            String nom = UUID.randomUUID() + "." + extension;
            Files.write(dossier.resolve(nom), octets, StandardOpenOption.CREATE_NEW);
            return nom;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Optional<Path> lire(String nom) {
        if (nom == null || !NOM.matcher(nom).matches()) return Optional.empty();
        Path p = dossier.resolve(nom);
        return Files.isRegularFile(p) ? Optional.of(p) : Optional.empty();
    }

    public void supprimer(String nom) {
        lire(nom).ifPresent(p -> {
            try { Files.deleteIfExists(p); } catch (IOException ignored) { /* fichier orphelin sans gravité */ }
        });
    }

    private static String extension(byte[] b) {
        if (b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "png";
        if (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "jpg";
        throw new IllegalArgumentException("Format non supporté : PNG ou JPEG uniquement.");
    }
}
