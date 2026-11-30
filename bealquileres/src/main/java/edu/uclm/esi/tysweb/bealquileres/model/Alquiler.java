package edu.uclm.esi.tysweb.bealquileres.model;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "alquiler")
public class Alquiler {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "vehiculo_id", nullable = false)
    private Vehiculo vehiculo;

    @Column(nullable = false)
    private String emailUsuario;

    @Column(unique = true)
    private String paymentIntentId;

    private Integer horas;

    private Long importeCentimos;

    @Column(nullable = false)
    private LocalDateTime horaInicio;

    private LocalDateTime horaFin;

    @Column(length = 36, unique = true)
    private String requestId;

    @Column(unique = true)
    private String activeCitizen;

    @ManyToOne(fetch = FetchType.LAZY)
    private Feature estacionOrigen;

    @ManyToOne(fetch = FetchType.LAZY)
    private Feature estacionDestino;

    @ManyToOne(fetch = FetchType.LAZY)
    private Feature estacionIntermedia;

    private Boolean simulacionIniciada;
    private Boolean inicioCancelado;
    private Double metrosSimulados;
    private Double velocidadSimulada;

    @Column(length = 250)
    private String direccionSimulada;

    protected Alquiler() {
    }

    public Alquiler(
            Vehiculo vehiculo,
            String emailUsuario,
            String paymentIntentId,
            Integer horas,
            Long importeCentimos,
            LocalDateTime horaInicio) {
        this.vehiculo = vehiculo;
        this.emailUsuario = emailUsuario;
        this.paymentIntentId = paymentIntentId;
        this.horas = horas;
        this.importeCentimos = importeCentimos;
        this.horaInicio = horaInicio;
        this.horaFin = horaInicio.plusHours(horas);
    }

    public Long getId() {
        return id;
    }

    public Alquiler(Vehiculo vehiculo, String citizen, String requestId, Feature origin, Feature destination,
            Feature waypoint, LocalDateTime now) {
        this.vehiculo = vehiculo;
        this.emailUsuario = citizen;
        this.activeCitizen = citizen;
        this.requestId = requestId;
        this.estacionOrigen = origin;
        this.estacionDestino = destination;
        this.estacionIntermedia = waypoint;
        this.horaInicio = now;
        this.simulacionIniciada = false;
    }

    public Feature getEstacionOrigen() {
        return estacionOrigen;
    }

    public Feature getEstacionDestino() {
        return estacionDestino;
    }

    public Feature getEstacionIntermedia() {
        return estacionIntermedia;
    }

    public boolean isOpen(LocalDateTime now) {
        return this.horaFin == null || (this.requestId == null && this.horaFin.isAfter(now));
    }

    public boolean hasPendingSimulation() {
        return this.requestId != null && this.horaFin == null && Boolean.FALSE.equals(this.simulacionIniciada);
    }

    public void markSimulationStarted() {
        this.simulacionIniciada = true;
    }

    public void registrarDevolucion(LocalDateTime hora) {
        if (this.horaFin == null) {
            this.horaFin = hora;
            this.activeCitizen = null;
        }
    }

    public void cancelarInicio(LocalDateTime hora) {
        this.registrarDevolucion(hora);
        this.inicioCancelado = true;
    }

    public boolean inicioCancelado() {
        return Boolean.TRUE.equals(this.inicioCancelado);
    }

    public double getMetrosSimulados() {
        return this.metrosSimulados == null ? 0 : this.metrosSimulados;
    }

    public Double getVelocidadSimulada() {
        return this.velocidadSimulada;
    }

    public String getDireccionSimulada() {
        return this.direccionSimulada;
    }

    public void registrarProgreso(double metros, double velocidad, String direccion) {
        this.metrosSimulados = metros;
        this.velocidadSimulada = velocidad;
        this.direccionSimulada = direccion;
        this.markSimulationStarted();
    }

    public Vehiculo getVehiculo() {
        return vehiculo;
    }

    public String getEmailUsuario() {
        return emailUsuario;
    }

    public String getPaymentIntentId() {
        return paymentIntentId;
    }

    public Integer getHoras() {
        return horas;
    }

    public Long getImporteCentimos() {
        return importeCentimos;
    }

    public LocalDateTime getHoraInicio() {
        return horaInicio;
    }

    public LocalDateTime getHoraFin() {
        return horaFin;
    }
}
