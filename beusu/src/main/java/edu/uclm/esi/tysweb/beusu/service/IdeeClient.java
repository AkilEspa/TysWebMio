package edu.uclm.esi.tysweb.beusu.service;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.databind.JsonNode;

@Service
public class IdeeClient {

    private final RestClient restClient;

    public IdeeClient(
            @Value("${app.idee.url}") String baseUrl,
            @Value("${app.http.connect-timeout}") Duration connectTimeout,
            @Value("${app.idee.read-timeout:${IDEE_READ_TIMEOUT:15s}}") Duration readTimeout) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }

    public Boolean existe(String municipio) {
        JsonNode response = restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/collections/address/items")
                        .queryParam("component_AdminUnitName_4", "{municipio}")
                        .queryParam("f", "json")
                        .queryParam("offset", 0)
                        .queryParam("limit", 1)
                        .build(municipio))
                .retrieve()
                .body(JsonNode.class);

        int numberMatched = response == null ? -1 : response.path("numberMatched").asInt(-1);
        if (numberMatched < 0) {
            throw new RestClientException("IDEE no devolvió un número de direcciones válido.");
        }
        return numberMatched > 0;
    }
}
