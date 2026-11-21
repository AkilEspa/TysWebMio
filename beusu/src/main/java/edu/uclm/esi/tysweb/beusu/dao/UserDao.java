package edu.uclm.esi.tysweb.beusu.dao;

import edu.uclm.esi.tysweb.beusu.model.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserDao extends JpaRepository<User, String> {
    User findByEmail(String email);

    boolean existsByEmailIgnoreCaseAndHoraConfirmacionIsNotNull(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where lower(u.email) = lower(:email)")
    User findByEmailForUpdate(@Param("email") String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    User findByTokenCreacion(String tokenCreacion);

    User findBySessionToken(String sessionToken);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.sessionToken = :token")
    User findBySessionTokenForUpdate(@Param("token") String sessionToken);

    User findByPasswordResetTokenHash(String tokenHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.passwordResetTokenHash = :hash")
    User findByPasswordResetTokenHashForUpdate(@Param("hash") String tokenHash);
}
