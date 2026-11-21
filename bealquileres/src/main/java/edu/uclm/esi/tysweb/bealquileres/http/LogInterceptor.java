package edu.uclm.esi.tysweb.bealquileres.http;

import java.io.IOException;
import java.time.Instant;

import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class LogInterceptor extends OncePerRequestFilter {

    private static final Logger AUDIT = LoggerFactory.getLogger("tysweb.audit");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Instant receivedAt = Instant.now();
        try {
            chain.doFilter(request, response);
        } catch (ServletException | IOException | RuntimeException exception) {
            int status = response.isCommitted() ? response.getStatus() : HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
            logResult(receivedAt, request, status);
            throw exception;
        }

        if (!request.isAsyncStarted()) {
            logResult(receivedAt, request, response.getStatus());
            return;
        }

        request.getAsyncContext().addListener(new AsyncListener() {
            @Override
            public void onComplete(AsyncEvent event) {
                logResult(receivedAt, request, response.getStatus());
            }

            @Override
            public void onStartAsync(AsyncEvent event) {
                event.getAsyncContext().addListener(this);
            }

            @Override
            public void onTimeout(AsyncEvent event) {
                // La respuesta final se registra cuando termina el procesamiento.
            }

            @Override
            public void onError(AsyncEvent event) {
                // La respuesta final se registra cuando termina el procesamiento.
            }
        });
    }

    private void logResult(Instant receivedAt, HttpServletRequest request, int status) {
        Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        AUDIT.info("fecha={} metodo={} recurso={} estado={}",
                receivedAt, request.getMethod(), route == null ? "sin-ruta" : route, status);
    }
}
