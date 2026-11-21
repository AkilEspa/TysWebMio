package edu.uclm.esi.tysweb.bealquileres.model;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(indexes = {
        @Index(columnList = "buyer, municipio_id, created_at"),
        @Index(columnList = "state, expires_at")
})
public class ReservaCompra {
    public enum State { RESERVED, CAPTURING, COMPLETED, EXPIRED }

    @Id @Column(length = 36)
    private String id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Municipio municipio;
    @Column(nullable = false)
    private String buyer;
    @Column(nullable = false)
    private int quantity;
    @Column(nullable = false)
    private long unitPriceInCents;
    @Column(nullable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private Instant expiresAt;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private State state;
    @Column(unique = true)
    private String paymentIntentId;
    @Column(nullable = false)
    private boolean intentClosed;

    protected ReservaCompra() {}

    public ReservaCompra(Municipio municipio, String buyer, int quantity, long unitPriceInCents,
            Instant createdAt, Instant expiresAt) {
        this.id = UUID.randomUUID().toString();
        this.municipio = municipio;
        this.buyer = buyer;
        this.quantity = quantity;
        this.unitPriceInCents = unitPriceInCents;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.state = State.RESERVED;
    }

    public String getId() { return id; }
    public Municipio getMunicipio() { return municipio; }
    public String getBuyer() { return buyer; }
    public int getQuantity() { return quantity; }
    public long getUnitPriceInCents() { return unitPriceInCents; }
    public long getAmountInCents() { return unitPriceInCents * quantity; }
    public Instant getExpiresAt() { return expiresAt; }
    public State getState() { return state; }
    public String getPaymentIntentId() { return paymentIntentId; }
    public boolean isIntentClosed() { return intentClosed; }

    public boolean hasExpired(Instant now) {
        return state == State.RESERVED && !expiresAt.isAfter(now);
    }

    public void linkPayment(String paymentIntentId) { this.paymentIntentId = paymentIntentId; }
    public void startCapture() { this.state = State.CAPTURING; }
    public void complete() { this.state = State.COMPLETED; }
    public void expire() { this.state = State.EXPIRED; }
    public void closeIntent() { this.intentClosed = true; }
}
