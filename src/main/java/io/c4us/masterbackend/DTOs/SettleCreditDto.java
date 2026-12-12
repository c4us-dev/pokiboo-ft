package io.c4us.masterbackend.DTOs;
import lombok.Data;

@Data
public class SettleCreditDto {
    private Double amountPaid;    // Montant saisi dans le dialogue Flutter
    private String paymentMethod; // Mode choisi (Espèces, Orange Money, etc.)
    private String userId;        // Qui enregistre le règlement (caissier, ou vendeur avec le QR)
    private String codeValidation; // Code QR du caissier scanné par le vendeur (« PKB1:<id>:<secret> »)
}