package edu.uclm.esi.tysweb.beusu.http;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.beusu.dto.SessionResponse;
import edu.uclm.esi.tysweb.beusu.model.AccountRole;
import edu.uclm.esi.tysweb.beusu.service.RentalAccessService;
import edu.uclm.esi.tysweb.beusu.service.RentalAccessService.Access;
import edu.uclm.esi.tysweb.beusu.service.UsersService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/payments/alta")
@CrossOrigin(origins = { "${app.frontend.url:http://localhost:4200}",
        "${app.frontend.secondary-url:http://localhost:4201}" }, allowCredentials = "true")
public class PagoController {
    public record RegistrationPayment(@NotBlank @Size(max = 36) String token) {}
    private final RentalAccessService access;
    private final UsersService users;

    public PagoController(RentalAccessService access, UsersService users) {
        this.access = access;
        this.users = users;
    }

    @GetMapping
    public Access status(@CookieValue(name = "sessionToken", required = false) String cookie,
            @RequestHeader(name = "X-Session-Token", required = false) String header) {
        return RentalAccessService.status(this.citizen(cookie, header).rentalAccessPaid());
    }

    @PostMapping("/intento")
    public Access prepare(@CookieValue(name = "sessionToken", required = false) String cookie,
            @RequestHeader(name = "X-Session-Token", required = false) String header) {
        return this.access.prepare(this.citizen(cookie, header).email());
    }

    @PostMapping("/confirmar")
    public Access confirm(@CookieValue(name = "sessionToken", required = false) String cookie,
            @RequestHeader(name = "X-Session-Token", required = false) String header) {
        return this.access.confirm(this.citizen(cookie, header).email());
    }

    @PostMapping("/registro/intento")
    public Access prepareRegistration(@Valid @RequestBody RegistrationPayment request) {
        return this.access.prepareRegistration(request.token());
    }

    @PostMapping("/registro/confirmar")
    public Access confirmRegistration(@Valid @RequestBody RegistrationPayment request) {
        return this.access.confirmRegistration(request.token());
    }

    private SessionResponse citizen(String cookie, String header) {
        String token = header == null || header.isBlank() ? cookie : header;
        if (token == null || token.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Inicia sesión para continuar.");
        }
        SessionResponse user = this.users.validateSession(token);
        if (user.role() != AccountRole.CITIZEN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "La cuota de alta corresponde a cuentas ciudadanas.");
        }
        return user;
    }
}
