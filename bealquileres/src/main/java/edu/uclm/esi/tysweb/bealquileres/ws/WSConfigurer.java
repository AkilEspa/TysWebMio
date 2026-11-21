package edu.uclm.esi.tysweb.bealquileres.ws;

import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.HandshakeInterceptor;

import edu.uclm.esi.tysweb.bealquileres.SessionAuthorization;
import edu.uclm.esi.tysweb.bealquileres.SessionAuthorization.Role;

@Configuration
@EnableWebSocket
public class WSConfigurer implements WebSocketConfigurer {

    static final String SESSION_TOKEN = "sessionToken";
    static final String MUNICIPALITY = "municipio";
    private final WS ws;
    private final SessionAuthorization authorization;
    private final String frontendUrl;

    public WSConfigurer(WS ws, SessionAuthorization authorization,
            @Value("${app.frontend.url:http://localhost:4200}") String frontendUrl) {
        this.ws = ws;
        this.authorization = authorization;
        this.frontendUrl = frontendUrl;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(this.ws, "/ws")
                .setAllowedOrigins(this.frontendUrl)
                .addInterceptors(new HandshakeInterceptor() {
                    @Override
                    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                            WebSocketHandler handler, Map<String, Object> attributes) {
                        if (!(request instanceof ServletServerHttpRequest servletRequest)) {
                            response.setStatusCode(HttpStatus.UNAUTHORIZED);
                            return false;
                        }
                        String token = authorization.tokenFrom(servletRequest.getServletRequest());
                        try {
                            var session = authorization.require(token, Role.MUNICIPAL);
                            attributes.put(SESSION_TOKEN, token);
                            attributes.put(MUNICIPALITY, session.municipio());
                            return true;
                        } catch (ResponseStatusException exception) {
                            response.setStatusCode(exception.getStatusCode());
                            return false;
                        }
                    }

                    @Override
                    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                            WebSocketHandler handler, Exception exception) {
                    }
                });
    }
}
