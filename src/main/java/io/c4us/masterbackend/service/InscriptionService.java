package io.c4us.masterbackend.service;

import io.c4us.masterbackend.DTOs.InscriptionRequest;
import io.c4us.masterbackend.DTOs.InscriptionResponse;
import io.c4us.masterbackend.domain.Formation;
import io.c4us.masterbackend.domain.Inscription;
import io.c4us.masterbackend.exception.ConflictException;
import io.c4us.masterbackend.repo.FormationRepository;
import io.c4us.masterbackend.repo.InscriptionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;

@Service
public class InscriptionService {

    private final InscriptionRepository inscriptionRepo;
    private final FormationRepository formationRepo;
    private final InscriptionMailService mailService;

    public InscriptionService(InscriptionRepository inscriptionRepo,
                              FormationRepository formationRepo,
                              InscriptionMailService mailService) {
        this.inscriptionRepo = inscriptionRepo;
        this.formationRepo = formationRepo;
        this.mailService = mailService;
    }

    @Transactional
    public InscriptionResponse inscrire(InscriptionRequest req) {
        String email = req.email().trim().toLowerCase();

        if (inscriptionRepo.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("Cette adresse email est déjà inscrite.");
        }

        List<Formation> formations = formationRepo.findByCodeIn(req.formations());
        if (formations.size() != req.formations().size()) {
            throw new IllegalArgumentException("Une ou plusieurs formations sont inconnues.");
        }

        Inscription i = new Inscription();
        i.setNom(req.nom().trim());
        i.setPrenom(req.prenom().trim());
        i.setEmail(email);
        i.setTelephone(req.telephone());
        i.setOrganisation(req.organisation());
        i.setFonction(req.fonction());
        i.setProfil(req.profil());
        i.setFormations(new HashSet<>(formations));
        inscriptionRepo.save(i);

        List<String> titres = formations.stream().map(Formation::getTitre).toList();
        mailService.envoyerConfirmation(email, i.getPrenom(), titres);

        return new InscriptionResponse(i.getId(),
                "Inscription enregistrée. Un email de confirmation vous a été envoyé.", titres);
    }
}