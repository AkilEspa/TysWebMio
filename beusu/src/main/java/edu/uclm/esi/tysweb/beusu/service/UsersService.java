package edu.uclm.esi.tysweb.beusu.service;

import java.net.SocketTimeoutException;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.beusu.dao.UserDao;
import edu.uclm.esi.tysweb.beusu.dto.CitizenRegistrationRequest;
import edu.uclm.esi.tysweb.beusu.dto.LoginRequest;
import edu.uclm.esi.tysweb.beusu.dto.LoginResponse;
import edu.uclm.esi.tysweb.beusu.dto.PasswordConfirmation;
import edu.uclm.esi.tysweb.beusu.dto.RegistroRequest;
import edu.uclm.esi.tysweb.beusu.dto.SessionResponse;
import edu.uclm.esi.tysweb.beusu.model.User;
import edu.uclm.esi.tysweb.beusu.model.AccountRole;

/**
 * UsersService
 */
@Service 
public class UsersService {
    public record Confirmation(AccountRole role, boolean paymentRequired) {}

    private static final Logger LOGGER = LoggerFactory.getLogger(UsersService.class);
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
    private final ApplicationEventPublisher events;

    public UsersService(ApplicationEventPublisher events) {
        this.events = events;
    }

    @Autowired 
    private UserDao userDao;

    @Autowired
    private IdeeClient idee;

    @Autowired
    private GoogleAuthClient googleAuth;

    @Autowired
    private AccountEmail accountEmail;

    @Autowired
    private AccountLinks accountLinks;

    @Autowired
    private FirmaCiudadanaService firmas;

    @Value("${app.token.caducidad.minutos:30}")
    private long minutosCaducidad;

    @Value("${app.2fa.intervalo-dias:15}")
    private long intervalo2FADias;

    @Value("${app.session.caducidad.minutos:1440}")
    private long minutosCaducidadSesion;

    @Transactional
    public void registerMunicipio(RegistroRequest body) {
        this.register(body.nombre(), body.apellidos(), body.email(), body.password(), AccountRole.MUNICIPAL,
                body.municipio(), body.latitud(), body.longitud(), null);
    }

    @Transactional
    public void registerCitizen(CitizenRegistrationRequest body) {
        this.register(body.nombre(), body.apellidos(), body.email(), body.password(), AccountRole.CITIZEN,
                null, null, null, this.firmas.validar(body.firmaPng()));
    }

    private void register(String name, String surname, String email, String password, AccountRole role,
            String municipality, Double latitude, Double longitude, byte[] firma) {
        String normalizedEmail = email.strip().toLowerCase(Locale.ROOT);
        if (this.userDao.existsByEmailIgnoreCaseAndHoraConfirmacionIsNotNull(normalizedEmail)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La cuenta ya existe y está activa");
        }
        if (role == AccountRole.MUNICIPAL) {
            this.validateMunicipality(municipality);
        }
        User user = this.userDao.findByEmailForUpdate(normalizedEmail);
        this.validateRegistration(user, role);
        if (user != null && user.getRole() == AccountRole.CITIZEN && role == AccountRole.MUNICIPAL) {
            this.firmas.borrar(user.getId());
        }
        if (user == null) user = new User();
        user.restartRegistration(name, surname, normalizedEmail, password, role, municipality, latitude, longitude);
        try {
            this.userDao.saveAndFlush(user);
            if (firma != null) this.firmas.guardar(user.getId(), firma);
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya existe un registro con este correo.", exception);
        }
        String confirmationUrl = this.accountLinks.confirmationLink(user.getTokenCreacion()).toString();
        this.accountEmail.send(new AccountEmail.Delivery(user.getEmail(), "Confirma tu cuenta de " + this.portalName(user),
                this.buildConfirmationEmailText(user, confirmationUrl), this.buildConfirmationEmailHtml(user, confirmationUrl)));
    }

    private void validateMunicipality(String municipality) {
        try {
            if (!Boolean.TRUE.equals(this.idee.existe(municipality))) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "El municipio no existe");
            }
        } catch (ResourceAccessException exception) {
            Throwable cause = exception.getMostSpecificCause();
            LOGGER.warn("No se pudo consultar IDEE durante el registro municipal ({})", cause.getClass().getSimpleName());
            String message = cause instanceof SocketTimeoutException
                    ? "IDEE tardó demasiado en responder al comprobar el municipio. Vuelve a intentarlo."
                    : "No se pudo conectar con IDEE para comprobar el municipio. Vuelve a intentarlo.";
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, message, exception);
        } catch (RestClientException exception) {
            LOGGER.warn("Falló la consulta de IDEE durante el registro municipal ({})", exception.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "IDEE no devolvió una respuesta válida al comprobar el municipio.", exception);
        }
    }

    private void validateRegistration(User user, AccountRole requestedRole) {
        if (user == null) {
            return;
        }
        if (user.getActivo()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La cuenta ya existe y está activa");
        }
        if (user.getRentalAccessPaymentId() != null && requestedRole != user.getRole()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Completa el alta ciudadana iniciada con este correo.");
        }
    }

    private String portalName(User user) {
        return user.getRole() == AccountRole.CITIZEN ? "Rueda" : "Portal municipal";
    }

    private String buildConfirmationEmailText(User user, String confirmationUrl) {
        return "Hola " + user.getNombre() + ",\n\n"
            + "Confirma tu correo para activar tu cuenta de " + this.portalName(user) + ":\n\n"
            + confirmationUrl + "\n\n"
            + "Este enlace caduca en " + this.minutosCaducidad + " minutos. "
            + "Si no has solicitado este registro, puedes ignorar este mensaje.";
    }

    private String buildConfirmationEmailHtml(User user, String confirmationUrl) {
        String safeName = HtmlUtils.htmlEscape(user.getNombre());
        String safePortal = HtmlUtils.htmlEscape(this.portalName(user));
        String safeUrl = HtmlUtils.htmlEscape(confirmationUrl);

        return """
            <!doctype html>
            <html lang="es">
              <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>Confirma tu cuenta</title>
              </head>
              <body style="margin:0;padding:0;background-color:#f1f5f9;font-family:Arial,Helvetica,sans-serif;color:#172033;">
                <table role="presentation" width="100%" cellspacing="0" cellpadding="0" style="background-color:#f1f5f9;padding:32px 12px;">
                  <tr>
                    <td align="center">
                      <table role="presentation" width="600" cellspacing="0" cellpadding="0" style="width:100%;max-width:600px;background-color:#ffffff;border-radius:16px;overflow:hidden;">
                        <tr>
                          <td style="background-color:#123c4a;padding:28px 36px;color:#ffffff;">
                            <div style="font-size:13px;letter-spacing:1.5px;text-transform:uppercase;color:#b8e4dc;">{{portal}}</div>
                            <div style="font-size:25px;font-weight:bold;margin-top:8px;">Activa tu cuenta</div>
                          </td>
                        </tr>
                        <tr>
                          <td style="padding:36px;">
                            <p style="font-size:17px;line-height:1.5;margin:0 0 16px;">Hola {{nombre}},</p>
                            <p style="font-size:15px;line-height:1.7;color:#475569;margin:0 0 24px;">
                              Confirma tu dirección de correo para activar tu cuenta de <strong>{{portal}}</strong>.
                            </p>
                            <table role="presentation" cellspacing="0" cellpadding="0" style="margin:0 auto 24px;">
                              <tr>
                                <td align="center" style="border-radius:8px;background-color:#087f72;">
                                  <a href="{{url}}" style="display:inline-block;padding:15px 26px;color:#ffffff;text-decoration:none;font-size:15px;font-weight:bold;border-radius:8px;">Confirmar mi correo</a>
                                </td>
                              </tr>
                            </table>
                            <p style="font-size:13px;line-height:1.6;color:#64748b;margin:0 0 8px;">
                              El enlace caduca en {{caducidad}} minutos. Si el botón no funciona, copia y pega este enlace en tu navegador:
                            </p>
                            <p style="font-size:12px;line-height:1.6;word-break:break-all;margin:0;">
                              <a href="{{url}}" style="color:#087f72;">{{url}}</a>
                            </p>
                            <p style="font-size:13px;line-height:1.6;color:#64748b;margin:28px 0 0;">
                              Si no has solicitado este registro, puedes ignorar este mensaje.
                            </p>
                          </td>
                        </tr>
                        <tr>
                          <td style="padding:18px 36px;background-color:#f8fafc;color:#94a3b8;font-size:12px;text-align:center;">
                            Este es un mensaje automático de {{portal}}.
                          </td>
                        </tr>
                      </table>
                    </td>
                  </tr>
                </table>
              </body>
            </html>
            """
            .replace("{{nombre}}", safeName)
            .replace("{{portal}}", safePortal)
            .replace("{{url}}", safeUrl)
            .replace("{{caducidad}}", Long.toString(this.minutosCaducidad));
    }

    @Transactional
    public Confirmation confirmarCuenta(String token) {
        User user = this.requirePendingConfirmation(token);
        if (user.getRole() == AccountRole.CITIZEN && !user.hasPaidRentalAccess()) {
            return new Confirmation(user.getRole(), true);
        }
        this.activate(user);
        return new Confirmation(user.getRole(), false);
    }

    User requirePendingConfirmation(String token) {
        User user = this.userDao.findByTokenCreacion(token);
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "El enlace de confirmación no existe o ya se ha usado.");
        }
        if (user.getActivo()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cuenta ya confirmada");
        }
        
        LocalDateTime now = LocalDateTime.now();
        if (!user.getHoraCreacion().plusMinutes(minutosCaducidad).isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.GONE, "El token ha caducado. Vuelva a registrarse.");
        }

        return user;
    }

    void activate(User user) {
        user.setHoraConfirmacion(LocalDateTime.now());
        user.setTokenCreacion(null);
        this.events.publishEvent(new AccountEmail.Delivery(user.getEmail(), "Tu cuenta está confirmada",
                "Tu cuenta de " + this.portalName(user) + " está confirmada. Ya puedes iniciar sesión.", null));
    }

    @Transactional
    public LoginResponse login(String email, String password, AccountRole role) {
        User user = this.validateCredentials(email, password, role);
        if (!user.isTwoFactorEnabled()) {
            return new LoginResponse("SETUP_REQUIRED", null, this.setup2FA(user));
        }

        LocalDateTime ultimaVerificacion = user.getHoraUltimaVerificacion2FA();
        if (ultimaVerificacion == null
                || !ultimaVerificacion.plusDays(this.intervalo2FADias).isAfter(LocalDateTime.now())) {
            return new LoginResponse("CODE_REQUIRED");
        }

        return this.createSession(user);
    }

    @Transactional
    public String activar2FA(String email, String password, AccountRole role) {
        return this.setup2FA(this.validateCredentials(email, password, role));
    }

    private String setup2FA(User user) {
        if (user.isTwoFactorEnabled()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El 2FA ya está activado");
        }
        if (user.getTwoFactorSecret() == null) {
            user.setTwoFactorSecret(this.googleAuth.createCredentials());
        }
        return this.googleAuth.getOtpAuthURL(user.getEmail(), user.getTwoFactorSecret());
    }

    @Transactional
    public LoginResponse confirm2faCode(LoginRequest data, AccountRole role) {
        User user = this.validateCredentials(data.email(), data.password(), role);
        String secret = user.getTwoFactorSecret();
        if (secret == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Primero debes configurar el 2FA");
        }
        if (!this.googleAuth.authorize(secret, data.code())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Código 2FA incorrecto");
        }

        user.setHoraUltimaVerificacion2FA(LocalDateTime.now());
        if (!user.isTwoFactorEnabled()) {
            user.setTwoFactorEnabled(true);
        }

        return this.createSession(user);
    }

    public SessionResponse validateSession(String sessionToken) {
        User user = this.requireSession(sessionToken);
        return new SessionResponse(user.getNombre(), user.getEmail(), user.getMunicipio(), user.getRole(),
                user.hasPaidRentalAccess());
    }

    public Optional<byte[]> consultarFirma(String sessionToken) {
        User user = this.requireCitizen(sessionToken);
        return this.firmas.consultar(user.getId());
    }

    @Transactional
    public void firmarCuentaExistente(String sessionToken, String signature) {
        var locked = this.requireCitizen(this.validateSessionUser(
                sessionToken == null ? null : this.userDao.findBySessionTokenForUpdate(sessionToken)));
        byte[] png = this.firmas.validar(signature);
        if (this.firmas.consultar(locked.getId()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Esta cuenta ya tiene una firma registrada.");
        }
        this.firmas.guardar(locked.getId(), png);
    }

    private User requireCitizen(String sessionToken) {
        return this.requireCitizen(this.requireSession(sessionToken));
    }

    private User requireCitizen(User user) {
        if (user.getRole() != AccountRole.CITIZEN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Esta operación corresponde a cuentas ciudadanas.");
        }
        return user;
    }

    private User requireSession(String sessionToken) {
        return this.validateSessionUser(sessionToken == null ? null : this.userDao.findBySessionToken(sessionToken));
    }

    private User validateSessionUser(User user) {
        if (user == null || !user.getActivo() || user.getHoraSessionToken() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "La sesión no es válida");
        }

        if (!user.getHoraSessionToken().plusMinutes(this.minutosCaducidadSesion).isAfter(LocalDateTime.now())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "La sesión ha caducado");
        }

        return user;
    }

    @Transactional
    public void logout(String sessionToken) {
        User user = sessionToken == null ? null : this.userDao.findBySessionTokenForUpdate(sessionToken);
        if (user != null) {
            user.clearSession();
        }
    }

    private LoginResponse createSession(User user) {
        String sessionToken = UUID.randomUUID().toString();
        user.setSessionToken(sessionToken);
        user.setHoraSessionToken(LocalDateTime.now());
        return new LoginResponse("AUTHENTICATED", sessionToken);
    }

    private User validateCredentials(String email, String password, AccountRole role) {
        User user = this.userDao.findByEmailForUpdate(email.strip());
        if (user == null || !user.getActivo()
                || !PasswordConfirmation.fitsBcrypt(password)
                || !this.passwords.matches(password, user.getPassword())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Credenciales incorrectas o cuenta no activa");
        }
        if (role != null && role != user.getRole()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Esta cuenta corresponde al otro portal.");
        }
        return user;
    }
}
