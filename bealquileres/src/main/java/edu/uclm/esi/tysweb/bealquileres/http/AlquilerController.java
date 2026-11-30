package edu.uclm.esi.tysweb.bealquileres.http;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import edu.uclm.esi.tysweb.bealquileres.services.AlquilerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/alquileres")
public class AlquilerController {
    public record AlquilerDto(Long id, Long vehicleId, String matricula, LocalDateTime horaInicio,
            LocalDateTime horaFin, String state, String origen, String destino) {}
    public record VehiculoAlquilableDto(Long id, String matricula, Double bateria) {}
    public record EstacionDto(String id, String nombre, String numero, String municipio,
            double distanciaMetros, double latitud, double longitud) {}
    public record Disponibilidad(EstacionDto estacion, List<VehiculoAlquilableDto> bicicletas, double radioAlquilerMetros) {}
    public record EstacionesMunicipio(String municipio, List<EstacionDto> estaciones) {}
    public record RutaAPie(double distanciaMetros, String trazado) {}

    public record CrearAlquilerRequest(
            @NotNull UUID requestId, @NotNull @Positive Long vehicleId,
            @NotBlank @Size(max = 36) String estacionId, @NotNull Double latitud, @NotNull Double longitud) {}

    private final AlquilerService alquilerService;

    public AlquilerController(AlquilerService alquilerService) {
        this.alquilerService = alquilerService;
    }

    @GetMapping("/disponibles")
    public Disponibilidad disponibilidad(@RequestParam double latitud, @RequestParam double longitud) {
        return this.alquilerService.disponibilidad(latitud, longitud);
    }

    @GetMapping("/estaciones")
    public EstacionesMunicipio estaciones(@RequestParam double latitud, @RequestParam double longitud) {
        return this.alquilerService.estacionesDelMunicipio(latitud, longitud);
    }

    @GetMapping("/ruta-a-pie")
    public RutaAPie rutaAPie(@RequestParam double latitud, @RequestParam double longitud,
            @RequestParam @NotBlank @Size(max = 36) String estacionId) {
        return this.alquilerService.rutaAPie(latitud, longitud, estacionId);
    }

    @GetMapping("/mios")
    public List<AlquilerDto> getAlquileresUsuario(@RequestAttribute("authenticatedUserEmail") String email) {
        return this.alquilerService.getAlquileresUsuario(email);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AlquilerDto crearAlquiler(@Valid @RequestBody CrearAlquilerRequest request,
            @RequestAttribute("authenticatedUserEmail") String email,
            @RequestAttribute("authenticatedRentalAccessPaid") boolean paid) {
        return this.alquilerService.crearAlquiler(email, paid, request);
    }
}
