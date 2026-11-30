package edu.uclm.esi.tysweb.bealquileres.services;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.bealquileres.dao.FeatureDao;
import edu.uclm.esi.tysweb.bealquileres.dao.AlquilerDao;
import edu.uclm.esi.tysweb.bealquileres.dao.MunicipioDao;
import edu.uclm.esi.tysweb.bealquileres.dao.VehiculoDao;
import edu.uclm.esi.tysweb.bealquileres.dao.VehiculoDao.OcupacionEstacion;
import edu.uclm.esi.tysweb.bealquileres.dto.FeatureDto;
import edu.uclm.esi.tysweb.bealquileres.dto.FeatureResponseDto;
import edu.uclm.esi.tysweb.bealquileres.model.Feature;
import edu.uclm.esi.tysweb.bealquileres.model.Municipio;
import jakarta.persistence.EntityManager;

@Service
public class MunicipioService {

    public record EstadoMunicipio(boolean cargado, long totalPuntos) {}

    public record PaginaPuntos(List<FeatureResponseDto> puntos, int pagina, int totalPaginas, long totalPuntos) {}

    private final CartoCiudadClient cartoCiudadClient;
    private final MunicipioDao municipioDao;
    private final FeatureDao featureDao;
    private final VehiculoDao vehiculoDao;
    private final AlquilerDao alquilerDao;
    private final SseService sseService;
    private final EntityManager entityManager;
    private final TransactionTemplate transactions;

    public MunicipioService(CartoCiudadClient cartoCiudadClient, MunicipioDao municipioDao, FeatureDao featureDao,
            VehiculoDao vehiculoDao, AlquilerDao alquilerDao, SseService sseService, EntityManager entityManager,
            PlatformTransactionManager transactionManager) {
        this.cartoCiudadClient = cartoCiudadClient;
        this.municipioDao = municipioDao;
        this.featureDao = featureDao;
        this.vehiculoDao = vehiculoDao;
        this.alquilerDao = alquilerDao;
        this.sseService = sseService;
        this.entityManager = entityManager;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public EstadoMunicipio load(String name, boolean progress) {
        Municipio existing = this.municipioDao.findByNameIgnoreCase(name);
        if (existing != null && existing.hasLoadedFeatures()) {
            throw alreadyLoaded();
        }

        List<FeatureDto> features = this.cartoCiudadClient.loadMunicipality(name, processed -> {
            if (progress) {
                this.sseService.send(name, "progress", processed);
            }
        });
        if (features.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "IDEE no devolvió direcciones para este municipio.");
        }

        try {
            this.transactions.executeWithoutResult(status -> this.saveMunicipality(name, existing, features));
        } catch (DataIntegrityViolationException exception) {
            Municipio saved = this.municipioDao.findByNameIgnoreCase(name);
            if (saved != null && saved.hasLoadedFeatures()) {
                throw alreadyLoaded();
            }
            throw exception;
        }
        if (progress) {
            this.sseService.send(name, "completed", features.size());
        }
        return new EstadoMunicipio(true, features.size());
    }

    private void saveMunicipality(String name, Municipio existing, List<FeatureDto> features) {
        Municipio municipality = existing == null ? null : this.municipioDao.findByNameForUpdate(existing.getName());
        var previous = new HashMap<String, Feature>();
        if (municipality == null) {
            municipality = new Municipio();
            municipality.setName(name);
            municipality = this.municipioDao.saveAndFlush(municipality);
        } else {
            if (municipality.hasLoadedFeatures()) {
                throw alreadyLoaded();
            }
            for (Feature feature : this.featureDao.findAllByMunicipioAndIdeeIdIsNotNullOrderById(municipality)) {
                previous.merge(feature.getIdeeId(), feature, (first, next) ->
                        first.getCapacidad() == null && next.getCapacidad() != null ? next : first);
            }
        }

        for (FeatureDto dto : features) {
            Feature feature = previous.get(dto.id());
            if (feature == null) {
                feature = new Feature();
                feature.setMunicipio(municipality);
                feature.setIdeeId(dto.id());
                this.updateAddress(feature, dto);
                this.entityManager.persist(feature);
            } else {
                this.updateAddress(feature, dto);
            }
        }
        municipality.markFeaturesLoaded(Instant.now());
    }

    private void updateAddress(Feature feature, FeatureDto dto) {
        var properties = dto.properties();
        var geometry = dto.geometry();
        List<Double> coordinates = geometry == null ? null : geometry.coordinates();
        if (geometry == null || !"Point".equals(geometry.type()) || coordinates == null || coordinates.size() < 2
                || !isCoordinate(coordinates.get(0), 180) || !isCoordinate(coordinates.get(1), 90)) {
            throw new RestClientException("IDEE devolvió una dirección sin coordenadas válidas.");
        }
        feature.setLongitude(coordinates.get(0));
        feature.setLatitude(coordinates.get(1));
        feature.setName(properties.componentThoroughfareName());
        String number = properties.locatorDesignatorAddressNumber();
        String extension = properties.numberExtension();
        if (extension != null && !extension.isBlank()) {
            number = number == null ? extension.strip() : number + " " + extension.strip();
        }
        feature.setNumber(number);
        feature.setZipCode(properties.postalCode());
        feature.markIdeeVerified();
    }

    private boolean isCoordinate(Double coordinate, double limit) {
        return coordinate != null && Double.isFinite(coordinate) && Math.abs(coordinate) <= limit;
    }

    public int getNumeroDeDirecciones(String municipality) {
        return this.cartoCiudadClient.getNumeroDeDirecciones(municipality);
    }

    public EstadoMunicipio estado(String name) {
        Municipio municipality = this.municipioDao.findByNameIgnoreCase(name);
        if (municipality == null || !municipality.hasLoadedFeatures()) {
            return new EstadoMunicipio(false, 0);
        }
        return new EstadoMunicipio(true, this.featureDao.countByMunicipioAndIdeeVerifiedTrue(municipality));
    }

    public PaginaPuntos getFeatures(String name, String query, int page, int size) {
        Municipio municipality = this.requireLoaded(name);
        var pageable = PageRequest.of(page, size, Sort.by("name", "number", "id"));
        Page<Feature> points = query.isBlank()
                ? this.featureDao.findByMunicipioAndIdeeVerifiedTrue(municipality, pageable)
                : this.featureDao.findByStreet(municipality, query.strip(), pageable);
        return new PaginaPuntos(points.map(this::toFeatureResponse).getContent(), page,
                points.getTotalPages(), points.getTotalElements());
    }

    @Transactional
    public FeatureResponseDto setEstacion(String name, String pointId, int capacity) {
        Municipio municipality = this.requireLoaded(name);
        Feature feature = this.featureDao.findByIdAndMunicipioAndIdeeVerifiedTrue(pointId, municipality)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Ese punto de interés no está cargado en tu municipio."));
        if (feature.getCapacidad() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya hay una estación en ese punto de interés.");
        }
        feature.setCapacidad(capacity);
        return this.toFeatureResponse(feature, 0L, 0L);
    }

    @Transactional(readOnly = true)
    public List<FeatureResponseDto> getEstaciones(String name) {
        Municipio municipality = this.requireLoaded(name);
        var occupancy = this.vehiculoDao.countStationOccupancy(municipality).stream()
                .collect(Collectors.toMap(OcupacionEstacion::getEstacionId, OcupacionEstacion::getOcupadas));
        var reserved = this.alquilerDao.countDestinationReservations(municipality).stream()
                .collect(Collectors.toMap(OcupacionEstacion::getEstacionId, OcupacionEstacion::getOcupadas));
        this.alquilerDao.countPendingOriginReservations(municipality).forEach(
                reservation -> reserved.merge(reservation.getEstacionId(), reservation.getOcupadas(), Long::sum));
        return this.featureDao.findAllByMunicipioAndIdeeVerifiedTrueAndCapacidadIsNotNullOrderByNameAsc(municipality)
                .stream().map(station -> this.toFeatureResponse(station, occupancy.getOrDefault(station.getId(), 0L),
                        reserved.getOrDefault(station.getId(), 0L)))
                .toList();
    }

    Municipio requireLoaded(String name) {
        Municipio municipality = this.municipioDao.findByNameIgnoreCase(name);
        if (municipality == null || !municipality.hasLoadedFeatures()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Primero debes cargar los puntos de interés del municipio.");
        }
        return municipality;
    }

    private ResponseStatusException alreadyLoaded() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "Los puntos de interés del municipio ya están cargados.");
    }

    private FeatureResponseDto toFeatureResponse(Feature feature) {
        return this.toFeatureResponse(feature, null, null);
    }

    private FeatureResponseDto toFeatureResponse(Feature feature, Long occupancy, Long reserved) {
        return new FeatureResponseDto(feature.getId(), feature.getName(), feature.getNumber(), feature.getCapacidad(),
                feature.getLatitude(), feature.getLongitude(), occupancy, reserved);
    }
}
