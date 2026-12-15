package io.c4us.masterbackend.ressource;

import io.c4us.masterbackend.DTOs.ProfilDto;
import io.c4us.masterbackend.service.ProfilService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Profils pour l'app : choix du profil d'un membre, et fonctionnalités ouvertes à un profil. */
@RestController
@RequestMapping("/profil")
public class ProfilRessource {

    private final ProfilService service;

    public ProfilRessource(ProfilService service) { this.service = service; }

    /** Profils proposés pour un membre ; avec {@code business}, seulement ceux que son offre permet. */
    @GetMapping
    public List<ProfilDto> assignables(@RequestParam(value = "business", required = false) String business) {
        return service.assignables(business);
    }

    @GetMapping("/droits")
    public ProfilDto droits(@RequestParam("profil") String profil) { return service.droitsDe(profil); }
}
