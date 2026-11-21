package edu.uclm.esi.tysweb.bealquileres.services;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.bealquileres.dao.AlquilerDao;
import edu.uclm.esi.tysweb.bealquileres.dao.FeatureDao;
import edu.uclm.esi.tysweb.bealquileres.dao.VehiculoDao;
import edu.uclm.esi.tysweb.bealquileres.http.AlquilerController.AlquilerDto;
import edu.uclm.esi.tysweb.bealquileres.http.AlquilerController.CrearAlquilerRequest;
import edu.uclm.esi.tysweb.bealquileres.http.AlquilerController.Disponibilidad;
import edu.uclm.esi.tysweb.bealquileres.http.AlquilerController.EstacionDto;
import edu.uclm.esi.tysweb.bealquileres.http.AlquilerController.VehiculoAlquilableDto;
import edu.uclm.esi.tysweb.bealquileres.model.Alquiler;
import edu.uclm.esi.tysweb.bealquileres.model.Feature;
import edu.uclm.esi.tysweb.bealquileres.model.Vehiculo;
import edu.uclm.esi.tysweb.bealquileres.services.SimuladorClient.InicioViaje;

@Service
public class AlquilerService {
    private static final Logger LOGGER = LoggerFactory.getLogger(AlquilerService.class);
    private static final double EARTH_RADIUS_METERS = 6_371_000;
    private final AlquilerDao alquilerDao;
    private final VehiculoDao vehiculoDao;
    private final FeatureDao featureDao;
    private final SimuladorClient simulator;
    private final TransactionTemplate tx;
    private final double stationRadius;

    public AlquilerService(AlquilerDao alquilerDao, VehiculoDao vehiculoDao, FeatureDao featureDao,
            SimuladorClient simulator, PlatformTransactionManager transactions,
            @Value("${app.rental.station-radius-meters}") double stationRadius) {
        if (!Double.isFinite(stationRadius) || stationRadius <= 0) {
            throw new IllegalArgumentException("El radio de las estaciones debe ser positivo.");
        }
        this.alquilerDao = alquilerDao;
        this.vehiculoDao = vehiculoDao;
        this.featureDao = featureDao;
        this.simulator = simulator;
        this.tx = new TransactionTemplate(transactions);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.stationRadius = stationRadius;
    }

    @Transactional(readOnly = true)
    public Disponibilidad disponibilidad(double latitude, double longitude) {
        validatePosition(latitude, longitude);
        record Nearby(Feature station, double distance) {}
        var nearby = this.featureDao.findAllByIdeeVerifiedTrueAndCapacidadIsNotNull().stream()
                .filter(AlquilerService::validStation)
                .map(station -> new Nearby(station, distance(station, latitude, longitude)))
                .filter(candidate -> candidate.distance() <= this.stationRadius)
                .min(Comparator.comparingDouble(Nearby::distance).thenComparing(n -> n.station().getId()));
        if (nearby.isEmpty()) return new Disponibilidad(null, List.of());

        Feature station = nearby.get().station();
        var summary = new EstacionDto(station.getId(), station.getName(), station.getNumber(), station.getMunicipio().getName());
        var bikes = this.vehiculoDao.findVehiculosAlquilables(station, LocalDateTime.now()).stream()
                .map(bike -> new VehiculoAlquilableDto(bike.getId(), bike.getMatricula(), bike.getBateria())).toList();
        return new Disponibilidad(summary, bikes);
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
        if (distance(origin, request.latitud(), request.longitud()) > this.stationRadius) {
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
        bike.retirarDeEstacion(now);
        return this.alquilerDao.saveAndFlush(new Alquiler(bike, citizen, request.requestId().toString(),
                lockedOrigin, lockedDestination, now))
                .getId();
    }

    private boolean hasSpace(Feature station, int departing) {
        return this.vehiculoDao.countByEstacion(station) + this.alquilerDao.countByEstacionDestinoAndHoraFinIsNull(station)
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
                .map(rental -> new InicioViaje(rental.getVehiculo().getId(), rental.getEstacionOrigen().getId(),
                        rental.getEstacionDestino().getId(), rental.getVehiculo().getBateria(), rental.getMetrosSimulados()))
                .orElse(null));
        if (plan == null) return;
        try {
            this.simulator.startRental(id, plan);
        } catch (RestClientException | ResponseStatusException exception) {
            LOGGER.warn("Inicio de simulación pendiente para el alquiler {} ({})", id, exception.getClass().getSimpleName());
            return;
        }
        this.tx.executeWithoutResult(status -> this.alquilerDao.markSimulationStarted(id));
    }

    private AlquilerDto toDto(Alquiler rental) {
        String state = !rental.isOpen(LocalDateTime.now()) ? "ENDED"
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
