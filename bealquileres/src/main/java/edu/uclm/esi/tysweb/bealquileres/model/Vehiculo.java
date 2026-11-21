package edu.uclm.esi.tysweb.bealquileres.model;

import java.time.Duration;
import java.time.LocalDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Column;

@Entity 
public class Vehiculo {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Double latitud;
    private Double longitud;

    private Double distanciaTotal = 0.0;
    private Double bateria = 100.0;
    private LocalDateTime recargaDesde;

    private Boolean activo = true;

    @Column(length = 500)
    private String observacion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "estacion_id")
    private Feature estacion;

    @Column
    private String paymentIntentId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reserva_compra_id")
    private ReservaCompra reservaCompra;

    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "municipio_id", nullable = true)
    private Municipio municipio;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Double getLatitud() {
        return latitud;
    }

    public void setLatitud(Double latitud) {
        this.latitud = latitud;
    }

    public Double getLongitud() {
        return longitud;
    }

    public void setLongitud(Double longitud) {
        this.longitud = longitud;
    }

    public Double getDistanciaTotal() {
        return distanciaTotal;
    }

    public void setDistanciaTotal(Double distanciaTotal) {
        this.distanciaTotal = distanciaTotal;
    }

    public Double getBateria() {
        return this.bateriaEn(LocalDateTime.now());
    }

    public double bateriaEn(LocalDateTime now) {
        double charge = this.bateria == null ? 0 : this.bateria;
        if (this.estacion != null && this.recargaDesde != null && now.isAfter(this.recargaDesde)) {
            charge += Duration.between(this.recargaDesde, now).toMillis() * 100.0 / Duration.ofHours(4).toMillis();
        }
        return Math.clamp(charge, 0, 100);
    }

    public void setBateria(Double bateria) {
        this.bateria = bateria;
    }

    public Boolean getActivo() {
        return activo;
    }

    public void setActivo(Boolean activo) {
        this.activo = activo;
    }

    public String getObservacion() {
        return observacion;
    }

    public Feature getEstacion() {
        return estacion;
    }

    public void ubicarEn(Feature estacion) {
        this.ubicarEn(estacion, LocalDateTime.now());
    }

    public void ubicarEn(Feature estacion, LocalDateTime now) {
        this.bateria = this.bateriaEn(now);
        this.recargaDesde = now;
        this.estacion = estacion;
        this.latitud = estacion.getLatitude();
        this.longitud = estacion.getLongitude();
    }

    public void retirarDeEstacion(LocalDateTime now) {
        this.bateria = this.bateriaEn(now);
        this.recargaDesde = null;
        this.estacion = null;
    }

    public void registrarMovimiento(double latitude, double longitude, double metros) {
        this.latitud = latitude;
        this.longitud = longitude;
        this.distanciaTotal = (this.distanciaTotal == null ? 0 : this.distanciaTotal) + metros;
        this.bateria = Math.max(0, this.getBateria() - metros * 100 / 50_000);
    }

    public void actualizarEstado(boolean activo, String observacion) {
        this.activo = activo;
        this.observacion = observacion == null || observacion.isBlank() ? null : observacion.strip();
    }

    public String getMatricula() {
        return String.format("%04d", this.id);
    }

    public Municipio getMunicipio() {
        return municipio;
    }

    public void setMunicipio(Municipio municipio) {
        this.municipio = municipio;
    }

    public String getPaymentIntentId() {
        return paymentIntentId;
    }

    public void setPaymentIntentId(String paymentIntentId) {
        this.paymentIntentId = paymentIntentId;
    }

    public ReservaCompra getReservaCompra() {
        return reservaCompra;
    }

    public void setReservaCompra(ReservaCompra reservaCompra) {
        this.reservaCompra = reservaCompra;
    }
}
