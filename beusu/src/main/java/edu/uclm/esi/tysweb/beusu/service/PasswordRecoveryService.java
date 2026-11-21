package edu.uclm.esi.tysweb.beusu.service;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.beusu.dao.UserDao;
import edu.uclm.esi.tysweb.beusu.dto.PasswordResetRequest;
import edu.uclm.esi.tysweb.beusu.model.AccountRole;
import edu.uclm.esi.tysweb.beusu.model.User;

@Service
public class PasswordRecoveryService {

    private static final String INVALID_LINK = "El enlace no es válido o ha caducado. Solicita uno nuevo.";

    private final UserDao users;
    private final AccountLinks links;
    private final ApplicationEventPublisher events;
    private final long expiryMinutes;

    public PasswordRecoveryService(UserDao users, AccountLinks links, ApplicationEventPublisher events,
            @Value("${app.token.password.caducidad.minutos}") long expiryMinutes) {
        this.users = users;
        this.links = links;
        this.events = events;
        this.expiryMinutes = expiryMinutes;
    }

    @Transactional
    public void requestReset(String address) {
        User user = this.users.findByEmailForUpdate(address);
        if (user == null || !user.getActivo()) {
            return;
        }

        String token = UUID.randomUUID().toString();
        user.preparePasswordReset(hash(token), LocalDateTime.now().plusMinutes(this.expiryMinutes));
        URI link = this.links.passwordRecoveryLink(user.getRole(), token);
        this.events.publishEvent(new AccountEmail.Delivery(user.getEmail(), "Restablece tu contraseña",
                "Abre este enlace para crear una nueva contraseña:\n\n" + link
                        + "\n\nEl enlace caduca en " + this.expiryMinutes + " minutos."
                        + " Si no solicitaste este cambio, puedes ignorar este correo.", null));
    }

    public URI redirectToForm(String token, AccountRole portal) {
        User user = token == null || token.length() > 128 ? null : this.users.findByPasswordResetTokenHash(hash(token));
        if (user == null || !user.canResetPassword(LocalDateTime.now())) {
            return this.links.passwordForm(portal, null);
        }
        return this.links.passwordForm(user.getRole(), token);
    }

    @Transactional
    public void resetPassword(PasswordResetRequest request) {
        User user = this.users.findByPasswordResetTokenHashForUpdate(hash(request.token()));
        if (user == null || !user.canResetPassword(LocalDateTime.now())) {
            throw new ResponseStatusException(HttpStatus.GONE, INVALID_LINK);
        }
        user.completePasswordReset(request.password());
    }

    private static String hash(String token) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 no está disponible.", exception);
        }
    }
}
