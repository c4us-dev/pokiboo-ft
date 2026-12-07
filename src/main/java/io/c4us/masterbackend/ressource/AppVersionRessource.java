package io.c4us.masterbackend.ressource;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Versions de l'application mobile Pokiboo, lues par l'app au démarrage.
 *
 * <ul>
 *   <li>{@code minBuild} : en dessous, l'app bloque et exige la mise à jour
 *       (à monter seulement quand une ancienne version ne fonctionne plus avec l'API).</li>
 *   <li>{@code latestBuild} : en dessous, l'app propose la mise à jour sans bloquer.</li>
 * </ul>
 *
 * Réglage sans redéploiement du code : variables d'environnement
 * APP_ANDROID_MIN_BUILD, APP_ANDROID_LATEST_BUILD, APP_ANDROID_LATEST_VERSION, APP_ANDROID_MESSAGE.
 * Les numéros « build » sont le nombre après le « + » de la version dans pubspec.yaml (versionCode).
 */
@RestController
@RequestMapping("/app")
public class AppVersionRessource {

    @Value("${app.mobile.android.min-build:1}")
    private int minBuild;

    @Value("${app.mobile.android.latest-build:1}")
    private int latestBuild;

    @Value("${app.mobile.android.latest-version:1.0.0}")
    private String latestVersion;

    @Value("${app.mobile.android.message:}")
    private String message;

    @Value("${app.mobile.android.store-url:https://play.google.com/store/apps/details?id=com.c4uslabs.pokiboo}")
    private String storeUrl;

    @GetMapping("/version")
    public ResponseEntity<Map<String, Object>> version() {
        Map<String, Object> corps = new LinkedHashMap<>();
        corps.put("minBuild", minBuild);
        corps.put("latestBuild", Math.max(latestBuild, minBuild));
        corps.put("latestVersion", latestVersion);
        corps.put("message", message);
        corps.put("storeUrl", storeUrl);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
                .body(corps);
    }
}
