package edu.uclm.esi.tysweb.beusu.dto;

public record PurchasePaymentResponse(String paymentIntentId, String clientSecret, State state) {
    public enum State { PENDING, AUTHORIZED, PAID, CANCELLED }
}
