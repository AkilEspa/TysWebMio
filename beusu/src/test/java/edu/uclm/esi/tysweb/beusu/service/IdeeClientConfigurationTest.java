package edu.uclm.esi.tysweb.beusu.service;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

class IdeeClientConfigurationTest {

    @Test
    void arrancaConUnaConfiguracionAnteriorSinElTiempoDeLecturaDeIdee() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("configuracion-anterior", Map.of(
                    "app.idee.url", "https://api-features.idee.es",
                    "app.http.connect-timeout", "2s",
                    "app.http.read-timeout", "5s")));
            context.getBeanFactory().setConversionService(ApplicationConversionService.getSharedInstance());
            context.register(IdeeClient.class);
            context.refresh();

            assertNotNull(context.getBean(IdeeClient.class));
        }
    }
}
