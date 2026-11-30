package edu.uclm.esi.tysweb.bealquileres.model;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "registro_operaciones")
public class RegistroOperacion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Instant fecha;

    @Column(nullable = false, length = 32)
    private String metodo;

    @Column(nullable = false, length = 512)
    private String recurso;

    @Column(columnDefinition = "TEXT")
    private String body;

    @Column(name = "estado", nullable = false)
    private int codigoRespuesta;

    protected RegistroOperacion() {
    }

    public RegistroOperacion(Instant fecha, String metodo, String recurso, String body, int codigoRespuesta) {
        this.fecha = fecha;
        this.metodo = metodo;
        this.recurso = recurso;
        this.body = body;
        this.codigoRespuesta = codigoRespuesta;
    }
}
