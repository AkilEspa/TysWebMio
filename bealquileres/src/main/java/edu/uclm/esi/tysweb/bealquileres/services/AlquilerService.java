package edu.uclm.esi.tysweb.bealquileres.services;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeSet;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.bealquileres.dao.AlquilerDao;
import edu.uclm.esi.tysweb.bealquileres.dao.FeatureDao;
import edu.uclm.esi.tysweb.bealquileres.dao.MunicipioDao;
import edu.uclm.esi.tysweb.bealquileres.dao.VehiculoDao;
import edu.uclm.esi.tysweb.bealquileres.http.AlquilerController.AlquilerDto;
import edu.uclm.esi.tysweb.bealquileres.http.AlquilerController.CrearAlquilerRequest;
import edu.uclm.esi.tysweb.bealquileres.http.AlquilerController.Disponibilidad;
import edu.uclm.esi.tysweb.bealquileres.http.AlquilerController.EstacionDto;
import edu.uclm.esi.tysweb.bealquileres.http.AlquilerController.EstacionesMunicipio;
import edu.uclm.esi.tysweb.bealquileres.http.AlquilerController.RutaAPie;
import edu.uclm.esi.tysweb.bealquileres.http.AlquilerController.VehiculoAlquilableDto;
import edu.uclm.esi.tysweb.bealquileres.model.Alquiler;
import edu.uclm.esi.tysweb.bealquileres.model.Feature;
import edu.uclm.esi.tysweb.bealquileres.model.Municipio;
import edu.uclm.esi.tysweb.bealquileres.model.Vehiculo;
import edu.uclm.esi.tysweb.bealquileres.services.SimuladorClient.InicioViaje;

@Service
public class AlquilerService {
    private static final Logger LOGGER = LoggerFactory.getLogger(AlquilerService.class);
    private static final double EARTH_RADIUS_METERS = 6_371_000;
    private final AlquilerDao alquilerDao;
    private final VehiculoDao vehiculoDao;
    private final FeatureDao featureDao;
    private final MunicipioDao municipioDao;
    private final MunicipioUbicacionClient municipalBoundaries;
    private final CartoCiudadWalkingClient walkingRoutes;
    private final SimuladorClient simulator;
    private final TransactionTemplate tx;
    private final double radioAlquilerMetros;

    public AlquilerService(AlquilerDao alquilerDao, VehiculoDao vehiculoDao, FeatureDao featureDao,
            MunicipioDao municipioDao, MunicipioUbicacionClient municipalBoundaries,
            CartoCiudadWalkingClient walkingRoutes, SimuladorClient simulator, PlatformTransactionManager transactions,
            @Value("${app.rental.station-radius-metres:75}") double radioAlquilerMetros) {
        this.alquilerDao = alquilerDao;
        this.vehiculoDao = vehiculoDao;
        this.featureDao = featureDao;
        this.municipioDao = municipioDao;
        this.municipalBoundaries = municipalBoundaries;
        this.walkingRoutes = walkingRoutes;
        this.simulator = simulator;
        if (!Double.isFinite(radioAlquilerMetros) || radioAlquilerMetros <= 0) {
            throw new IllegalArgumentException("El radio de alquiler debe ser positivo.");
        }
        this.radioAlquilerMetros = radioAlquilerMetros;
        this.tx = new TransactionTemplate(transactions);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Transactional(readOnly = true)
    public Disponibilidad disponibilidad(double latitude, double longitude) {
        validatePosition(latitude, longitude);
        var assignment = this.nearestStation(latitude, longitude);
        if (assignment.isEmpty()) return new Disponibilidad(null, List.of(), this.radioAlquilerMetros);

        StationDistance chosen = assignment.get();
        Feature station = chosen.station();
        var summary = this.describeStation(chosen, station.getMunicipio().getName());
        var bikes = this.vehiculoDao.findVehiculosAlquilables(station, LocalDateTime.now()).stream()
                .map(bike -> new VehiculoAlquilableDto(bike.getId(), bike.getMatricula(), bike.getBateria())).toList();
        return new Disponibilidad(summary, bikes, this.radioAlquilerMetros);
    }

    public EstacionesMunicipio estacionesDelMunicipio(double latitude, double longitude) {
        validatePosition(latitude, longitude);
        var name = this.municipalBoundaries.findMunicipality(latitude, longitude);
        if (name.isEmpty()) return new EstacionesMunicipio(null, List.of());

        Municipio town = this.municipioDao.findByNameIgnoreCase(name.get());
        if (town == null) return new EstacionesMunicipio(name.get(), List.of());
        var stations = this.featureDao.findAllByMunicipioAndIdeeVerifiedTrueAndCapacidadIsNotNullOrderByNameAsc(town)
                .stream().filter(AlquilerService::validStation)
                .map(station -> new StationDistance(station, distance(station, latitude, longitude)))
                .sorted(Comparator.comparingDouble(StationDistance::distance)
                        .thenComparing(candidate -> candidate.station().getId()))
                .map(candidate -> this.describeStation(candidate, town.getName())).toList();
        return new EstacionesMunicipio(town.getName(), stations);
    }

    private EstacionDto describeStation(StationDistance candidate, String municipality) {
        Feature station = candidate.station();
        return new EstacionDto(station.getId(), station.getName(), station.getNumber(), municipality,
                candidate.distance(), station.getLatitude(), station.getLongitude());
    }

    public RutaAPie rutaAPie(double latitude, double longitude, String stationId) {
        validatePosition(latitude, longitude);
        Feature station = this.featureDao.findByIdAndIdeeVerifiedTrueAndCapacidadIsNotNull(stationId)
                .filter(AlquilerService::validStation)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No se encontró la estación."));
        return this.walkingRoutes.getRoute(latitude, longitude, station.getLatitude(), station.getLongitude());
    }

    private record StationDistance(Feature station, double distance) {}

    private Optional<StationDistance> nearestStation(double latitude, double longitude) {
        return this.featureDao.findAllByIdeeVerifiedTrueAndCapacidadIsNotNull().stream()
                .filter(AlquilerService::validStation)
                .map(station -> new StationDistance(station, distance(station, latitude, longitude)))
                .min(Comparator.comparingDouble(StationDistance::distance)
                        .thenComparing(candidate -> candidate.station().getId()));
    }

    @Transactional(readOnly = true)
    public List<AlquilerDto> getAlquileresUsuario(String email) {
        return this.alquilerDao.findByEmailUsuarioIgnoreCaseOrderByHoraInicioDesc(email).stream().map(this::toDto).toList();
    }

    public AlquilerDto crearAlquiler(String email, boolean paid, CrearAlquilerRequest request) {
        if (!paid) {
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED, "Paga la cuota única de alta para alquilar.");
        }
        validatePosition(request.latitud(), request.longitud());
        String citizen = email.strip().toLowerCase(Locale.ROOT);
        this.simulator.requireConfigured();

        Long id;
        try {
            id = this.tx.execute(status -> this.reserve(citizen, request));
        } catch (DataIntegrityViolationException exception) {
            var existing = this.alquilerDao.findByRequestId(request.requestId().toString());
            if (existing.isPresent()) {
                id = this.checkRetry(existing.get(), citizen, request);
            } else if (this.alquilerDao.hasOpenRentalForCitizen(citizen, LocalDateTime.now())) {
                throw openRental();
            } else {
                throw exception;
            }
        }

        this.iniciarSimulacion(id, false);
        Long rentalId = id;
        return this.tx.execute(status -> this.toDto(this.alquilerDao.findById(rentalId).orElseThrow()));
    }

    private Long reserve(String citizen, CrearAlquilerRequest request) {
        var existing = this.alquilerDao.findByRequestId(request.requestId().toString());
        if (existing.isPresent()) return this.checkRetry(existing.get(), citizen, request);

        Vehiculo bike = this.vehiculoDao.findForUpdate(request.vehicleId())
                .orElseThrow(AlquilerService::unavailable);
        // Una repetición concurrente puede haber terminado mientras esperábamos la bicicleta.
        existing = this.alquilerDao.findByRequestId(request.requestId().toString());
        if (existing.isPresent()) return this.checkRetry(existing.get(), citizen, request);
        LocalDateTime now = LocalDateTime.now();
        if (this.alquilerDao.hasOpenRentalForCitizen(citizen, now)) throw openRental();

        if (!Boolean.TRUE.equals(bike.getActivo()) || bike.getBateria() == null || !(bike.getBateria() > 0)
                || bike.getMunicipio() == null || bike.getEstacion() == null
                || !request.estacionId().equals(bike.getEstacion().getId())
                || this.alquilerDao.hasOpenRentalForVehicles(List.of(bike.getId()), now)) {
            throw unavailable();
        }
        Feature origin = bike.getEstacion();
        if (!validStation(origin)) throw unavailable();
        if (this.nearestStation(request.latitud(), request.longitud())
                .filter(nearest -> nearest.station().getId().equals(origin.getId())).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Vuelve a buscar la estación más cercana para alquilar.");
        }
        if (distance(origin, request.latitud(), request.longitud()) > this.radioAlquilerMetros) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Acércate a la estación para retirar la bicicleta.");
        }

        String originId = origin.getId();
        Feature candidate = this.featureDao
                .findStationsWithFreeSlots(bike.getMunicipio()).stream()
                .filter(AlquilerService::validStation)
                .filter(station -> distance(station, origin.getLatitude(), origin.getLongitude()) > 0)
                .min(Comparator.<Feature>comparingDouble(station -> distance(station, origin.getLatitude(), origin.getLongitude()))
                        .thenComparing(Feature::getId))
                .orElse(origin);
        Feature lockedOrigin = null;
        Feature lockedDestination = null;
        var ids = new TreeSet<>(List.of(originId, candidate.getId()));
        for (String stationId : ids) {
            Feature station = this.featureDao.findByIdAndMunicipioAndIdeeVerifiedTrue(stationId, bike.getMunicipio())
                    .filter(AlquilerService::validStation).orElseThrow(AlquilerService::unavailable);
            if (stationId.equals(originId)) lockedOrigin = station;
            else lockedDestination = station;
        }
        if (lockedDestination == null || !this.hasSpace(lockedDestination, 0)) {
            lockedDestination = lockedOrigin;
        }
        if (!this.hasSpace(lockedDestination, lockedDestination == lockedOrigin ? 1 : 0)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No hay una plaza de destino para este viaje.");
        }
        Feature waypoint = this.randomWaypoint(bike.getMunicipio(), lockedOrigin, lockedDestination);
        bike.retirarDeEstacion(now);
        return this.alquilerDao.saveAndFlush(new Alquiler(bike, citizen, request.requestId().toString(),
                lockedOrigin, lockedDestination, waypoint, now))
                .getId();
    }

    private Feature randomWaypoint(Municipio town, Feature origin, Feature destination) {
        var candidates = this.featureDao.findAllByMunicipioAndIdeeVerifiedTrueAndCapacidadIsNotNullOrderByNameAsc(town)
                .stream().filter(AlquilerService::validStation)
                .filter(station -> distance(station, origin.getLatitude(), origin.getLongitude()) > 0)
                .filter(station -> distance(station, destination.getLatitude(), destination.getLongitude()) > 0)
                .toList();
        return candidates.isEmpty() ? null : candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
    }

    private boolean hasSpace(Feature station, int departing) {
        return this.vehiculoDao.countByEstacion(station) + this.alquilerDao.countReservedSlots(station)
                - departing < station.getCapacidad();
    }

    private Long checkRetry(Alquiler rental, String citizen, CrearAlquilerRequest request) {
        if (!rental.getEmailUsuario().equals(citizen) || !rental.getVehiculo().getId().equals(request.vehicleId())
                || !rental.getEstacionOrigen().getId().equals(request.estacionId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La solicitud corresponde a otro alquiler.");
        }
        return rental.getId();
    }

    @Scheduled(fixedDelayString = "${app.rental.simulation-retry}", initialDelayString = "${app.rental.simulation-retry}")
    public void reintentarSimulaciones() {
        this.alquilerDao.findOpenSimulationIds().forEach(id -> this.iniciarSimulacion(id, true));
    }

    private void iniciarSimulacion(Long id, boolean recovery) {
        InicioViaje plan = this.tx.execute(status -> this.alquilerDao.findOpenSimulation(id)
                .filter(rental -> recovery || rental.hasPendingSimulation())
                .map(rental -> {
                    Feature waypoint = rental.getEstacionIntermedia();
                    return new InicioViaje(rental.getVehiculo().getId(), rental.getEstacionOrigen().getId(),
                            rental.getEstacionDestino().getId(), waypoint == null ? null : waypoint.getId(),
                            rental.getVehiculo().getBateria(), rental.getMetrosSimulados());
                })
                .orElse(null));
        if (plan == null) return;
        try {
            this.simulator.startRental(id, plan);
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == HttpStatus.UNPROCESSABLE_CONTENT.value()) {
                this.tx.executeWithoutResult(status -> this.cancelarInicio(id, plan.vehicleId()));
                return;
            }
            LOGGER.warn("Inicio de simulación pendiente para el alquiler {} (HTTP {})", id, exception.getStatusCode().value());
            return;
        } catch (RestClientException | ResponseStatusException exception) {
            LOGGER.warn("Inicio de simulación pendiente para el alquiler {} ({})", id, exception.getClass().getSimpleName());
            return;
        }
        this.tx.executeWithoutResult(status -> this.alquilerDao.markSimulationStarted(id));
    }

    private void cancelarInicio(Long id, Long vehicleId) {
        Vehiculo bike = this.vehiculoDao.findForUpdate(vehicleId).orElseThrow();
        var rental = this.alquilerDao.findForUpdate(id).orElseThrow();
        if (!rental.hasPendingSimulation()) return;

        Feature origin = this.featureDao.findByIdAndMunicipioAndIdeeVerifiedTrue(
                rental.getEstacionOrigen().getId(), bike.getMunicipio()).filter(AlquilerService::validStation).orElse(null);
        if (origin == null || !this.hasSpace(origin, 1)) {
            LOGGER.warn("No se pudo liberar el alquiler {} porque la estación de origen no tiene plaza.", id);
            return;
        }

        LocalDateTime now = LocalDateTime.now();
        bike.ubicarEn(origin, now);
        rental.cancelarInicio(now);
        LOGGER.warn("Alquiler {} cancelado tras el rechazo de la ruta por el simulador.", id);
    }

    private AlquilerDto toDto(Alquiler rental) {
        String state = rental.inicioCancelado() ? "CANCELLED" : !rental.isOpen(LocalDateTime.now()) ? "ENDED"
                : rental.hasPendingSimulation() ? "START_PENDING" : "IN_PROGRESS";
        return new AlquilerDto(rental.getId(), rental.getVehiculo().getId(), rental.getVehiculo().getMatricula(),
                rental.getHoraInicio(), rental.getHoraFin(), state, stationName(rental.getEstacionOrigen()),
                stationName(rental.getEstacionDestino()));
    }

    private static String stationName(Feature station) {
        if (station == null) return null;
        String name = station.getName() == null || station.getName().isBlank() ? "Estación" : station.getName();
        return station.getNumber() == null ? name : name + " " + station.getNumber();
    }

    private static boolean validStation(Feature station) {
        return station.getCapacidad() != null && station.getCapacidad() > 0 && station.getLatitude() != null
                && station.getLongitude() != null && Double.isFinite(station.getLatitude())
                && Double.isFinite(station.getLongitude());
    }

    private static void validatePosition(double latitude, double longitude) {
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude) || Math.abs(latitude) > 90 || Math.abs(longitude) > 180) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Las coordenadas no son válidas.");
        }
    }

    private static double distance(Feature station, double latitude, double longitude) {
        double dLat = Math.toRadians(station.getLatitude() - latitude);
        double dLon = Math.toRadians(station.getLongitude() - longitude);
        double a = Math.pow(Math.sin(dLat / 2), 2) + Math.cos(Math.toRadians(latitude))
                * Math.cos(Math.toRadians(station.getLatitude())) * Math.pow(Math.sin(dLon / 2), 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.sqrt(Math.min(1, a)));
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "La bicicleta ya no está disponible en esa estación.");
    }

    private static ResponseStatusException openRental() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Debes devolver la bicicleta anterior antes de alquilar otra.");
    }
}
