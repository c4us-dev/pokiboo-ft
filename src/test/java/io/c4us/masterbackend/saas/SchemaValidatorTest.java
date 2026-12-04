package io.c4us.masterbackend.saas;

import io.c4us.masterbackend.saas.domain.ChampFormulaire;
import io.c4us.masterbackend.saas.domain.TypeChamp;
import io.c4us.masterbackend.saas.service.SchemaValidator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SchemaValidatorTest {

    private final SchemaValidator v = new SchemaValidator();

    private final List<ChampFormulaire> champs = v.validerDefinition(List.of(
            new ChampFormulaire("nom", "Nom", TypeChamp.TEXTE, true, null, null, null, 50),
            new ChampFormulaire("email", "Email", TypeChamp.EMAIL, true, null, null, null, null),
            new ChampFormulaire("age", "Âge", TypeChamp.NOMBRE, false, null, null, null, null),
            new ChampFormulaire("niveau", "Niveau", TypeChamp.LISTE, true, List.of("Débutant", "Avancé", "Débutant"), null, null, null),
            new ChampFormulaire("modules", "Modules", TypeChamp.CHOIX_MULTIPLE, false, List.of("A", "B"), null, null, null),
            new ChampFormulaire("cgu", "J'accepte", TypeChamp.CASE_A_COCHER, true, null, null, null, null)));

    @Test
    void definitionDedoublonneLesOptions() {
        assertThat(champs.get(3).options()).containsExactly("Débutant", "Avancé");
    }

    @Test
    void definitionRefuseClesDupliqueesOuInvalides() {
        var c = new ChampFormulaire("x", "X", TypeChamp.TEXTE, false, null, null, null, null);
        assertThatThrownBy(() -> v.validerDefinition(List.of(c, c))).hasMessageContaining("deux fois");
        var invalide = new ChampFormulaire("1abc", "X", TypeChamp.TEXTE, false, null, null, null, null);
        assertThatThrownBy(() -> v.validerDefinition(List.of(invalide))).hasMessageContaining("Clé invalide");
        var sansOption = new ChampFormulaire("l", "L", TypeChamp.LISTE, false, List.of(), null, null, null);
        assertThatThrownBy(() -> v.validerDefinition(List.of(sansOption))).hasMessageContaining("option");
    }

    @Test
    void reponsesValidesSontNormalisees() {
        var r = v.validerReponses(champs, Map.of("nom", "  Awa ", "email", "AWA@Exemple.com", "age", "31,5",
                "niveau", "Avancé", "modules", List.of("B", "B"), "cgu", true));
        assertThat(r).containsEntry("nom", "Awa").containsEntry("email", "awa@exemple.com")
                .containsEntry("age", new BigDecimal("31.5")).containsEntry("modules", List.of("B"));
        assertThat(v.extraireEmail(champs, r)).isEqualTo("awa@exemple.com");
    }

    @Test
    void reponsesInvalidesSontRefusees() {
        Map<String, Object> base = Map.of("nom", "Awa", "email", "awa@exemple.com", "niveau", "Avancé", "cgu", true);
        assertThatThrownBy(() -> v.validerReponses(champs, with(base, "inconnu", "x"))).hasMessageContaining("inconnu");
        assertThatThrownBy(() -> v.validerReponses(champs, with(base, "email", "pas-un-email"))).hasMessageContaining("email");
        assertThatThrownBy(() -> v.validerReponses(champs, with(base, "niveau", "Expert"))).hasMessageContaining("non autorisé");
        assertThatThrownBy(() -> v.validerReponses(champs, with(base, "cgu", false))).hasMessageContaining("obligatoire");
        assertThatThrownBy(() -> v.validerReponses(champs, with(base, "nom", "x".repeat(51)))).hasMessageContaining("dépasse");
        assertThatThrownBy(() -> v.validerReponses(champs, with(base, "age", "abc"))).hasMessageContaining("nombre");
    }

    private static Map<String, Object> with(Map<String, Object> m, String k, Object val) {
        var copie = new java.util.HashMap<>(m);
        copie.put(k, val);
        return copie;
    }
}
