package edu.uclm.esi.tysweb.simulador.http;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.simulador.dto.InicioAlquilerRequest;
import edu.uclm.esi.tysweb.simulador.services.SimuladorService;

@RestController
public class SimulacionAlquilerController {
    private final SimuladorService simulator;
    private final String serviceKey;

    public SimulacionAlquilerController(SimuladorService simulator, @Value("${app.simulador.service-key}") String serviceKey) {
        this.simulator = simulator;
        this.serviceKey = serviceKey;
    }

    @PostMapping("/simulador/alquileres/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void iniciarAlquiler(@PathVariable long id,
            @RequestHeader(name = "X-Simulation-Service-Key", defaultValue = "") String key,
            @RequestBody InicioAlquilerRequest request) {
        if (this.serviceKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "La simulación de alquileres no está configurada.");
        }
        if (!MessageDigest.isEqual(this.serviceKey.getBytes(StandardCharsets.UTF_8), key.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Acceso reservado a bealquileres.");
        }
        if (id <= 0 || request.vehicleId() == null || request.vehicleId() <= 0
                || invalidStationId(request.originStationId()) || invalidStationId(request.destinationStationId())
                || (request.waypointStationId() != null && invalidStationId(request.waypointStationId()))
                || request.battery() == null || !Double.isFinite(request.battery())
                || request.battery() < 0 || request.battery() > 100
                || request.metres() == null || !Double.isFinite(request.metres()) || request.metres() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Datos de simulación incorrectos.");
        }
        this.simulator.iniciarAlquiler(id, request);
    }

    private static boolean invalidStationId(String id) {
        return id == null || id.isBlank() || id.length() > 36;
    }
}
