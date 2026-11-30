package edu.uclm.esi.tysweb.bealquileres.services;

import java.util.List;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.bealquileres.dto.VehiculoSimulador;
@Service 
public class SimuladorClient {
    public record InicioViaje(Long vehicleId, String originStationId, String destinationStationId,
            String waypointStationId, double battery, double metres) {}

    public record PuntoRuta(double latitude, double longitude) {}

    private final RestClient restClient;
    private final RestClient simulationStartClient;
    private final String serviceKey;

    public SimuladorClient(
            @Qualifier("externalRequestFactory") ClientHttpRequestFactory externalRequestFactory,
            @Qualifier("simulationStartRequestFactory") ClientHttpRequestFactory simulationStartRequestFactory,
            @Value("${app.simulador.url}") String baseUrl,
            @Value("${app.simulador.service-key}") String serviceKey) {
        this.serviceKey = serviceKey;
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(externalRequestFactory)
                .build();
        this.simulationStartClient = this.restClient.mutate().requestFactory(simulationStartRequestFactory).build();
    }

    public void requireConfigured() {
        if (this.serviceKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "El servicio de simulación no está configurado.");
        }
    }

    public void startRental(Long id, InicioViaje route) {
        this.requireConfigured();
        this.simulationStartClient.post()
                .uri("/simulador/alquileres/{id}", id)
                .header("X-Simulation-Service-Key", this.serviceKey)
                .body(route)
                .retrieve()
                .toBodilessEntity();
    }
    public List<VehiculoSimulador> getVehiculos(String city) {
       
        List<VehiculoSimulador> response = restClient.get()
                .uri(uriBuilder -> uriBuilder
                    .path("/simulador/getVehiculos/")
                    .pathSegment(city)
                    .build())
                .retrieve()
                .body(new ParameterizedTypeReference<List<VehiculoSimulador>>() {});
        if (response == null)
            return List.of();

        return response;

    }

    public List<PuntoRuta> getRuta(String city, Long vehicleId) {
        List<PuntoRuta> result = this.restClient.get()
                .uri(builder -> builder.pathSegment("simulador", "getRuta", city)
                        .queryParam("matricula", vehicleId).build())
                .retrieve()
                .body(new ParameterizedTypeReference<List<PuntoRuta>>() {});
        return result == null ? List.of() : result;
    }
}
