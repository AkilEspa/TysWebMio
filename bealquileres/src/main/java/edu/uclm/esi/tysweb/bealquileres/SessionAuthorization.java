package edu.uclm.esi.tysweb.bealquileres;

import java.util.Arrays;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Component
public class SessionAuthorization {

    public enum Role { MUNICIPAL, CITIZEN }

    public record SessionUser(String nombre, String email, String municipio, Role role, Boolean rentalAccessPaid) {}

    private final RestClient usersClient;

    public SessionAuthorization(RestClient usersClient) {
        this.usersClient = usersClient;
    }

    public String tokenFrom(HttpServletRequest request) {
        String header = request.getHeader("X-Session-Token");
        if (header != null && !header.isBlank()) {
            return header;
        }
        Cookie[] cookies = request.getCookies();
        return cookies == null ? null : Arrays.stream(cookies)
                .filter(cookie -> "sessionToken".equals(cookie.getName()))
                .map(Cookie::getValue)
                .findFirst()
                .orElse(null);
    }

    public SessionUser require(String token, Role role) {
        if (token == null || token.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Inicia sesión para continuar.");
        }
        SessionUser session;
        try {
            session = this.usersClient.get()
                    .uri("/users/validateSession")
                    .header("X-Session-Token", token)
                    .retrieve()
                    .body(SessionUser.class);
        } catch (HttpClientErrorException.Unauthorized exception) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "La sesión no es válida o ha caducado.");
        } catch (RestClientException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "No se pudo validar la sesión con el servicio de usuarios", exception);
        }
        if (session == null || session.email() == null || session.role() == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "El servicio de usuarios no devolvió la sesión validada");
        }
        if (session.role() != role || (role == Role.MUNICIPAL
                && (session.municipio() == null || session.municipio().isBlank()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Esta cuenta no puede realizar la operación.");
        }
        return session;
    }
}
