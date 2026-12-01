package io.c4us.masterbackend.service;

import io.c4us.masterbackend.DTOs.FormationAdminDto;
import io.c4us.masterbackend.DTOs.FormationAdminRequest;
import io.c4us.masterbackend.domain.Formation;
import io.c4us.masterbackend.repo.FormationRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class FormationAdminService {

    private final FormationRepository repo;

    public FormationAdminService(FormationRepository repo) { this.repo = repo; }

    @Transactional(readOnly = true)
    public List<FormationAdminDto> lister() {
        Map<Long, Long> compteurs = new HashMap<>();
        for (Object[] ligne : repo.compterInscrits()) {
            compteurs.put((Long) ligne[0], (Long) ligne[1]);
        }
        return repo.findAll(Sort.by("id")).stream()
                .map(f -> toDto(f, compteurs.getOrDefault(f.getId(), 0L)))
                .toList();
    }

    @Transactional
    public FormationAdminDto creer(FormationAdminRequest req) {
        Formation f = new Formation();
        f.setCode(genererCode(req.titre()));
        appliquer(f, req);
        f.setActif(req.actif() == null || req.actif());
        return toDto(repo.save(f), 0L);
    }

    @Transactional
    public FormationAdminDto modifier(Long id, FormationAdminRequest req) {
        Formation f = trouver(id);
        appliquer(f, req);
        if (req.actif() != null) f.setActif(req.actif());
        return toDto(f, repo.compterInscritsPour(id));
    }

    @Transactional
    public FormationAdminDto changerActif(Long id, boolean actif) {
        Formation f = trouver(id);
        f.setActif(actif);
        return toDto(f, repo.compterInscritsPour(id));
    }

    private Formation trouver(Long id) {
        return repo.findById(id).orElseThrow(() -> new EntityNotFoundException("Formation introuvable."));
    }

    private void appliquer(Formation f, FormationAdminRequest r) {
        if (r.dateDebut() != null && r.dateFin() != null && r.dateFin().isBefore(r.dateDebut())) {
            throw new IllegalArgumentException("La date de fin doit être postérieure à la date de début.");
        }
        f.setTitre(r.titre().trim());
        f.setDescription(vide(r.description()));
        f.setDetails(vide(r.details()));
        f.setDateDebut(r.dateDebut());
        f.setDateFin(r.dateFin());
        f.setLieu(vide(r.lieu()));
        f.setCout(r.cout());
        String devise = vide(r.devise());
        f.setDevise(devise == null && r.cout() != null ? "FCFA" : devise);
        f.setLien(vide(r.lien()));
    }

    private String vide(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** "Déploiement et Analyse" devient DEPLOIEMENT_ET_ANALYSE, avec un suffixe si le code existe déjà. */
    private String genererCode(String titre) {
        String base = Normalizer.normalize(titre, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        if (base.isEmpty()) base = "FORMATION";
        if (base.length() > 50) base = base.substring(0, 50);
        String code = base;
        int n = 2;
        while (repo.existsByCode(code)) {
            code = base + "_" + n++;
        }
        return code;
    }

    private FormationAdminDto toDto(Formation f, long nbInscrits) {
        return new FormationAdminDto(f.getId(), f.getCode(), f.getTitre(), f.getDescription(),
                f.getDetails(), f.getDateDebut(), f.getDateFin(), f.getLieu(), f.getCout(),
                f.getDevise(), f.getLien(), f.isActif(), nbInscrits);
    }
}