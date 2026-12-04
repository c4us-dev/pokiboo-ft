package io.c4us.masterbackend.saas.repo;

import io.c4us.masterbackend.saas.domain.Soumission;
import io.c4us.masterbackend.saas.domain.StatutSoumission;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SoumissionRepo extends JpaRepository<Soumission, UUID> {

    Page<Soumission> findByFormulaireIdAndOrganisationId(UUID formulaireId, UUID organisationId, Pageable p);

    List<Soumission> findByFormulaireIdOrderByCreatedAt(UUID formulaireId);

    Optional<Soumission> findByIdAndOrganisationId(UUID id, UUID organisationId);

    boolean existsByFormulaireIdAndEmailIgnoreCaseAndStatutNot(UUID formulaireId, String email, StatutSoumission statut);

    long countByFormulaireIdAndStatutNot(UUID formulaireId, StatutSoumission statut);

    long countByFormulaireId(UUID formulaireId);

    /** Agrégat par organisation sur une période (inscriptions non annulées). */
    interface LigneStats {
        UUID getOrganisationId();
        String getNom();
        String getSlug();
        long getInscriptions();
        BigDecimal getMontant();
        BigDecimal getCommission();
    }

    @Query("""
           select o.id as organisationId, o.nom as nom, o.slug as slug,
                  count(s) as inscriptions,
                  coalesce(sum(s.montant), 0) as montant,
                  coalesce(sum(s.commission), 0) as commission
           from Soumission s join s.organisation o
           where s.statut <> io.c4us.masterbackend.saas.domain.StatutSoumission.ANNULEE
             and s.createdAt >= :debut and s.createdAt < :fin
           group by o.id, o.nom, o.slug
           order by count(s) desc
           """)
    List<LigneStats> statsParOrganisation(Instant debut, Instant fin);

    interface LigneFormulaire {
        UUID getFormulaireId();
        String getTitre();
        long getInscriptions();
        BigDecimal getMontant();
        BigDecimal getCommission();
    }

    @Query("""
           select f.id as formulaireId, f.titre as titre,
                  count(s) as inscriptions,
                  coalesce(sum(s.montant), 0) as montant,
                  coalesce(sum(s.commission), 0) as commission
           from Soumission s join s.formulaire f
           where s.organisation.id = :organisationId
             and s.statut <> io.c4us.masterbackend.saas.domain.StatutSoumission.ANNULEE
             and s.createdAt >= :debut and s.createdAt < :fin
           group by f.id, f.titre
           order by count(s) desc
           """)
    List<LigneFormulaire> statsParFormulaire(UUID organisationId, Instant debut, Instant fin);

    /** Totaux depuis l'origine d'un formulaire (inscriptions non annulées). */
    interface TotauxFormulaire {
        UUID getFormulaireId();
        long getInscriptions();
        BigDecimal getMontant();
        BigDecimal getCommission();
        long getPayees();
        BigDecimal getMontantPaye();
        BigDecimal getCommissionPayee();
    }

    String TOTAUX = """
           select s.formulaire.id as formulaireId,
                  count(s) as inscriptions,
                  coalesce(sum(s.montant), 0) as montant,
                  coalesce(sum(s.commission), 0) as commission,
                  sum(case when s.payeLe is not null then 1 else 0 end) as payees,
                  coalesce(sum(case when s.payeLe is not null then s.montant else 0 end), 0) as montantPaye,
                  coalesce(sum(case when s.payeLe is not null then s.commission else 0 end), 0) as commissionPayee
           from Soumission s
           where s.statut <> io.c4us.masterbackend.saas.domain.StatutSoumission.ANNULEE
           """;

    @Query(TOTAUX + " and s.organisation.id = :organisationId group by s.formulaire.id")
    List<TotauxFormulaire> totauxParFormulaire(UUID organisationId);

    @Query(TOTAUX + " and s.formulaire.id = :formulaireId group by s.formulaire.id")
    Optional<TotauxFormulaire> totauxFormulaire(UUID formulaireId);
}
