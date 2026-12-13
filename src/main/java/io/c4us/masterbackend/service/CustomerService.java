package io.c4us.masterbackend.service;

import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import io.c4us.masterbackend.domain.Customer;
import io.c4us.masterbackend.repo.CustomerRepo;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
@Transactional(rollbackOn = Exception.class)
@RequiredArgsConstructor
public class CustomerService {

    @Autowired
    private CustomerRepo customerRepo;

    @Autowired
    private io.c4us.masterbackend.repo.StructureRepo structures;

    /** Fiche envoyée par un téléphone : enregistrée seulement si l'admin a activé la collecte des infos client. */
    private boolean collecteCoupee(Customer c) {
        return c.getCodeStructure() == null || structures.findById(c.getCodeStructure())
                .map(s -> !Boolean.TRUE.equals(s.getCollecteClient())).orElse(true);
    }

    private static Customer ignorer(Customer customer) {
        log.info("Fiche client non enregistrée : collecte des infos client désactivée");
        return customer;
    }

    public Customer delCustomer(String id) {
        try {
            Customer customer = getCustomer(id);
            customerRepo.deleteById(id);
            return customer;
        } catch (Exception exception) {
            throw new RuntimeException();
        }
    }

    public Customer getCustomer(String id) {
        return customerRepo.findById(id).orElseThrow(() -> new RuntimeException("Customer Not found"));
    }

    public Page<Customer> getAllCustomer(int page, int size) {
        return customerRepo.findAll(PageRequest.of(page, size, Sort.by("createdDate")));
    }

    // ✅ AJOUT : Récupérer tous les clients d'une structure spécifique
    public List<Customer> getCustomersByStructure(String codeStructure) {
        return customerRepo.findByCodeStructure(codeStructure);
    }

    public Customer updateCustomer(Customer newCustomer) {
        if (collecteCoupee(newCustomer)) return ignorer(newCustomer);
        Optional<Customer> existant = newCustomer.getId() == null ? Optional.empty() : customerRepo.findById(newCustomer.getId());
        if (existant.isEmpty()) return createCustomer(newCustomer);
        Customer c = existant.get();
        appliquer(c, newCustomer);
        return customerRepo.save(c);
    }

    /**
     * Client d'une boutique : un même numéro peut être client de plusieurs boutiques, chacune avec sa fiche
     * et ses points. Si la boutique a déjà ce numéro (créé par une vente, ou depuis un autre téléphone),
     * on met à jour cette fiche plutôt que d'en créer une seconde. Les points ne viennent que des ventes.
     */
    public Customer createCustomer(Customer customer) {
        if (collecteCoupee(customer)) return ignorer(customer);
        Optional<Customer> existant = customer.getId() == null ? Optional.empty() : customerRepo.findById(customer.getId());
        if (existant.isEmpty() && customer.getNumCust() != null && customer.getCodeStructure() != null) {
            existant = customerRepo.findAllByNumCustAndCodeStructure(customer.getNumCust().trim(), customer.getCodeStructure())
                    .stream().findFirst();
        }
        if (existant.isPresent()) {
            Customer c = existant.get();
            appliquer(c, customer);
            return customerRepo.save(c);
        }
        if (customer.getId() == null || customer.getId().isBlank()) customer.setId("CUST-" + java.util.UUID.randomUUID());
        if (customer.getNumCust() != null) customer.setNumCust(customer.getNumCust().trim());
        customer.setNombreDePoints(0.0);
        customer.setVersion(null);
        return customerRepo.save(customer);
    }

    /** Nom, numéro et code ; jamais les points (calculés par le serveur à chaque vente). */
    private static void appliquer(Customer cible, Customer source) {
        if (source.getCustomerName() != null && !source.getCustomerName().isBlank()) cible.setCustomerName(source.getCustomerName().trim());
        if (source.getNumCust() != null && !source.getNumCust().isBlank()) cible.setNumCust(source.getNumCust().trim());
        if (source.getCodePin() != null) cible.setCodePin(source.getCodePin());
        if (cible.getCodeStructure() == null && source.getCodeStructure() != null) cible.setCodeStructure(source.getCodeStructure());
    }

    /** Client par numéro, dans la boutique indiquée (sinon le plus ancien, toutes boutiques). */
    public Optional<Customer> getCustomerByNumCust(String numCust, String codeStructure) {
        if (codeStructure != null && !codeStructure.isBlank()) {
            return customerRepo.findAllByNumCustAndCodeStructure(numCust.trim(), codeStructure).stream().findFirst();
        }
        return customerRepo.findFirstByNumCustOrderByCreatedDateAsc(numCust.trim());
    }
}
