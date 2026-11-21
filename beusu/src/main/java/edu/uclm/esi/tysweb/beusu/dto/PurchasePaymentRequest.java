package edu.uclm.esi.tysweb.beusu.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record PurchasePaymentRequest(
        @NotBlank @Pattern(regexp = "[a-f0-9-]{36}") String reservationId,
        @Min(1) @Max(100) int quantity,
        @NotBlank String customerEmail,
        @NotBlank String municipality,
        @Min(50) @Max(99999999) long amountInCents,
        String paymentIntentId) {}
