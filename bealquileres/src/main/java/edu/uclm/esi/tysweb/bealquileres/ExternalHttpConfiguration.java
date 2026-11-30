package edu.uclm.esi.tysweb.bealquileres;

import java.time.Duration;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import edu.uclm.esi.tysweb.bealquileres.http.LogInterceptor;

@Configuration(proxyBeanMethods = false)
public class ExternalHttpConfiguration {

    @Bean
    ClientHttpRequestFactory externalRequestFactory(
            @Value("${app.http.connect-timeout}") Duration connectTimeout,
            @Value("${app.http.read-timeout}") Duration readTimeout) {
        return requestFactory(connectTimeout, readTimeout);
    }

    @Bean
    ClientHttpRequestFactory simulationStartRequestFactory(
            @Value("${app.http.connect-timeout}") Duration connectTimeout,
            @Value("${app.simulador.start-read-timeout}") Duration readTimeout) {
        return requestFactory(connectTimeout, readTimeout);
    }

    @Bean
    ClientHttpRequestFactory ideeRequestFactory(
            @Value("${app.http.connect-timeout}") Duration connectTimeout,
            @Value("${app.idee.read-timeout}") Duration readTimeout) {
        return requestFactory(connectTimeout, readTimeout);
    }

    @Bean
    RestClient usersClient(
            @Value("${app.users.url}") String usersServiceUrl,
            @Value("${app.users.read-timeout}") Duration readTimeout,
            @Value("${app.http.connect-timeout}") Duration connectTimeout) {
        return RestClient.builder().baseUrl(usersServiceUrl)
                .requestFactory(requestFactory(connectTimeout, readTimeout))
                .requestInterceptor((request, body, execution) -> {
                    String correlationId = null;
                    if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
                        correlationId = (String) attributes.getRequest().getAttribute(LogInterceptor.CORRELATION_ATTRIBUTE);
                    }
                    request.getHeaders().set(LogInterceptor.CORRELATION_HEADER,
                            correlationId == null ? UUID.randomUUID().toString() : correlationId);
                    return execution.execute(request, body);
                })
                .build();
    }

    private ClientHttpRequestFactory requestFactory(Duration connectTimeout, Duration readTimeout) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return factory;
    }
}
