package edu.uclm.esi.tysweb.bealquileres.dao;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import jakarta.persistence.LockModeType;
import edu.uclm.esi.tysweb.bealquileres.model.Feature;
import edu.uclm.esi.tysweb.bealquileres.model.Municipio;
import edu.uclm.esi.tysweb.bealquileres.model.Vehiculo;
import edu.uclm.esi.tysweb.bealquileres.model.ReservaCompra;

public interface VehiculoDao extends JpaRepository<Vehiculo, Long> {

    interface OcupacionEstacion {
        String getEstacionId();
        long getOcupadas();
    }

    List<Vehiculo> findByMunicipioOrderById(Municipio municipio);

    boolean existsByIdAndMunicipio_NameIgnoreCase(Long id, String name);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select v from Vehiculo v where v.municipio = :municipio and v.id in :ids order by v.id
            """)
    List<Vehiculo> findMunicipalVehiclesForUpdate(@Param("municipio") Municipio municipio, @Param("ids") List<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from Vehiculo v where v.id = :id")
    Optional<Vehiculo> findForUpdate(@Param("id") Long id);

    long countByEstacion(Feature estacion);

    @Query("""
            select v.estacion.id as estacionId, count(v) as ocupadas
            from Vehiculo v where v.estacion.municipio = :municipio
            group by v.estacion.id
            """)
    List<OcupacionEstacion> countStationOccupancy(@Param("municipio") Municipio municipio);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select v from Vehiculo v where v.municipio is null and v.reservaCompra is null and v.activo = true
            order by v.id
            """)
    List<Vehiculo> findStockForUpdate(Pageable pageable);

    List<Vehiculo> findByReservaCompraOrderById(ReservaCompra reserva);

    @Query("""
            select v from Vehiculo v
            where v.activo = true
              and v.municipio is not null
              and v.estacion is not null
              and (:station is null or v.estacion = :station)
              and (v.bateria > 0 or v.recargaDesde < :now)
              and not exists (
                select a.id from Alquiler a
                where a.vehiculo = v and (a.horaFin is null or (a.requestId is null and a.horaFin > :now))
              )
            order by v.id
            """)
    List<Vehiculo> findVehiculosAlquilables(@Param("station") Feature station, @Param("now") LocalDateTime now);

    default List<Vehiculo> findVehiculosAlquilables(LocalDateTime now) {
        return this.findVehiculosAlquilables(null, now);
    }

}
