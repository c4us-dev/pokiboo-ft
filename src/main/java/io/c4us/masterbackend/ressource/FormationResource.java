package io.c4us.masterbackend.ressource;

import io.c4us.masterbackend.DTOs.FormationDto;
import io.c4us.masterbackend.service.FormationService;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/formations")
public class FormationResource {

    private final FormationService service;

    public FormationResource(FormationService service) { this.service = service; }

    @GetMapping
    public List<FormationDto> lister() { return service.lister(); }
}