package edu.uclm.esi.tysweb.bealquileres;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Map;

import edu.uclm.esi.tysweb.bealquileres.SessionAuthorization.Role;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Configuration
public class WebConfiguration implements WebMvcConfigurer {
    private static final String[] CITIZEN_PATHS = { "/api/alquileres", "/api/alquileres/**" };
    private final SessionAuthorization authorization;
    private final String[] frontendUrls;

    public WebConfiguration(
            SessionAuthorization authorization,
            @Value("${app.frontend.url:http://localhost:4200}") String frontendUrl,
            @Value("${app.frontend.secondary-url:http://localhost:4201}") String secondaryFrontendUrl) {
        this.authorization = authorization;
        this.frontendUrls = new String[] { frontendUrl, secondaryFrontendUrl };
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SessionAuthorizationInterceptor(this.authorization, Role.MUNICIPAL))
                .addPathPatterns("/api/**", "/mapa/**")
                .excludePathPatterns(CITIZEN_PATHS);
        registry.addInterceptor(new SessionAuthorizationInterceptor(this.authorization, Role.CITIZEN))
                .addPathPatterns(CITIZEN_PATHS);
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOrigins(this.frontendUrls)
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true);
    }
}

class SessionAuthorizationInterceptor implements HandlerInterceptor {
    private final SessionAuthorization authorization;
    private final Role role;

    SessionAuthorizationInterceptor(SessionAuthorization authorization, Role role) {
        this.authorization = authorization;
        this.role = role;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String token = this.authorization.tokenFrom(request);
        var session = this.authorization.require(token, this.role);
        validateMunicipalPath(request, session.municipio());
        request.setAttribute("authenticatedUserEmail", session.email());
        request.setAttribute("authenticatedRentalAccessPaid", Boolean.TRUE.equals(session.rentalAccessPaid()));
        request.setAttribute("authenticatedMunicipality", session.municipio());
        request.setAttribute("authenticatedSessionToken", token);
        return true;
    }

    private void validateMunicipalPath(HttpServletRequest request, String municipality) {
        if (this.role == Role.MUNICIPAL
                && request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> variables) {
            Object city = variables.containsKey("municipio") ? variables.get("municipio") : variables.get("city");
            if (city instanceof String name && !municipality.equalsIgnoreCase(name)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "La operación pertenece a otro municipio.");
            }
        }
    }
}
