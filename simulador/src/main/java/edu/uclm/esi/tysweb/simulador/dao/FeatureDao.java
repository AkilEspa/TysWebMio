package edu.uclm.esi.tysweb.simulador.dao;

import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import edu.uclm.esi.tysweb.simulador.model.Feature;

public interface FeatureDao extends JpaRepository<Feature, String> {

    @Query(
        value = """
            SELECT *
            FROM feature
            WHERE municipio_id = :municipioId
            ORDER BY RAND()
            LIMIT 1
            """,
        nativeQuery = true
    )
    Feature findRandomByMunicipio(@Param("municipioId") String municipioId);

    @Query("""
        SELECT f FROM Feature f
        WHERE f.municipio.id = :municipioId AND f.ideeVerified = true
          AND f.latitude IS NOT NULL AND f.longitude IS NOT NULL
          AND (f.latitude <> :latitude OR f.longitude <> :longitude)
        ORDER BY (f.latitude - :latitude) * (f.latitude - :latitude)
               + (f.longitude - :longitude) * (f.longitude - :longitude), f.id
        """)
    List<Feature> findWaypoints(String municipioId, double latitude, double longitude, Pageable limit);

    @Query("""
        SELECT AVG(f.latitude), AVG(f.longitude)
        FROM Feature f
        WHERE f.municipio.id = :municipioId
        """)
    Object[] findCenterByMunicipioId(@Param("municipioId") String municipioId);
}
