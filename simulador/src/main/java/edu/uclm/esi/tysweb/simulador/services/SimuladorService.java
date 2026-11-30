package edu.uclm.esi.tysweb.simulador.services;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.simulador.dao.FeatureDao;
import edu.uclm.esi.tysweb.simulador.dao.MunicipioDao;
import edu.uclm.esi.tysweb.simulador.dto.GeneracionDto;
import edu.uclm.esi.tysweb.simulador.dto.GeneracionElementDto;
import edu.uclm.esi.tysweb.simulador.dto.InicioAlquilerRequest;
import edu.uclm.esi.tysweb.simulador.dto.Instruction;
import edu.uclm.esi.tysweb.simulador.dto.MunicipioDto;
import edu.uclm.esi.tysweb.simulador.dto.PuntoRutaDto;
import edu.uclm.esi.tysweb.simulador.dto.RouteResponse;
import edu.uclm.esi.tysweb.simulador.dto.VehiculoDto;
import edu.uclm.esi.tysweb.simulador.exceptions.RouteException;
import edu.uclm.esi.tysweb.simulador.model.Feature;
import edu.uclm.esi.tysweb.simulador.model.Municipio;
import edu.uclm.esi.tysweb.simulador.model.Vehiculo;
import edu.uclm.esi.tysweb.simulador.model.VehiculoList;

@Service
public class SimuladorService {
    private static final Logger LOGGER = LoggerFactory.getLogger(SimuladorService.class);
    @Autowired
    private CartoCiudadRouteClient cartoCiudadRouteClient;
    @Autowired
    private MunicipioDao municipioDao;
    @Autowired
    private FeatureDao featureDao;
    @Autowired
    private AlquileresClient alquileres;

    private final AtomicInteger demoMatricula = new AtomicInteger(-1);
    private final static int MAX = 20;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

    private final Map<String, VehiculoList> vehiculosPorMunicipio = new ConcurrentHashMap<>();
    private final Map<Long, InicioAlquilerRequest> alquileresIniciados = new ConcurrentHashMap<>();
    private final Map<Long, Viaje> viajes = new ConcurrentHashMap<>();

    private static class Viaje {
        final Vehiculo bike;
        final VehiculoList municipalBikes;
        volatile boolean arrived;
        double reportedMetres;

        Viaje(Vehiculo bike, VehiculoList municipalBikes) {
            this.bike = bike;
            this.municipalBikes = municipalBikes;
            this.reportedMetres = bike.getPosicion().metres();
        }
    }

    public void iniciarAlquiler(long id, InicioAlquilerRequest request) {
        InicioAlquilerRequest registered = this.alquileresIniciados.computeIfAbsent(id, key -> {
            this.arrancarAlquiler(id, request);
            return request;
        });
        if (!registered.sameTrip(request)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El alquiler ya está asociado a otra ruta.");
        }
    }

    private void arrancarAlquiler(long id, InicioAlquilerRequest request) {
        Feature origin = this.featureDao.findById(request.originStationId()).orElseThrow(SimuladorService::invalidStations);
        Feature destination = this.featureDao.findById(request.destinationStationId()).orElseThrow(SimuladorService::invalidStations);
        if (origin.getMunicipio() == null || destination.getMunicipio() == null
                || !origin.getMunicipio().getId().equals(destination.getMunicipio().getId())
                || !hasCoordinates(origin) || !hasCoordinates(destination)) {
            throw invalidStations();
        }

        Feature waypoint = null;
        if (request.waypointStationId() != null) {
            waypoint = this.featureDao.findById(request.waypointStationId()).orElseThrow(SimuladorService::invalidStations);
            if (waypoint.getMunicipio() == null || !origin.getMunicipio().getId().equals(waypoint.getMunicipio().getId())
                    || !hasCoordinates(waypoint) || sameCoordinates(origin, waypoint) || sameCoordinates(destination, waypoint)) {
                throw invalidStations();
            }
        } else if (sameCoordinates(origin, destination)) {
            waypoint = this.featureDao.findWaypoints(origin.getMunicipio().getId(), origin.getLatitude(),
                    origin.getLongitude(), PageRequest.of(0, 1)).stream().findFirst()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT,
                            "Se necesita otro punto de interés para simular una ruta circular."));
        }

        List<Instruction> route;
        if (waypoint != null) {
            route = new ArrayList<>(this.getInstructions(origin, waypoint));
            route.addAll(this.getInstructions(waypoint, destination));
        } else {
            route = this.getInstructions(origin, destination);
        }

        Vehiculo bike = new Vehiculo(request.vehicleId(), origin, destination, request.battery(), request.metres());
        bike.setRuta(route);
        // La FK municipal ya se comprobó. Se obtiene el nombre sin depender de una sesión JPA abierta.
        String city = this.municipioDao.findById(origin.getMunicipio().getId())
                .orElseThrow(SimuladorService::invalidStations).getName();
        VehiculoList bikes = this.vehiculosPorMunicipio.computeIfAbsent(city, key -> new VehiculoList());
        Viaje trip = new Viaje(bike, bikes);
        this.viajes.put(id, trip);
        bikes.add(bike);
        try {
            bike.arrancar(arrived -> {
                if (arrived) {
                    trip.arrived = true;
                } else {
                    this.viajes.remove(id, trip);
                    bikes.remove(bike);
                    this.alquileresIniciados.remove(id, request);
                }
            });
        } catch (IllegalArgumentException exception) {
            this.viajes.remove(id, trip);
            bikes.remove(bike);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "CartoCiudad devolvió una ruta inválida.", exception);
        }
    }

    @Scheduled(fixedDelayString = "${app.simulador.report-delay}", initialDelayString = "${app.simulador.report-delay}")
    public void informarViajes() {
        this.viajes.forEach((id, trip) -> {
            boolean arrived = trip.arrived;
            var position = trip.bike.getPosicion();
            if (!arrived && position.metres() <= trip.reportedMetres) return;
            String street = position.street();
            if (street != null && street.length() > 250) street = street.substring(0, 250);
            var report = new AlquileresClient.Posicion(trip.bike.getMatricula(), trip.bike.getDestino().getId(),
                    position.metres(), position.latitude(), position.longitude(), arrived ? 0 : position.kmh(), street);
            try {
                this.alquileres.informar(id, report, arrived);
                trip.reportedMetres = position.metres();
                if (arrived) {
                    trip.municipalBikes.remove(trip.bike);
                    this.viajes.remove(id, trip);
                }
            } catch (RestClientException exception) {
                LOGGER.warn("Notificación de simulación pendiente para el alquiler {} ({})",
                        id, exception.getClass().getSimpleName());
            }
        });
    }

    private List<Instruction> getInstructions(Feature origin, Feature destination) {
        try {
            RouteResponse response = this.getRoute(origin, destination);
            if (response != null && response.instructionsData() != null
                    && response.instructionsData().instruction() != null && !response.instructionsData().instruction().isEmpty()) {
                return response.instructionsData().instruction();
            }
        } catch (RouteException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "No se pudo consultar la ruta en CartoCiudad.", exception);
        }
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "CartoCiudad no devolvió una ruta.");
    }

    private static boolean hasCoordinates(Feature point) {
        return point.getLatitude() != null && Double.isFinite(point.getLatitude())
                && point.getLongitude() != null && Double.isFinite(point.getLongitude());
    }

    private static boolean sameCoordinates(Feature first, Feature second) {
        return first.getLatitude().equals(second.getLatitude()) && first.getLongitude().equals(second.getLongitude());
    }

    private static ResponseStatusException invalidStations() {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Las estaciones de la ruta no son válidas.");
    }

    public void simular(String city, boolean random) {
        if (random) 
            this.simulacionAleatoria(city);
        else 
            this.simulacionFija();
    }

    private void simulacionFija() {
        Feature origen = this.featureDao.findById("6b946b19-6939-4b7d-908a-4a55ce10ab1f").get();
        Feature destino = this.featureDao.findById("4523882d-ae38-4d17-907c-567f1600bbb3").get();
        RouteResponse route = this.getRoute(origen, destino);

        VehiculoList vehiculos = this.getVehiculosEnCiudad("Ciudad Real");
        Vehiculo v = new Vehiculo(this.demoMatricula.getAndDecrement(), origen, destino);
        v.setRuta(route.instructionsData().instruction());
        vehiculos.add(v);
        v.arrancar(arrived -> vehiculos.remove(v));
    }

    public void simulacionAleatoria(String city) {
        VehiculoList vehiculos = this.getVehiculosEnCiudad(city);

        this.scheduler.scheduleAtFixedRate(() -> {
            if (vehiculos.size() < MAX) {
                generateBicycle(city);
            }
        }, 0, 1, TimeUnit.SECONDS);
    }

    public GeneracionDto generateBicycle(String city) {
        GeneracionDto result = new GeneracionDto(city);
        Municipio municipio = this.municipioDao.findByName(city);
        if (municipio==null) {
            result.setResponseType("error");
            result.setResponse("No se encuentra el municipio " + city);
            return result;
        }

        result.setResponseType("todo OK");
        Feature origen, destino;
        origen = this.featureDao.findRandomByMunicipio(municipio.getId());
        destino = null;
        do {
            destino = this.featureDao.findRandomByMunicipio(municipio.getId());
        } while (destino.getId().equals(origen.getId()));

        int matricula = this.demoMatricula.getAndDecrement();
        Vehiculo vehiculo = new Vehiculo(matricula, origen, destino);
        GeneracionElementDto element = new GeneracionElementDto(matricula);
        try {
            RouteResponse ruta = getRoute(origen, destino);
            vehiculo.setRuta(ruta.instructionsData().instruction());
            VehiculoList vehiculos = this.getVehiculosEnCiudad(city);
            vehiculos.add(vehiculo);
            vehiculo.arrancar(arrived -> vehiculos.remove(vehiculo));
            element.setArrancado(true);
            
        } catch (Exception e) {
            result.setResponseType("algún error");
            element.setArrancado(false);
            element.setError(e.getMessage());
        }
        result.addElement(element);
        return result;
    }

    private VehiculoList getVehiculosEnCiudad(String city) {
        Municipio municipio = this.municipioDao.findByName(city);
        if (municipio==null)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Municipio no encontrado (" + city + ")");

        return this.vehiculosPorMunicipio.computeIfAbsent(city, key -> new VehiculoList());
    }

    private RouteResponse getRoute(Feature origen, Feature destino) {
        RouteResponse route = cartoCiudadRouteClient.getRoute(
                origen.getLatitude(),
                origen.getLongitude(),
                destino.getLatitude(),
                destino.getLongitude());
        return route;
    }

    public List<VehiculoDto> getVehiculos(String city) {
        VehiculoList vehiculos = this.getVehiculosEnCiudad(city);
        return vehiculos.getVehiculos().stream()
                .map(v -> {
                    var position = v.getPosicion();
                    return new VehiculoDto(String.format("%04d", v.getMatricula()),
                            v.getOrigen().getLatitude(), v.getOrigen().getLongitude(), v.getOrigen().getName(),
                            v.getDestino().getLatitude(), v.getDestino().getLongitude(), v.getDestino().getName(),
                            position.latitude(), position.longitude(), position.street(), position.kmh(), position.metres(),
                            position.battery());
                })
                .toList();
    }

    private Vehiculo findVehiculo(String city, long matricula) {
        VehiculoList vehiculos = this.getVehiculosEnCiudad(city);
        return vehiculos.getVehiculos().stream()
                .filter(v -> v.getMatricula()==matricula)
                .findFirst()
                .orElse(null);
    }

    public List<PuntoRutaDto> getRuta(String city, long matricula) {
        Vehiculo vehiculo = this.findVehiculo(city, matricula);
        if (vehiculo == null) 
            return List.of();
        return vehiculo.getRuta();
    }

    public List<MunicipioDto> getCities() {
        List<MunicipioDto> cities = new ArrayList<>();
        for (Municipio municipio : this.municipioDao.findAll()) {
            Double latitude = municipio.getLatitude();
            Double longitude = municipio.getLongitude();

            if (latitude == null || longitude == null) {
                Object[] center = this.featureDao.findCenterByMunicipioId(municipio.getId());
                if (center != null && center.length >= 2 &&
                    center[0] instanceof Number centerLatitude &&
                    center[1] instanceof Number centerLongitude) {
                    latitude = centerLatitude.doubleValue();
                    longitude = centerLongitude.doubleValue();
                }
            }

            if (latitude != null && !Double.isFinite(latitude)) {
                latitude = null;
            }
            if (longitude != null && !Double.isFinite(longitude)) {
                longitude = null;
            }

            cities.add(new MunicipioDto(municipio.getName(), latitude, longitude));
        }
        return cities;
    }
}
