package io.c4us.masterbackend.securite;

import io.c4us.masterbackend.domain.AppUser;
import io.c4us.masterbackend.repo.AppUserRepo;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * Vérifie le jeton de connexion (en-tête {@code Authorization: Bearer …}) des routes Pokiboo.
 * <ul>
 *   <li>Jeton présent : il doit être valide, et le compte actif ; sinon 401 « SESSION_EXPIREE ».</li>
 *   <li>Pas de jeton, route publique (connexion, inscription, photos…) : accepté.</li>
 *   <li>Pas de jeton, autre route : accepté en mode {@code transition} (anciennes applications),
 *       refusé (401 « CONNEXION_REQUISE ») en mode {@code strict}.</li>
 * </ul>
 */
public class FiltreJeton extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(FiltreJeton.class);

    /** Routes ouvertes sans connexion : méthode (ou *) et chemin. */
    private static final List<Pattern> PUBLIQUES = List.of(
            p("POST /user/login"), p("GET /user/confirm"), p("POST /user/resend-confirmation"),
            p("POST /user/forgot-password"), p("GET /user/check-(email|phone)"),
            p("GET /(user|product|category|structure)/image/.+"), p("GET /modepaiement/logo/.+"),
            p("GET /app/version"), p("GET /(typestructure|villestructure|souscriptions)"), p("GET /profil(/droits)?"),
            p("\\* /api/(formations|inscriptions|admin|public)(/.*)?"),
            p("\\* /(v3/api-docs|swagger-ui)(/.*)?"), p("GET /swagger-ui\\.html"), p("GET /actuator/health(/.*)?"),
            p("\\* /error"));

    private static Pattern p(String regle) {
        String[] m = regle.split(" ", 2);
        String methode = "\\*".equals(m[0]) ? "[A-Z]+" : m[0];
        return Pattern.compile(methode + " " + m[1]);
    }

    private final Jetons jetons;
    private final AppUserRepo utilisateurs;
    private final boolean strict;
    private final AtomicLong sansJeton = new AtomicLong();

    public FiltreJeton(Jetons jetons, AppUserRepo utilisateurs, boolean strict) {
        this.jetons = jetons;
        this.utilisateurs = utilisateurs;
        this.strict = strict;
    }

    static boolean publique(HttpServletRequest req) {
        if ("OPTIONS".equals(req.getMethod())) return true;
        // Inscription d'un propriétaire : publique. Ajout d'un membre à un business (codeStructure) : connecté.
        if ("POST".equals(req.getMethod()) && "/user".equals(chemin(req))) {
            String code = req.getParameter("codeStructure");
            return code == null || code.isBlank();
        }
        String cle = req.getMethod() + " " + chemin(req);
        return PUBLIQUES.stream().anyMatch(r -> r.matcher(cle).matches());
    }

    private static String chemin(HttpServletRequest req) {
        String c = req.getRequestURI().substring(req.getContextPath().length());
        return c.length() > 1 && c.endsWith("/") ? c.substring(0, c.length() - 1) : c;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return chemin(req).startsWith("/api/saas/"); // chaîne SaaS : son propre jeton
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chaine)
            throws ServletException, IOException {
        String entete = req.getHeader("Authorization");
        if (entete != null && entete.regionMatches(true, 0, "Bearer ", 0, 7)) {
            String refus = verifier(entete.substring(7).trim());
            if (refus != null) {
                // Route publique (ex. connexion) : un vieux jeton ne doit pas empêcher de se reconnecter
                if (publique(req)) {
                    chaine.doFilter(req, res);
                    return;
                }
                refuser(res, "SESSION_EXPIREE", refus);
                return;
            }
        } else if (!publique(req)) {
            if (strict) {
                refuser(res, "CONNEXION_REQUISE", "Connectez-vous pour continuer.");
                return;
            }
            long n = sansJeton.incrementAndGet();
            if (n == 1 || n % 500 == 0) {
                log.info("Transition : {} requête(s) sans jeton (anciennes applications), dernière : {} {}",
                        n, req.getMethod(), chemin(req));
            }
        }
        try {
            chaine.doFilter(req, res);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    /** Message de refus, ou null si le jeton est bon (l'appelant est alors défini). */
    private String verifier(String jeton) {
        Jwt jwt;
        try {
            jwt = jetons.lire(jeton);
        } catch (JwtException e) {
            return "Session expirée : reconnectez-vous.";
        }
        AppUser u = utilisateurs.findById(jwt.getSubject()).orElse(null);
        if (u == null || Boolean.TRUE.equals(u.getDeleted()) || !Boolean.TRUE.equals(u.getActive())) {
            return "Ce compte n'est plus actif.";
        }
        // Code PIN changé depuis : les jetons émis avant ne valent plus (téléphone perdu, PIN volé…)
        Object v = jwt.getClaim(Jetons.CLAIM_VERSION);
        int version = v instanceof Number n ? n.intValue() : 0;
        if (version != Jetons.version(u)) return "Session expirée : reconnectez-vous.";
        Appelant.definir(u.getId());
        return null;
    }

    private static void refuser(HttpServletResponse res, String code, String message) throws IOException {
        res.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        res.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message.replace("\"", "'") + "\"}");
    }
}
