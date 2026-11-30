package edu.uclm.esi.tysweb.bealquileres.dao;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import edu.uclm.esi.tysweb.bealquileres.model.Alquiler;
import edu.uclm.esi.tysweb.bealquileres.model.Feature;
import edu.uclm.esi.tysweb.bealquileres.model.Municipio;
import jakarta.persistence.LockModeType;

public interface AlquilerDao extends JpaRepository<Alquiler, Long> {
    Optional<Alquiler> findByRequestId(String requestId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Alquiler a where a.id = :id")
    Optional<Alquiler> findForUpdate(Long id);

    long countByEstacionDestinoAndHoraFinIsNull(Feature station);

    @Query("""
            select count(a) from Alquiler a where a.horaFin is null
            and (a.estacionDestino = :station or (a.estacionOrigen = :station and a.simulacionIniciada = false))
            """)
    long countReservedSlots(Feature station);

    @Query("""
            select a.estacionDestino.id as estacionId, count(a) as ocupadas from Alquiler a
            where a.estacionDestino.municipio = :municipio and a.horaFin is null group by a.estacionDestino.id
            """)
    List<VehiculoDao.OcupacionEstacion> countDestinationReservations(Municipio municipio);

    @Query("""
            select a.estacionOrigen.id as estacionId, count(a) as ocupadas from Alquiler a
            where a.estacionOrigen.municipio = :municipio and a.horaFin is null
              and a.simulacionIniciada = false and a.estacionOrigen <> a.estacionDestino
            group by a.estacionOrigen.id
            """)
    List<VehiculoDao.OcupacionEstacion> countPendingOriginReservations(Municipio municipio);

    @Query("""
            select a from Alquiler a join fetch a.vehiculo
                join fetch a.estacionOrigen join fetch a.estacionDestino
            where a.vehiculo.municipio = :municipio and a.horaFin is null
            """)
    List<Alquiler> findOpenTrips(Municipio municipio);

    @Query("""
            select a from Alquiler a join fetch a.vehiculo
            where a.id = :id and a.horaFin is null and a.requestId is not null
            """)
    Optional<Alquiler> findOpenSimulation(Long id);

    @Modifying(clearAutomatically = true)
    @Query("update Alquiler a set a.simulacionIniciada = true where a.id = :id and a.horaFin is null and a.simulacionIniciada = false")
    void markSimulationStarted(Long id);

    @Query("""
            select count(a) > 0 from Alquiler a where a.vehiculo.id in :ids
            and (a.horaFin is null or (a.requestId is null and a.horaFin > :now))
            """)
    boolean hasOpenRentalForVehicles(@Param("ids") List<Long> vehicleIds, @Param("now") LocalDateTime now);

    @Query("""
            select count(a) > 0 from Alquiler a where lower(a.emailUsuario) = :email
            and (a.horaFin is null or (a.requestId is null and a.horaFin > :now))
            """)
    boolean hasOpenRentalForCitizen(@Param("email") String email, @Param("now") LocalDateTime now);

    List<Alquiler> findByEmailUsuarioIgnoreCaseOrderByHoraInicioDesc(String emailUsuario);

    @Query("select a.id from Alquiler a where a.horaFin is null and a.requestId is not null order by a.id")
    List<Long> findOpenSimulationIds();
}
