package edu.uclm.esi.tysweb.beusu.http;

import java.net.URI;
import java.time.Duration;
import java.util.Base64;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import jakarta.servlet.http.HttpServletResponse;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import edu.uclm.esi.tysweb.beusu.dto.LoginRequest;
import edu.uclm.esi.tysweb.beusu.dto.CitizenRegistrationRequest;
import edu.uclm.esi.tysweb.beusu.dto.LoginResponse;
import edu.uclm.esi.tysweb.beusu.dto.RegistroRequest;
import edu.uclm.esi.tysweb.beusu.dto.SessionResponse;
import edu.uclm.esi.tysweb.beusu.dto.PasswordRecoveryRequest;
import edu.uclm.esi.tysweb.beusu.dto.PasswordResetRequest;
import edu.uclm.esi.tysweb.beusu.model.AccountRole;
import edu.uclm.esi.tysweb.beusu.service.AccountLinks;
import edu.uclm.esi.tysweb.beusu.service.PasswordRecoveryService;
import edu.uclm.esi.tysweb.beusu.service.UsersService;

@RestController 
@RequestMapping ("/users")
@CrossOrigin(
        origins = {
                "${app.frontend.url:http://localhost:4200}",
                "${app.frontend.secondary-url:http://localhost:4201}"
        },
        allowCredentials = "true")
public class Usercontroller {
    public record FirmaPng(@NotBlank @Size(max = 131072) String firmaPng) {}
    private final UsersService usersService;
    private final AccountLinks accountLinks;
    private final PasswordRecoveryService passwordRecovery;

    public Usercontroller(UsersService usersService, AccountLinks accountLinks, PasswordRecoveryService passwordRecovery) {
        this.usersService = usersService;
        this.accountLinks = accountLinks;
        this.passwordRecovery = passwordRecovery;
    }

    @Value("${app.session.caducidad.minutos:1440}")
    private long minutosCaducidadSesion;

    @Value("${app.session.cookie.secure:false}")
    private boolean secureSessionCookie;

    @PutMapping ("/registerMunicipio")
    public void registerMunicipio(@Valid @RequestBody RegistroRequest body) {
        this.usersService.registerMunicipio(body);
    }

    @PutMapping("/registerCitizen")
    public void registerCitizen(@Valid @RequestBody CitizenRegistrationRequest body) {
        this.usersService.registerCitizen(body);
    }

    @GetMapping("/confirmar")
    public String confirmarCuenta(@RequestParam String token) {
        if (this.usersService.confirmarCuenta(token).paymentRequired()) {
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED,
                    "Abre el enlace del correo para pagar la cuota y activar tu cuenta.");
        }
        return "Cuenta confirmada";
    }

    @GetMapping("/confirmar-cuenta")
    public ResponseEntity<Void> confirmByEmail(@RequestParam String token) {
        var confirmation = this.usersService.confirmarCuenta(token);
        return this.redirect(confirmation.paymentRequired()
                ? this.accountLinks.citizenCheckout(token) : this.accountLinks.confirmedLogin(confirmation.role()));
    }

    @PostMapping("/solicitar-contrasena")
    public ResponseEntity<Void> requestPasswordRecovery(@Valid @RequestBody PasswordRecoveryRequest body) {
        this.passwordRecovery.requestReset(body.email());
        return ResponseEntity.accepted().build();
    }

    @GetMapping("/recuperar-contrasena")
    public ResponseEntity<Void> recoverPassword(
            @RequestParam(required = false) String token, @RequestParam(defaultValue = "MUNICIPAL") AccountRole portal) {
        return this.redirect(this.passwordRecovery.redirectToForm(token, portal));
    }

    @PostMapping("/restablecer-contrasena")
    public ResponseEntity<Void> resetPassword(@Valid @RequestBody PasswordResetRequest body) {
        this.passwordRecovery.resetPassword(body);
        return ResponseEntity.noContent().build();
    }

    private ResponseEntity<Void> redirect(URI location) {
        return ResponseEntity.status(HttpStatus.SEE_OTHER)
                .location(location)
                .cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer")
                .build();
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest credenciales, @RequestParam(required = false) AccountRole portal,
            HttpServletResponse response) {
        return this.setSessionCookie(this.usersService.login(credenciales.email(), credenciales.password(), portal), response);
    }

    @PostMapping("/activate2FA")
    public String activate2FA(@Valid @RequestBody LoginRequest body, @RequestParam(required = false) AccountRole portal) {
        return this.usersService.activar2FA(body.email(), body.password(), portal);
    }

    @PostMapping("/verify2FACode")
    public LoginResponse verify2FACode(@Valid @RequestBody LoginRequest body, @RequestParam(required = false) AccountRole portal,
            HttpServletResponse response) {
        return this.setSessionCookie(this.usersService.confirm2faCode(body, portal), response);
    }

    @GetMapping("/validateSession")
    public SessionResponse validateSession(
            @CookieValue(name = "sessionToken", required = false) String cookieToken,
            @RequestHeader(name = "X-Session-Token", required = false) String headerToken,
            HttpServletResponse response) {
        String token = headerToken != null ? headerToken : cookieToken;
        try {
            return this.usersService.validateSession(token);
        } catch (ResponseStatusException exception) {
            if (exception.getStatusCode() == HttpStatus.UNAUTHORIZED) {
                response.addHeader(HttpHeaders.SET_COOKIE, this.expiredSessionCookie().toString());
            }
            throw exception;
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @CookieValue(name = "sessionToken", required = false) String cookieToken,
            @RequestHeader(name = "X-Session-Token", required = false) String headerToken) {
        this.usersService.logout(headerToken != null ? headerToken : cookieToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, this.expiredSessionCookie().toString())
                .build();
    }

    @GetMapping("/firma")
    public ResponseEntity<FirmaPng> consultarFirma(
            @CookieValue(name = "sessionToken", required = false) String cookieToken,
            @RequestHeader(name = "X-Session-Token", required = false) String headerToken) {
        return this.usersService.consultarFirma(headerToken != null ? headerToken : cookieToken)
                .map(png -> ResponseEntity.ok().cacheControl(CacheControl.noStore())
                        .body(new FirmaPng(Base64.getEncoder().encodeToString(png))))
                .orElseGet(() -> ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build());
    }

    @PutMapping("/firma")
    public ResponseEntity<Void> guardarFirma(@Valid @RequestBody FirmaPng firma,
            @CookieValue(name = "sessionToken", required = false) String cookieToken,
            @RequestHeader(name = "X-Session-Token", required = false) String headerToken) {
        this.usersService.firmarCuentaExistente(headerToken != null ? headerToken : cookieToken, firma.firmaPng());
        return ResponseEntity.noContent().build();
    }

    private LoginResponse setSessionCookie(LoginResponse login, HttpServletResponse response) {
        if ("AUTHENTICATED".equals(login.status()) && login.token() != null) {
            response.addHeader(HttpHeaders.SET_COOKIE, this.sessionCookie(login.token()).toString());
            return new LoginResponse(login.status(), null, login.activationUrl());
        }
        return login;
    }

    private ResponseCookie sessionCookie(String token) {
        return ResponseCookie.from("sessionToken", token)
                .httpOnly(true)
                .secure(this.secureSessionCookie)
                .path("/")
                .maxAge(Duration.ofMinutes(this.minutosCaducidadSesion))
                .sameSite("Lax")
                .build();
    }

    private ResponseCookie expiredSessionCookie() {
        return ResponseCookie.from("sessionToken", "")
                .httpOnly(true)
                .secure(this.secureSessionCookie)
                .path("/")
                .maxAge(Duration.ZERO)
                .sameSite("Lax")
                .build();
    }
}
