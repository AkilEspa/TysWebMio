package edu.uclm.esi.tysweb.bealquileres.services;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import edu.uclm.esi.tysweb.bealquileres.http.AlquilerController.RutaAPie;

@Component
public class CartoCiudadWalkingClient {
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RouteResponse(Boolean found, Double distance, String geom) {}

    private final RestClient restClient;

    public CartoCiudadWalkingClient(@Qualifier("externalRequestFactory") ClientHttpRequestFactory requestFactory) {
        this.restClient = RestClient.builder()
                .baseUrl("https://www.cartociudad.es")
                .requestFactory(requestFactory)
                .build();
    }

    public RutaAPie getRoute(double latitude, double longitude, double stationLatitude, double stationLongitude) {
        var response = this.restClient.get()
                .uri(builder -> builder.path("/services/api/route")
                        .queryParam("orig", latitude + "," + longitude)
                        .queryParam("dest", stationLatitude + "," + stationLongitude)
                        .queryParam("locale", "es")
                        .queryParam("vehicle", "WALK")
                        .build())
                .retrieve()
                .body(RouteResponse.class);

        if (response != null && Boolean.FALSE.equals(response.found())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "CartoCiudad no encontró una ruta a pie.");
        }
        if (response == null || !Boolean.TRUE.equals(response.found()) || response.geom() == null || response.geom().isBlank()
                || response.distance() == null || !Double.isFinite(response.distance()) || response.distance() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "CartoCiudad devolvió una ruta a pie incompleta.");
        }
        return new RutaAPie(response.distance(), response.geom());
    }
}
