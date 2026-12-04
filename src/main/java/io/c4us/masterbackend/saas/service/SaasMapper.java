package io.c4us.masterbackend.saas.service;

import io.c4us.masterbackend.saas.domain.Formulaire;
import io.c4us.masterbackend.saas.domain.Organisation;
import io.c4us.masterbackend.saas.domain.Soumission;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.FormulaireDto;
import io.c4us.masterbackend.saas.dto.FormulaireDtos.SoumissionDto;
import io.c4us.masterbackend.saas.dto.OrgDtos.OrganisationDto;
import org.springframework.stereotype.Component;

@Component
public class SaasMapper {

    private final SaasUrls urls;

    public SaasMapper(SaasUrls urls) { this.urls = urls; }

    public OrganisationDto organisation(Organisation o) {
        return new OrganisationDto(o.getId(), o.getSlug(), o.getNom(), urls.logo(o), o.getCouleur(),
                o.getEmailContact(), o.getReseaux(), o.getStatut(), o.getCommissionFixe(), o.getCommissionPourcentage(),
                o.getCreatedAt());
    }

    public FormulaireDto formulaire(Formulaire f, Totaux t) {
        return new FormulaireDto(f.getId(), f.getSlug(), f.getTitre(), f.getDescription(), f.getStatut(),
                f.getChamps(), f.getPrix(), f.getDevise(), f.getCapacite(), f.getOuverture(), f.getFermeture(),
                f.isEmailUnique(), f.getMessageConfirmation(), urls.formulaire(f), urls.logoFormulaire(f),
                f.getDetails(), urls.affiche(f), urls.partage(f),
                f.getCreatedAt(), f.getUpdatedAt(),
                t.inscriptions(), t.montant(), t.commission(), t.payees(), t.montantPaye());
    }

    public SoumissionDto soumission(Soumission s) {
        return new SoumissionDto(s.getId(), s.getDonnees(), s.getEmail(), s.getStatut(), s.getMontant(),
                s.getCommission(), s.getDevise(), s.getCreatedAt(), s.getPayeLe(), s.getReferencePaiement());
    }
}
