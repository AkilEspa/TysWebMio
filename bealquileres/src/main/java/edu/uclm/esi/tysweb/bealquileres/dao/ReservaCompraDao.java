package edu.uclm.esi.tysweb.bealquileres.dao;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import edu.uclm.esi.tysweb.bealquileres.model.Municipio;
import edu.uclm.esi.tysweb.bealquileres.model.ReservaCompra;
import edu.uclm.esi.tysweb.bealquileres.model.ReservaCompra.State;
import jakarta.persistence.LockModeType;

public interface ReservaCompraDao extends JpaRepository<ReservaCompra, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ReservaCompra r where r.id = :id")
    Optional<ReservaCompra> findForUpdate(@Param("id") String id);

    Optional<ReservaCompra> findFirstByBuyerAndMunicipioOrderByCreatedAtDescIdDesc(String buyer, Municipio municipio);

    @Query("select r.id from ReservaCompra r where r.state = :state and r.expiresAt <= :now")
    List<String> findExpired(@Param("state") State state, @Param("now") Instant now);

    @Query("""
            select r.id from ReservaCompra r where r.state = :capturing
                or (r.state = :expired and r.paymentIntentId is not null and r.intentClosed = false)
            """)
    List<String> findPendingPaymentActions(@Param("capturing") State capturing, @Param("expired") State expired);
}
