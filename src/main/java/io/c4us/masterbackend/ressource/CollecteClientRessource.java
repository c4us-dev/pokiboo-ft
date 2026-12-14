package io.c4us.masterbackend.ressource;

import static io.c4us.masterbackend.constant.Fonctionnalite.*;

import io.c4us.masterbackend.domain.Structure;
import io.c4us.masterbackend.repo.StructureRepo;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.Map;

/** Réglage du business : demander (ou non) le nom et le numéro du client à chaque vente. */
@RestController
@RequestMapping("/structure")
@RequiredArgsConstructor
public class CollecteClientRessource {

    private final StructureRepo structures;
    private final io.c4us.masterbackend.securite.Acces acces;

    @GetMapping("/{id}/collecte-client")
    public Map<String, Boolean> lire(@PathVariable String id) {
        acces.membre(id);
        return Map.of("actif", Boolean.TRUE.equals(trouver(id).getCollecteClient()));
    }

    @PutMapping("/{id}/collecte-client")
    public Map<String, Boolean> definir(@PathVariable String id, @RequestBody Map<String, Boolean> corps) {
        acces.droit(id, INFOS_CLIENTS);
        Structure s = trouver(id);
        s.setCollecteClient(Boolean.TRUE.equals(corps.get("actif")));
        s.setLastUpdated(LocalDateTime.now());
        structures.save(s);
        return Map.of("actif", s.getCollecteClient());
    }

    private Structure trouver(String id) {
        return structures.findById(id).orElseThrow(() -> new EntityNotFoundException("Business introuvable"));
    }
}
