package edu.uclm.esi.tysweb.bealquileres.services;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@Component
public class MunicipioUbicacionClient {
    private static final String MUNICIPAL_LAYER = "AU.AdministrativeUnit";
    private static final double HALF_WINDOW = 0.0002;

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record FeatureInfo(List<AdministrativeUnit> features) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record AdministrativeUnit(UnitProperties properties) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record UnitProperties(String nameunit, String nationallevel) {
        boolean isMunicipality() {
            return this.nationallevel != null && this.nationallevel.endsWith("/4thOrder")
                    && this.nameunit != null && !this.nameunit.isBlank();
        }
    }

    private final RestClient restClient;

    public MunicipioUbicacionClient(@Qualifier("ideeRequestFactory") ClientHttpRequestFactory requestFactory,
            @Value("${app.municipal-boundaries.url}") String serviceUrl) {
        this.restClient = RestClient.builder().baseUrl(serviceUrl).requestFactory(requestFactory).build();
    }

    public Optional<String> findMunicipality(double latitude, double longitude) {
        // CRS:84 usa longitud-latitud. El centro de la cuadrícula coincide con el punto consultado.
        String bbox = (longitude - HALF_WINDOW) + "," + (latitude - HALF_WINDOW) + ","
                + (longitude + HALF_WINDOW) + "," + (latitude + HALF_WINDOW);
        FeatureInfo response;
        try {
            response = this.restClient.get()
                    .uri(builder -> builder.path("/unidades-administrativas").queryParam("service", "WMS")
                            .queryParam("request", "GetFeatureInfo").queryParam("version", "1.3.0")
                            .queryParam("layers", MUNICIPAL_LAYER).queryParam("query_layers", MUNICIPAL_LAYER)
                            .queryParam("styles", "").queryParam("crs", "CRS:84").queryParam("bbox", bbox)
                            .queryParam("width", 101).queryParam("height", 101).queryParam("i", 50).queryParam("j", 50)
                            .queryParam("feature_count", 8).queryParam("format", "image/png")
                            .queryParam("info_format", "application/json").queryParam("propertyName", "nameunit,nationallevel")
                            .build()).retrieve().body(FeatureInfo.class);
        } catch (RestClientException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "No se pudo consultar el municipio de estas coordenadas. Vuelve a intentarlo.");
        }
        if (response == null || response.features() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "El IGN devolvió una respuesta municipal incompleta.");
        }
        return response.features().stream().filter(Objects::nonNull).map(AdministrativeUnit::properties)
                .filter(Objects::nonNull).filter(UnitProperties::isMunicipality).map(UnitProperties::nameunit)
                .sorted().findFirst();
    }
}
