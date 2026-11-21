package edu.uclm.esi.tysweb.bealquileres.services;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.IntConsumer;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.bealquileres.dto.CartoCiudadResponse;
import edu.uclm.esi.tysweb.bealquileres.dto.FeatureDto;

@Component
public class CartoCiudadClient {

    private static final int PAGE_SIZE = 500;
    private final RestClient restClient;

    public CartoCiudadClient(
            @Qualifier("ideeRequestFactory") ClientHttpRequestFactory ideeRequestFactory,
            @Value("${app.idee.url}") String baseUrl) {
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(ideeRequestFactory)
                .build();
    }

    public List<FeatureDto> loadMunicipality(String municipality, IntConsumer progress) {
        var features = new ArrayList<FeatureDto>();
        var ids = new HashSet<String>();
        var provinces = new HashSet<String>();
        CartoCiudadResponse page = this.getPage(municipality, 0, PAGE_SIZE);
        int total = page.numberMatched();

        while (true) {
            if (page.numberMatched() != total || features.size() + page.features().size() > total
                    || (features.size() < total && page.features().isEmpty())) {
                throw new RestClientException("IDEE devolvió una carga de direcciones incompleta.");
            }
            for (FeatureDto feature : page.features()) {
                if (feature == null || feature.id() == null || feature.id().isBlank() || !ids.add(feature.id())
                        || feature.properties() == null
                        || !municipality.equalsIgnoreCase(feature.properties().municipality())) {
                    throw new RestClientException("IDEE devolvió una dirección repetida o ajena al municipio.");
                }
                String province = feature.properties().province();
                if (province != null && !province.isBlank() && provinces.add(province) && provinces.size() > 1) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "El nombre de la cuenta coincide con municipios de varias provincias.");
                }
                features.add(feature);
            }

            progress.accept(features.size());
            if (features.size() == total) {
                return features;
            }
            page = this.getPage(municipality, features.size(), PAGE_SIZE);
        }
    }

    public int getNumeroDeDirecciones(String municipality) {
        return this.getPage(municipality, 0, 1).numberMatched();
    }

    private CartoCiudadResponse getPage(String municipality, int offset, int limit) {
        CartoCiudadResponse response = this.restClient.get()
                .uri(builder -> builder.path("/collections/address/items")
                        .queryParam("component_AdminUnitName_4", "{municipality}")
                        .queryParam("f", "json")
                        .queryParam("offset", offset)
                        .queryParam("limit", limit)
                        .build(municipality))
                .retrieve()
                .body(CartoCiudadResponse.class);

        if (response == null || response.features() == null
                || response.numberMatched() == null || response.numberMatched() < 0) {
            throw new RestClientException("IDEE no devolvió los puntos de interés solicitados.");
        }
        return response;
    }
}
