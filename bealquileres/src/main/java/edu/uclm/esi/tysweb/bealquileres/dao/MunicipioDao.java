package edu.uclm.esi.tysweb.bealquileres.dao;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import edu.uclm.esi.tysweb.bealquileres.model.Municipio;
import jakarta.persistence.LockModeType;

public interface MunicipioDao extends JpaRepository<Municipio, String> {

    Municipio findByName(String sMunicipio);

    Municipio findByNameIgnoreCase(String name);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Municipio m where m.name = :name")
    Municipio findByNameForUpdate(@Param("name") String name);

}
