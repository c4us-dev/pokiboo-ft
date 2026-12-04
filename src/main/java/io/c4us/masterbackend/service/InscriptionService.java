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

import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

@Service
public class InscriptionService {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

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

        List<Formation> formations = formationRepo.findByCodeInAndActifTrue(req.formations());
        if (formations.size() != req.formations().size()) {
            throw new IllegalArgumentException(
                    "Une ou plusieurs formations sont inconnues ou fermées aux inscriptions.");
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
        List<InscriptionMailService.FormationInfo> infos = formations.stream().map(this::info).toList();
        mailService.envoyerConfirmation(email, i.getPrenom(), infos);

        return new InscriptionResponse(i.getId(),
                "Inscription enregistrée. Un email de confirmation vous a été envoyé.", titres);
    }

    private InscriptionMailService.FormationInfo info(Formation f) {
        String dates = null;
        if (f.getDateDebut() != null) {
            boolean periode = f.getDateFin() != null && !f.getDateFin().equals(f.getDateDebut());
            dates = periode
                    ? "Du " + FMT.format(f.getDateDebut()) + " au " + FMT.format(f.getDateFin())
                    : "Le " + FMT.format(f.getDateDebut());
        }
        String cout = "Gratuit";
        if (f.getCout() != null && f.getCout().signum() > 0) {
            NumberFormat nf = NumberFormat.getInstance(Locale.FRANCE);
            nf.setMaximumFractionDigits(2);
            cout = nf.format(f.getCout()) + (f.getDevise() == null ? "" : " " + f.getDevise());
        }
        return new InscriptionMailService.FormationInfo(f.getTitre(), dates, f.getLieu(), cout, f.getLien());
    }
}