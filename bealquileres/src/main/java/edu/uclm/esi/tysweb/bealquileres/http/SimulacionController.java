package edu.uclm.esi.tysweb.bealquileres.http;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.bealquileres.services.SeguimientoAlquilerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/internal/simulacion/alquileres/{id}")
public class SimulacionController {
    public record Posicion(@NotNull @Positive Long vehicleId, @NotBlank @Size(max = 36) String destinationStationId,
            @NotNull Double metres, @NotNull Double latitude, @NotNull Double longitude,
            @NotNull Double kmh, @Size(max = 250) String street) {}

    private final SeguimientoAlquilerService tracking;
    private final byte[] key;

    public SimulacionController(SeguimientoAlquilerService tracking, @Value("${app.simulador.service-key}") String key) {
        this.tracking = tracking;
        this.key = key.isBlank() ? new byte[0] : key.getBytes(StandardCharsets.UTF_8);
    }

    @PutMapping("/progreso")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void progreso(@PathVariable long id, @Valid @RequestBody Posicion position,
            @RequestHeader(name = "X-Simulation-Service-Key", defaultValue = "") String provided) {
        this.registrar(id, position, provided, false);
    }

    @PutMapping("/llegada")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void llegada(@PathVariable long id, @Valid @RequestBody Posicion position,
            @RequestHeader(name = "X-Simulation-Service-Key", defaultValue = "") String provided) {
        this.registrar(id, position, provided, true);
    }

    private void registrar(long id, Posicion position, String provided, boolean arrival) {
        if (this.key.length == 0) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "El servicio de simulación no está configurado.");
        }
        if (!MessageDigest.isEqual(this.key, provided.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Acceso reservado al simulador.");
        }
        if (id <= 0 || !Double.isFinite(position.metres()) || position.metres() < 0
                || !Double.isFinite(position.latitude()) || Math.abs(position.latitude()) > 90
                || !Double.isFinite(position.longitude()) || Math.abs(position.longitude()) > 180
                || !Double.isFinite(position.kmh()) || position.kmh() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La posición de la bicicleta no es válida.");
        }
        this.tracking.registrar(id, position, arrival);
    }
}
