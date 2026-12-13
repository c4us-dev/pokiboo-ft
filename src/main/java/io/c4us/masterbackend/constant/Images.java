package io.c4us.masterbackend.constant;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Iterator;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;

import lombok.extern.slf4j.Slf4j;

/**
 * Photos des produits, catégories, business et utilisateurs, adaptées à chaque écran.
 *
 * <ul>
 * <li>À l'envoi : l'original est gardé sous un nom qui change à chaque nouvelle photo
 * ({@code <id>-v<jeton>.<ext>}), et 3 tailles JPEG sont préparées (160, 480 et 1080 px de large).</li>
 * <li>À la lecture : {@code ?w=} donne la taille voulue (arrondie à la taille préparée juste au-dessus).
 * Sans {@code ?w=}, la grande taille (1080 px) : les anciennes versions des applications reçoivent
 * ainsi une image légère sans rien changer.</li>
 * <li>Les photos envoyées avant ce système ont leurs tailles préparées à la première demande.</li>
 * <li>Un nom versionné ne désigne jamais deux photos différentes : il peut être gardé en cache un an.</li>
 * </ul>
 */
@Slf4j
public final class Images {

    private Images() {
    }

    /** Largeurs préparées : vignettes et listes, grilles, fiches et ordinateur. */
    public static final int[] LARGEURS = { 160, 480, 1080 };
    private static final long POIDS_MAX = 15L * 1024 * 1024;
    private static final float QUALITE = 0.8f;
    private static final Pattern VERSIONNE = Pattern.compile("(-v[0-9a-z]{4,}\\.[A-Za-z]+$)|(^user-)");

    private static Path dossier() {
        return Path.of(Constant.PHOTO_DIRECTORY).toAbsolutePath().normalize();
    }

    private static Path dossierTailles() {
        return dossier().resolve("tailles");
    }

    /**
     * Enregistre la photo de l'objet {@code id} : original + 3 tailles. Les photos précédentes de
     * cet objet (et leurs tailles) sont supprimées. Renvoie le nom du fichier.
     */
    public static String enregistrer(String id, MultipartFile fichier) {
        if (fichier == null || fichier.isEmpty()) throw new IllegalArgumentException("Choisissez une photo.");
        if (fichier.getSize() > POIDS_MAX) throw new IllegalArgumentException("La photo dépasse 15 Mo.");
        String sur = id.replaceAll("[^A-Za-z0-9-]", "");
        String nom = sur + "-v" + Long.toString(System.currentTimeMillis(), 36) + extension(fichier.getOriginalFilename());
        try {
            Files.createDirectories(dossier());
            Path cible = dossier().resolve(nom);
            try (InputStream in = fichier.getInputStream()) {
                Files.copy(in, cible, StandardCopyOption.REPLACE_EXISTING);
            }
            supprimerAnciennes(sur, nom);
            for (int l : LARGEURS) taille(cible, nom, l);
        } catch (IOException e) {
            throw new IllegalStateException("La photo n'a pas pu être enregistrée.", e);
        }
        return nom;
    }

    /** Réponse HTTP pour la photo {@code nom} à la largeur {@code w} (null : grande taille). */
    public static ResponseEntity<byte[]> servir(String nom, Integer w) throws IOException {
        if (nom == null || nom.isBlank() || "null".equals(nom)) return ResponseEntity.notFound().build();
        Optional<Path> original = Constant.photo(nom);
        if (original.isEmpty()) return ResponseEntity.notFound().build();
        CacheControl cache = VERSIONNE.matcher(nom).find()
                ? CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable()
                : CacheControl.maxAge(Duration.ofDays(1)).cachePublic();
        Optional<Path> variante = taille(original.get(), nom, largeur(w));
        if (variante.isPresent()) {
            return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(cache)
                    .body(Files.readAllBytes(variante.get()));
        }
        // Format que Java ne sait pas lire (WebP, HEIC…) : l'original tel quel
        return ResponseEntity.ok().contentType(type(nom)).cacheControl(cache).body(Files.readAllBytes(original.get()));
    }

    /** Supprime une photo et ses tailles. */
    public static void supprimer(String nom) {
        Constant.photo(nom).ifPresent(p -> {
            try {
                Files.deleteIfExists(p);
            } catch (IOException ignored) {
                // fichier déjà retiré
            }
        });
        supprimerTailles(nom);
    }

    /** Taille préparée juste au-dessus de la largeur demandée. */
    static int largeur(Integer w) {
        if (w == null || w <= 0) return LARGEURS[LARGEURS.length - 1];
        for (int l : LARGEURS) if (w <= l) return l;
        return LARGEURS[LARGEURS.length - 1];
    }

    /** Fichier de la taille {@code l} (préparé au besoin), vide si l'image est illisible. */
    private static Optional<Path> taille(Path original, String nom, int l) {
        Path cible = dossierTailles().resolve(base(nom) + "-" + l + ".jpg");
        return Files.isRegularFile(cible) ? Optional.of(cible) : preparer(original, nom, l, cible);
    }

    /** Une préparation à la fois : protège la mémoire du serveur. */
    private static synchronized Optional<Path> preparer(Path original, String nom, int l, Path cible) {
        if (Files.isRegularFile(cible)) return Optional.of(cible);
        try {
            BufferedImage image = lire(original, l);
            if (image == null) return Optional.empty();
            BufferedImage reduite = reduire(image, l);
            Files.createDirectories(dossierTailles());
            Path temp = Files.createTempFile(dossierTailles(), "t", ".jpg");
            Files.write(temp, jpeg(reduite));
            Files.move(temp, cible, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return Optional.of(cible);
        } catch (Exception | OutOfMemoryError e) {
            log.warn("Taille {} px impossible pour {} : {}", l, nom, e.toString());
            return Optional.empty();
        }
    }

    /** Lecture avec sous-échantillonnage : une photo de 4000 px n'est jamais décodée en entier. */
    private static BufferedImage lire(Path fichier, int largeurVoulue) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(fichier.toFile())) {
            if (in == null) return null;
            Iterator<ImageReader> lecteurs = ImageIO.getImageReaders(in);
            if (!lecteurs.hasNext()) return null;
            ImageReader lecteur = lecteurs.next();
            try {
                lecteur.setInput(in, true, true);
                int largeur = lecteur.getWidth(0);
                ImageReadParam param = lecteur.getDefaultReadParam();
                int pas = Math.max(1, largeur / (largeurVoulue * 2));
                if (pas > 1) param.setSourceSubsampling(pas, pas, 0, 0);
                return lecteur.read(0, param);
            } finally {
                lecteur.dispose();
            }
        }
    }

    /** Réduction par moitiés successives (rendu net), fond blanc pour les images transparentes. */
    private static BufferedImage reduire(BufferedImage source, int largeurMax) {
        int w = source.getWidth();
        int h = source.getHeight();
        BufferedImage courante = enRgb(source);
        int cibleW = Math.min(largeurMax, w);
        int cibleH = Math.max(1, Math.round(h * (cibleW / (float) w)));
        while (courante.getWidth() / 2 >= cibleW) {
            courante = redimensionner(courante, courante.getWidth() / 2, Math.max(1, courante.getHeight() / 2));
        }
        return courante.getWidth() == cibleW ? courante : redimensionner(courante, cibleW, cibleH);
    }

    private static BufferedImage enRgb(BufferedImage source) {
        if (source.getType() == BufferedImage.TYPE_INT_RGB) return source;
        BufferedImage rgb = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
        g.drawImage(source, 0, 0, null);
        g.dispose();
        return rgb;
    }

    private static BufferedImage redimensionner(BufferedImage source, int w, int h) {
        BufferedImage dest = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = dest.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.drawImage(source, 0, 0, w, h, null);
        g.dispose();
        return dest;
    }

    private static byte[] jpeg(BufferedImage image) throws IOException {
        ImageWriter ecrivain = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream sortie = new ByteArrayOutputStream();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(sortie)) {
            ecrivain.setOutput(out);
            ImageWriteParam param = ecrivain.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(QUALITE);
            param.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
            ecrivain.write(null, new IIOImage(image, null, null), param);
        } finally {
            ecrivain.dispose();
        }
        return sortie.toByteArray();
    }

    private static void supprimerAnciennes(String id, String garder) throws IOException {
        try (Stream<Path> fichiers = Files.list(dossier())) {
            fichiers.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(n -> !n.equals(garder) && (n.startsWith(id + ".") || n.startsWith(id + "-v")))
                    .forEach(Images::supprimer);
        }
    }

    private static void supprimerTailles(String nom) {
        if (nom == null) return;
        for (int l : LARGEURS) {
            try {
                Files.deleteIfExists(dossierTailles().resolve(base(nom) + "-" + l + ".jpg"));
            } catch (IOException ignored) {
                // déjà retirée
            }
        }
    }

    private static String base(String nom) {
        int i = nom.lastIndexOf('.');
        return i > 0 ? nom.substring(0, i) : nom;
    }

    private static String extension(String original) {
        if (original == null || !original.contains(".")) return ".jpg";
        String ext = original.substring(original.lastIndexOf('.')).toLowerCase(Locale.ROOT);
        return ext.matches("\\.(jpe?g|png|webp|gif|bmp|heic)") ? ext : ".jpg";
    }

    private static MediaType type(String nom) {
        String n = nom.toLowerCase(Locale.ROOT);
        if (n.endsWith(".png")) return MediaType.IMAGE_PNG;
        if (n.endsWith(".webp")) return MediaType.parseMediaType("image/webp");
        if (n.endsWith(".gif")) return MediaType.IMAGE_GIF;
        return MediaType.IMAGE_JPEG;
    }
}
