package edu.uclm.esi.tysweb.bealquileres.http;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import edu.uclm.esi.tysweb.bealquileres.dto.FeatureResponseDto;
import edu.uclm.esi.tysweb.bealquileres.services.MunicipioService;
import edu.uclm.esi.tysweb.bealquileres.services.MunicipioService.EstadoMunicipio;
import edu.uclm.esi.tysweb.bealquileres.services.MunicipioService.PaginaPuntos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/municipios")
@Tag(name = "Municipios", description = "Gestión del municipio de la sesión")
public class MunicipioController {

    private final MunicipioService municipioService;

    public MunicipioController(MunicipioService municipioService) {
        this.municipioService = municipioService;
    }

    @GetMapping("/estado")
    public EstadoMunicipio estado(@RequestAttribute("authenticatedMunicipality") String municipio) {
        return this.municipioService.estado(municipio);
    }

    @GetMapping("/getNumeroDeDirecciones")
    @Operation(summary = "Devuelve el número de direcciones del municipio de la sesión")
    public int getNumeroDeCalles(@RequestAttribute("authenticatedMunicipality") String municipio) {
        return this.municipioService.getNumeroDeDirecciones(municipio);
    }

    @PostMapping("/load")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Carga los puntos de interés del municipio de la sesión")
    public EstadoMunicipio load(@RequestParam(defaultValue = "false") boolean progress,
            @RequestAttribute("authenticatedMunicipality") String municipio) {
        return this.municipioService.load(municipio, progress);
    }

    @GetMapping("/puntos")
    public PaginaPuntos getFeatures(@RequestAttribute("authenticatedMunicipality") String municipio,
            @RequestParam(defaultValue = "") @Size(max = 120) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "30") @Min(1) @Max(100) int size) {
        return this.municipioService.getFeatures(municipio, q, page, size);
    }

    @PostMapping({"/estaciones", "/setEstacion"})
    @ResponseStatus(HttpStatus.CREATED)
    public FeatureResponseDto setEstacion(@Valid @RequestBody SetEstacionDtoRequest request,
            @RequestAttribute("authenticatedMunicipality") String municipio) {
        return this.municipioService.setEstacion(municipio, request.puntoId(), request.capacidad().intValueExact());
    }

    @GetMapping({"/estaciones", "/getEstaciones/{municipio}"})
    public List<FeatureResponseDto> getEstaciones(@RequestAttribute("authenticatedMunicipality") String municipio) {
        return this.municipioService.getEstaciones(municipio);
    }
}
