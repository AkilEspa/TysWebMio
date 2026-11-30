package edu.uclm.esi.tysweb.beusu.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

@Entity
@Table(name = "firmas_ciudadanas")
public class FirmaCiudadana {
    public static final int MAX_PNG_BYTES = 96 * 1024;

    @Id
    @Column(length = 36)
    private String usuarioId;

    @Lob
    @Column(nullable = false, length = MAX_PNG_BYTES)
    private byte[] png;

    protected FirmaCiudadana() {}

    public FirmaCiudadana(String usuarioId, byte[] png) {
        this.usuarioId = usuarioId;
        this.png = png;
    }

    public byte[] getPng() {
        return this.png;
    }
}
