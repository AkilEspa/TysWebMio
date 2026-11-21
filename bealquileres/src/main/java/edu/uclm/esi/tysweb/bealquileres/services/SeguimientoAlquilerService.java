package edu.uclm.esi.tysweb.bealquileres.services;

import java.time.LocalDateTime;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.bealquileres.dao.AlquilerDao;
import edu.uclm.esi.tysweb.bealquileres.dao.FeatureDao;
import edu.uclm.esi.tysweb.bealquileres.dao.VehiculoDao;
import edu.uclm.esi.tysweb.bealquileres.http.SimulacionController.Posicion;
import edu.uclm.esi.tysweb.bealquileres.model.Vehiculo;

@Service
public class SeguimientoAlquilerService {
    private final AlquilerDao alquileres;
    private final VehiculoDao vehiculos;
    private final FeatureDao estaciones;

    public SeguimientoAlquilerService(AlquilerDao alquileres, VehiculoDao vehiculos, FeatureDao estaciones) {
        this.alquileres = alquileres;
        this.vehiculos = vehiculos;
        this.estaciones = estaciones;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void registrar(long id, Posicion position, boolean arrival) {
        Vehiculo bike = this.vehiculos.findForUpdate(position.vehicleId()).orElseThrow(SeguimientoAlquilerService::notFound);
        var rental = this.alquileres.findForUpdate(id).orElseThrow(SeguimientoAlquilerService::notFound);
        var target = rental.getEstacionDestino();
        if (target == null || !bike.getId().equals(rental.getVehiculo().getId())
                || !position.destinationStationId().equals(target.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La bicicleta o la estación no corresponde al alquiler.");
        }
        if (rental.getHoraFin() != null) return;

        double previous = rental.getMetrosSimulados();
        if (position.metres() < previous) {
            if (!arrival) return;
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La llegada es anterior a la última posición registrada.");
        }
        if (bike.getEstacion() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La bicicleta alquilada ya está en una estación.");
        }
        if (arrival) {
            var station = this.estaciones.findByIdAndMunicipioAndIdeeVerifiedTrue(target.getId(), bike.getMunicipio())
                    .orElseThrow(SeguimientoAlquilerService::notFound);
            if (station.getCapacidad() == null || this.vehiculos.countByEstacion(station) >= station.getCapacidad()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "La estación de destino está llena.");
            }
            if (station.getLatitude() == null || station.getLongitude() == null
                    || Math.abs(station.getLatitude() - position.latitude()) > 0.0001
                    || Math.abs(station.getLongitude() - position.longitude()) > 0.0001) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "La bicicleta no ha alcanzado su estación de destino.");
            }
            LocalDateTime now = LocalDateTime.now();
            bike.registrarMovimiento(station.getLatitude(), station.getLongitude(), position.metres() - previous);
            bike.ubicarEn(station, now);
            rental.registrarProgreso(position.metres(), 0, position.street());
            rental.registrarDevolucion(now);
        } else if (position.metres() > previous) {
            bike.registrarMovimiento(position.latitude(), position.longitude(), position.metres() - previous);
            rental.registrarProgreso(position.metres(), position.kmh(), position.street());
        }
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "El alquiler, la bicicleta o la estación no existe.");
    }
}
