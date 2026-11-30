package edu.uclm.esi.tysweb.bealquileres.dao;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import edu.uclm.esi.tysweb.bealquileres.model.RegistroOperacion;

public interface RegistroOperacionDao extends JpaRepository<RegistroOperacion, Long> {

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    <S extends RegistroOperacion> S save(S registro);
}
