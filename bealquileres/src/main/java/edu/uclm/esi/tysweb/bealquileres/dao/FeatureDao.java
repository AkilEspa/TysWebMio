package edu.uclm.esi.tysweb.bealquileres.dao;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import edu.uclm.esi.tysweb.bealquileres.model.Feature;
import edu.uclm.esi.tysweb.bealquileres.model.Municipio;
import jakarta.persistence.LockModeType;

public interface FeatureDao extends JpaRepository<Feature, String> {
    List<Feature> findAllByMunicipioAndIdeeIdIsNotNullOrderById(Municipio municipio);

    long countByMunicipioAndIdeeVerifiedTrue(Municipio municipio);

    Page<Feature> findByMunicipioAndIdeeVerifiedTrue(Municipio municipio, Pageable pageable);

    @Query("""
            select f from Feature f
            where f.municipio = :municipio and f.ideeVerified = true
                and locate(lower(:street), lower(f.name)) > 0
            """)
    Page<Feature> findByStreet(@Param("municipio") Municipio municipio, @Param("street") String street, Pageable pageable);

    List<Feature> findAllByMunicipioAndIdeeVerifiedTrueAndCapacidadIsNotNullOrderByNameAsc(Municipio municipio);

    List<Feature> findAllByIdeeVerifiedTrueAndCapacidadIsNotNull();

    Optional<Feature> findByIdAndIdeeVerifiedTrueAndCapacidadIsNotNull(String id);

    @Query("""
            select f from Feature f where f.municipio = :municipio and f.ideeVerified = true
              and f.capacidad > (select count(v) from Vehiculo v where v.estacion = f)
                              + (select count(a) from Alquiler a where a.horaFin is null
                                and (a.estacionDestino = f or (a.estacionOrigen = f and a.simulacionIniciada = false)))
            """)
    List<Feature> findStationsWithFreeSlots(Municipio municipio);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Feature> findByIdAndMunicipioAndIdeeVerifiedTrue(String id, Municipio municipio);
}
