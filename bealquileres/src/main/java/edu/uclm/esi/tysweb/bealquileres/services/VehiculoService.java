package edu.uclm.esi.tysweb.bealquileres.services;

import java.util.ArrayList;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.TreeSet;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.bealquileres.dao.AlquilerDao;
import edu.uclm.esi.tysweb.bealquileres.dao.FeatureDao;
import edu.uclm.esi.tysweb.bealquileres.dao.MunicipioDao;
import edu.uclm.esi.tysweb.bealquileres.dao.VehiculoDao;
import edu.uclm.esi.tysweb.bealquileres.dto.VehiculoDto;
import edu.uclm.esi.tysweb.bealquileres.model.Feature;
import edu.uclm.esi.tysweb.bealquileres.model.Municipio;
import edu.uclm.esi.tysweb.bealquileres.model.Vehiculo;

@Service
public class VehiculoService {
    private final VehiculoDao dao;
    private final FeatureDao estaciones;
    private final MunicipioDao municipios;
    private final MunicipioService municipioService;
    private final AlquilerDao alquileres;

    public VehiculoService(VehiculoDao dao, FeatureDao estaciones, MunicipioDao municipios,
            MunicipioService municipioService, AlquilerDao alquileres) {
        this.dao = dao;
        this.estaciones = estaciones;
        this.municipios = municipios;
        this.municipioService = municipioService;
        this.alquileres = alquileres;
    }

    public void createVehicles(int quantity) {
        var vehicles = new ArrayList<Vehiculo>();
        for (int i = 0; i < quantity; i++) {
            vehicles.add(new Vehiculo());
        }
        this.dao.saveAll(vehicles);
    }

    @Transactional(readOnly = true)
    public List<VehiculoDto> getVehiculos() {
        return this.dao.findAll().stream().map(VehiculoDto::from).toList();
    }

    @Transactional(readOnly = true)
    public List<VehiculoDto> getFlota(String municipality) {
        Municipio municipio = this.municipios.findByNameIgnoreCase(municipality);
        if (municipio == null) {
            return List.of();
        }
        return this.dao.findByMunicipioOrderById(municipio).stream().map(VehiculoDto::from).toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<VehiculoDto> ubicarVehiculos(String municipality, String stationId, List<Long> vehicleIds) {
        if (vehicleIds.size() != new HashSet<>(vehicleIds).size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La selección contiene bicicletas repetidas.");
        }
        Municipio municipio = this.municipioService.requireLoaded(municipality);
        List<Vehiculo> selected = this.lockFleet(municipio, vehicleIds);
        if (this.alquileres.hasOpenRentalForVehicles(vehicleIds, LocalDateTime.now())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Hay bicicletas de la selección con un alquiler en curso.");
        }

        Feature destination = this.lockStations(municipio, stationId, selected);
        long arrivals = selected.stream().filter(vehicle -> vehicle.getEstacion() == null
                || !stationId.equals(vehicle.getEstacion().getId())).count();
        long occupancy = this.dao.countByEstacion(destination);
        long reserved = this.alquileres.countByEstacionDestinoAndHoraFinIsNull(destination);
        if (arrivals > 0 && occupancy + reserved + arrivals > destination.getCapacidad()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La estación no tiene plazas suficientes.");
        }
        selected.forEach(vehicle -> vehicle.ubicarEn(destination));
        return selected.stream().map(VehiculoDto::from).toList();
    }

    @Transactional
    public VehiculoDto actualizarEstado(String municipality, Long vehicleId, boolean activo, String observacion) {
        Municipio municipio = this.municipios.findByNameIgnoreCase(municipality);
        Vehiculo vehicle = this.lockFleet(municipio, List.of(vehicleId)).getFirst();
        vehicle.actualizarEstado(activo, observacion);
        return VehiculoDto.from(vehicle);
    }

    private List<Vehiculo> lockFleet(Municipio municipio, List<Long> ids) {
        List<Vehiculo> selected = municipio == null ? List.of() : this.dao.findMunicipalVehiclesForUpdate(municipio, ids);
        if (selected.size() != ids.size()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Alguna bicicleta seleccionada no pertenece a tu municipio.");
        }
        return selected;
    }

    private Feature lockStations(Municipio municipio, String targetId, List<Vehiculo> vehicles) {
        var ids = new TreeSet<String>();
        ids.add(targetId);
        for (Vehiculo vehicle : vehicles) {
            if (vehicle.getEstacion() != null) {
                ids.add(vehicle.getEstacion().getId());
            }
        }

        // El orden común de bloqueo también cubre traslados simultáneos en sentidos opuestos.
        Feature destination = null;
        for (String id : ids) {
            Feature station = this.estaciones.findByIdAndMunicipioAndIdeeVerifiedTrue(id, municipio)
                    .orElseThrow(this::stationNotFound);
            if (id.equals(targetId)) {
                destination = station;
            }
        }
        if (destination == null || destination.getCapacidad() == null || destination.getCapacidad() < 1
                || destination.getLatitude() == null || destination.getLongitude() == null) {
            throw this.stationNotFound();
        }
        return destination;
    }

    private ResponseStatusException stationNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No se encontró esa estación de recarga en tu municipio.");
    }
}
