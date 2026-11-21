package edu.uclm.esi.tysweb.bealquileres.ws;

import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import edu.uclm.esi.tysweb.bealquileres.SessionAuthorization;
import edu.uclm.esi.tysweb.bealquileres.SessionAuthorization.Role;
import edu.uclm.esi.tysweb.bealquileres.services.MapaService;
import edu.uclm.esi.tysweb.bealquileres.services.SimuladorClient.PuntoRuta;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
public class WS extends TextWebSocketHandler {
    private static final long VALIDACION_NS = Duration.ofSeconds(30).toNanos();
    private final Map<String, Suscripcion> subscriptions = new ConcurrentHashMap<>();
    private final MapaService map;
    private final SessionAuthorization authorization;
    private final ObjectMapper json;

    public record Mensaje(String tipo, Object datos) {}
    public record Consulta(String tipo, Long vehicleId) {}
    public record Ruta(Long vehicleId, List<PuntoRuta> puntos) {}

    private static class Suscripcion {
        final WebSocketSession socket;
        final String town;
        final String token;
        volatile long validatedAt = System.nanoTime();

        Suscripcion(WebSocketSession session) {
            this.socket = new ConcurrentWebSocketSessionDecorator(session, 5_000, 256 * 1024);
            this.town = (String) session.getAttributes().get(WSConfigurer.MUNICIPALITY);
            this.token = (String) session.getAttributes().get(WSConfigurer.SESSION_TOKEN);
        }
    }

    public WS(MapaService map, SessionAuthorization authorization, ObjectMapper json) {
        this.map = map;
        this.authorization = authorization;
        this.json = json;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        session.setTextMessageSizeLimit(4096);
        Suscripcion subscription = new Suscripcion(session);
        this.subscriptions.put(session.getId(), subscription);
        this.enviarMapa(subscription, new HashMap<>());
    }

    @Scheduled(fixedDelayString = "${app.map.refresh-delay}", initialDelayString = "${app.map.refresh-delay}")
    public void actualizarMapas() {
        Map<String, TextMessage> snapshots = new HashMap<>();
        for (Suscripcion subscription : this.subscriptions.values()) {
            if (System.nanoTime() - subscription.validatedAt < VALIDACION_NS || this.validar(subscription)) {
                this.enviarMapa(subscription, snapshots);
            }
        }
    }

    private void enviarMapa(Suscripcion subscription, Map<String, TextMessage> snapshots) {
        try {
            TextMessage message = snapshots.computeIfAbsent(subscription.town,
                    town -> this.message("mapa", this.map.consultar(town)));
            subscription.socket.sendMessage(message);
        } catch (IOException | RuntimeException exception) {
            this.cerrar(subscription, CloseStatus.SERVER_ERROR);
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
        Suscripcion subscription = this.subscriptions.get(session.getId());
        if (subscription == null || !this.validar(subscription)) return;
        try {
            Consulta request = this.json.readValue(message.getPayload(), Consulta.class);
            if (request == null || !"consultar_ruta".equals(request.tipo()) || request.vehicleId() == null
                    || request.vehicleId() <= 0) {
                subscription.socket.sendMessage(this.message("error", "La consulta del mapa no es válida."));
                return;
            }
            var route = this.map.getRuta(subscription.town, request.vehicleId());
            subscription.socket.sendMessage(this.message("ruta", new Ruta(request.vehicleId(), route)));
        } catch (JacksonException exception) {
            subscription.socket.sendMessage(this.message("error", "La consulta del mapa no es válida."));
        } catch (ResponseStatusException exception) {
            subscription.socket.sendMessage(this.message("error", exception.getReason()));
        } catch (RestClientException exception) {
            subscription.socket.sendMessage(this.message("error", "No se pudo consultar la ruta en el simulador."));
        }
    }

    private boolean validar(Suscripcion subscription) {
        try {
            var session = this.authorization.require(subscription.token, Role.MUNICIPAL);
            if (subscription.town.equals(session.municipio())) {
                subscription.validatedAt = System.nanoTime();
                return true;
            }
            this.cerrar(subscription, CloseStatus.POLICY_VIOLATION);
        } catch (ResponseStatusException exception) {
            this.cerrar(subscription, exception.getStatusCode().is5xxServerError()
                    ? CloseStatus.SERVER_ERROR : CloseStatus.POLICY_VIOLATION);
        }
        return false;
    }

    private TextMessage message(String type, Object content) {
        return new TextMessage(this.json.writeValueAsString(new Mensaje(type, content)));
    }

    private void cerrar(Suscripcion subscription, CloseStatus reason) {
        this.subscriptions.remove(subscription.socket.getId(), subscription);
        try {
            subscription.socket.close(reason);
        } catch (IOException ignored) {
            // La conexión ya no admite mensajes.
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        Suscripcion subscription = this.subscriptions.get(session.getId());
        if (subscription != null) this.cerrar(subscription, CloseStatus.SERVER_ERROR);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        this.subscriptions.remove(session.getId());
    }
}
