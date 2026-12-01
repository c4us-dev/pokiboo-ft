package io.c4us.masterbackend.service;

import io.c4us.masterbackend.domain.Inscription;
import io.c4us.masterbackend.repo.InscriptionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

@Service
public class InscriptionAdminService {

    private final InscriptionRepository repo;

    public InscriptionAdminService(InscriptionRepository repo) { this.repo = repo; }

    /** Supprime les inscriptions et leurs liens avec les formations (table de jointure). */
    @Transactional
    public int supprimer(Set<Long> ids) {
        List<Inscription> trouvees = repo.findAllById(ids);
        repo.deleteAll(trouvees);
        return trouvees.size();
    }
}