package io.c4us.masterbackend.ressource;



import io.c4us.masterbackend.DTOs.InscriptionRequest;
import io.c4us.masterbackend.DTOs.InscriptionResponse;
import io.c4us.masterbackend.service.InscriptionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/inscriptions")
public class InscriptionResource {

    private final InscriptionService service;

    public InscriptionResource(InscriptionService service) { this.service = service; }

    @PostMapping
    public ResponseEntity<InscriptionResponse> inscrire(@Valid @RequestBody InscriptionRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.inscrire(req));
    }
}