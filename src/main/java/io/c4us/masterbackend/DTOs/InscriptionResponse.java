package io.c4us.masterbackend.DTOs;


import java.util.List;

public record InscriptionResponse(Long id, String message, List<String> formations) {}