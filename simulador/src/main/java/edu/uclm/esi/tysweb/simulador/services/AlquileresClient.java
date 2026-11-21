package edu.uclm.esi.tysweb.simulador.services;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class AlquileresClient {
    public record Posicion(long vehicleId, String destinationStationId, double metres, double latitude,
            double longitude, double kmh, String street) {}

    private final RestClient restClient;
    private final String key;

    public AlquileresClient(@Value("${app.alquileres.url}") String url,
            @Value("${app.simulador.service-key}") String key,
            @Value("${app.http.connect-timeout}") Duration connectTimeout,
            @Value("${app.http.read-timeout}") Duration readTimeout) {
        this.key = key;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        this.restClient = RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }

    public void informar(long id, Posicion position, boolean arrival) {
        this.restClient.put().uri("/internal/simulacion/alquileres/{id}/{event}", id, arrival ? "llegada" : "progreso")
                .header("X-Simulation-Service-Key", this.key).body(position)
                .retrieve().toBodilessEntity();
    }
}
