package edu.uclm.esi.tysweb.bealquileres.http;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.bealquileres.dto.VehiculoDto;
import edu.uclm.esi.tysweb.bealquileres.services.VehiculoService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/vehiculos")
@Tag(name = "Vehículos", description = "Inventario de bicicletas")
public class VehiculoController {

    public record UbicacionRequest(@NotBlank @Size(max = 36) String estacionId,
            @NotEmpty List<@NotNull @DecimalMin("1") @DecimalMax("9223372036854775807")
                    @Digits(integer = 19, fraction = 0) BigDecimal> vehiculoIds) {}

    public record EstadoRequest(@NotNull Boolean activo, @Size(max = 500) String observacion) {}

    private final VehiculoService service;

    public VehiculoController(VehiculoService service) {
        this.service = service;
    }

    @PostMapping("/createVehicles")
    public void createVehicles(@RequestBody int quantity) {
        if (quantity < 1 || quantity > 1000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona entre 1 y 1000 bicicletas.");
        }
        this.service.createVehicles(quantity);
    }

    @GetMapping("/getVehiculos")
    public List<VehiculoDto> getVehiculos(@RequestAttribute("authenticatedMunicipality") String municipio) {
        return this.service.getVehiculos().stream()
                .filter(vehicle -> vehicle.municipio() == null || municipio.equalsIgnoreCase(vehicle.municipio()))
                .toList();
    }

    @GetMapping("/flota")
    public List<VehiculoDto> getFlota(@RequestAttribute("authenticatedMunicipality") String municipio) {
        return this.service.getFlota(municipio);
    }

    @PostMapping("/ubicaciones")
    public List<VehiculoDto> ubicar(@RequestAttribute("authenticatedMunicipality") String municipio,
            @Valid @RequestBody UbicacionRequest request) {
        List<Long> ids = request.vehiculoIds().stream().map(BigDecimal::longValueExact).toList();
        return this.service.ubicarVehiculos(municipio, request.estacionId(), ids);
    }

    @PutMapping("/{id}/estado")
    public VehiculoDto actualizarEstado(@RequestAttribute("authenticatedMunicipality") String municipio,
            @PathVariable Long id, @Valid @RequestBody EstadoRequest request) {
        return this.service.actualizarEstado(municipio, id, request.activo(), request.observacion());
    }
}
