package edu.uclm.esi.tysweb.bealquileres;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
public class ExternalHttpConfiguration {

    @Bean
    ClientHttpRequestFactory externalRequestFactory(
            @Value("${app.http.connect-timeout}") Duration connectTimeout,
            @Value("${app.http.read-timeout}") Duration readTimeout) {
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
                .requestFactory(requestFactory(connectTimeout, readTimeout)).build();
    }

    private ClientHttpRequestFactory requestFactory(Duration connectTimeout, Duration readTimeout) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return factory;
    }
}
