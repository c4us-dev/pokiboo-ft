package io.c4us.masterbackend.service;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Profils de départ au premier démarrage, et rattachement des comptes existants à chaque démarrage. */
@Component
public class ProfilBootstrap implements ApplicationRunner {

    private final ProfilService service;

    public ProfilBootstrap(ProfilService service) { this.service = service; }

    @Override
    public void run(ApplicationArguments args) { service.initialiser(); }
}
