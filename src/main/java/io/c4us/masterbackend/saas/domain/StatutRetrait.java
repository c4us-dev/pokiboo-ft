package io.c4us.masterbackend.saas.domain;

/** DEMANDE : en attente de traitement par la plateforme. PAYE : fonds envoyés. REFUSE / ANNULE : somme rendue au solde. */
public enum StatutRetrait { DEMANDE, PAYE, REFUSE, ANNULE }
