package edu.uclm.esi.tysweb.bealquileres.services;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.bealquileres.dao.AlquilerDao;
import edu.uclm.esi.tysweb.bealquileres.dao.FeatureDao;
import edu.uclm.esi.tysweb.bealquileres.dao.MunicipioDao;
import edu.uclm.esi.tysweb.bealquileres.dao.VehiculoDao;
import edu.uclm.esi.tysweb.bealquileres.dto.FeatureResponseDto;
import edu.uclm.esi.tysweb.bealquileres.dto.VehiculoSimulador;
import edu.uclm.esi.tysweb.bealquileres.model.Alquiler;
import edu.uclm.esi.tysweb.bealquileres.model.Feature;
import edu.uclm.esi.tysweb.bealquileres.model.Vehiculo;
import edu.uclm.esi.tysweb.bealquileres.services.SimuladorClient.PuntoRuta;

@Service
public class MapaService {
    public record Centro(double latitude, double longitude) {}

    public record EstadoMapa(String municipio, Centro centro, List<FeatureResponseDto> estaciones,
            List<BicicletaMapa> bicicletas) {}

    public record BicicletaMapa(Long id, String matricula, Double latitud, Double longitud, double bateria, boolean activo,
            String estado, String estacion, String destino, Double metros, Double kmh, String direccion) {}

    private final SimuladorClient simulator;
    private final MunicipioDao municipios;
    private final MunicipioService municipioService;
    private final FeatureDao features;
    private final VehiculoDao vehiculos;
    private final AlquilerDao alquileres;

    public MapaService(SimuladorClient simulator, MunicipioDao municipios, MunicipioService municipioService,
            FeatureDao features, VehiculoDao vehiculos, AlquilerDao alquileres) {
        this.simulator = simulator;
        this.municipios = municipios;
        this.municipioService = municipioService;
        this.features = features;
        this.vehiculos = vehiculos;
        this.alquileres = alquileres;
    }

    @Transactional(readOnly = true)
    public EstadoMapa consultar(String city) {
        var town = this.municipios.findByNameIgnoreCase(city);
        if (town == null || !town.hasLoadedFeatures()) return new EstadoMapa(city, null, List.of(), List.of());

        Map<Long, Alquiler> trips = this.alquileres.findOpenTrips(town).stream()
                .collect(Collectors.toMap(rental -> rental.getVehiculo().getId(), Function.identity()));
        var bikes = this.vehiculos.findByMunicipioOrderById(town).stream()
                .map(bike -> toMap(bike, trips.get(bike.getId()))).toList();
        var stations = this.municipioService.getEstaciones(town.getName());
        Centro center = this.features.findByMunicipioAndIdeeVerifiedTrue(town, PageRequest.of(0, 1)).stream()
                .filter(point -> point.getLatitude() != null && point.getLongitude() != null)
                .findFirst().map(point -> new Centro(point.getLatitude(), point.getLongitude())).orElse(null);
        return new EstadoMapa(town.getName(), center, stations, bikes);
    }

    public List<PuntoRuta> getRuta(String city, Long vehicleId) {
        if (!this.vehiculos.existsByIdAndMunicipio_NameIgnoreCase(vehicleId, city)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "La bicicleta no pertenece a tu municipio.");
        }
        return this.simulator.getRuta(city, vehicleId);
    }

    public List<VehiculoSimulador> getVehiculos(String city) {
        return this.simulator.getVehiculos(city);
    }

    private static BicicletaMapa toMap(Vehiculo bicycle, Alquiler trip) {
        Feature station = bicycle.getEstacion();
        String state = trip != null ? trip.hasPendingSimulation() ? "PREPARANDO_VIAJE" : "EN_VIAJE"
                : station != null ? "ESTACIONADA" : "SIN_UBICACION";
        return new BicicletaMapa(bicycle.getId(), bicycle.getMatricula(), bicycle.getLatitud(), bicycle.getLongitud(),
                bicycle.getBateria(), Boolean.TRUE.equals(bicycle.getActivo()), state, name(station),
                trip == null ? null : name(trip.getEstacionDestino()), trip == null ? null : trip.getMetrosSimulados(),
                trip == null ? null : trip.getVelocidadSimulada(), trip == null ? null : trip.getDireccionSimulada());
    }

    private static String name(Feature station) {
        if (station == null) return null;
        String name = station.getName() == null || station.getName().isBlank() ? "Estación" : station.getName();
        return station.getNumber() == null ? name : name + " " + station.getNumber();
    }
}
