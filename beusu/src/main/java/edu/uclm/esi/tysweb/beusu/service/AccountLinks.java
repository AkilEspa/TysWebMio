package edu.uclm.esi.tysweb.beusu.service;

import java.net.URI;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import edu.uclm.esi.tysweb.beusu.model.AccountRole;

@Component
public class AccountLinks {

    private final String usersUrl;
    private final String municipalUrl;
    private final String citizenUrl;

    public AccountLinks(
            @Value("${app.users.public-url}") String usersUrl,
            @Value("${app.frontend.public-url}") String municipalUrl,
            @Value("${app.frontend.citizen-public-url}") String citizenUrl) {
        this.usersUrl = usersUrl;
        this.municipalUrl = municipalUrl;
        this.citizenUrl = citizenUrl;
    }

    public URI confirmationLink(String token) {
        return usersLink("confirmar-cuenta", token).build().toUri();
    }

    public URI passwordRecoveryLink(AccountRole role, String token) {
        return usersLink("recuperar-contrasena", token).queryParam("portal", role).build().toUri();
    }

    public URI confirmedLogin(AccountRole role) {
        return frontendLink(role, "login").queryParam("confirmation", "success").build().toUri();
    }

    public URI citizenCheckout(String token) {
        return frontendLink(AccountRole.CITIZEN, "activar-cuenta").fragment("token=" + token).build().toUri();
    }

    public URI passwordForm(AccountRole role, String token) {
        var link = frontendLink(role, "nueva-contrasena");
        if (token != null) {
            link.fragment("token=" + token);
        }
        return link.build().toUri();
    }

    private UriComponentsBuilder usersLink(String endpoint, String token) {
        return UriComponentsBuilder.fromUriString(usersUrl)
                .pathSegment("users", endpoint).queryParam("token", token);
    }

    private UriComponentsBuilder frontendLink(AccountRole role, String endpoint) {
        return UriComponentsBuilder.fromUriString(role == AccountRole.CITIZEN ? citizenUrl : municipalUrl)
                .pathSegment(endpoint);
    }
}
