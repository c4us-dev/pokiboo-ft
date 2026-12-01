package io.c4us.masterbackend.service;

import io.c4us.masterbackend.DTOs.FormationDto;
import io.c4us.masterbackend.repo.FormationRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class FormationService {

    private final FormationRepository repo;

    public FormationService(FormationRepository repo) { this.repo = repo; }

    public List<FormationDto> lister() {
        return repo.findByActifTrueOrderByIdAsc().stream()
                .map(f -> new FormationDto(f.getCode(), f.getTitre(), f.getDescription(),
                        f.getDetails(), f.getDateDebut(), f.getDateFin(), f.getLieu(),
                        f.getCout(), f.getDevise()))
                .toList();
    }
}