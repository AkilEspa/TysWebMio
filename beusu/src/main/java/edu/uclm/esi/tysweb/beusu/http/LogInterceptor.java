package edu.uclm.esi.tysweb.beusu.http;

import java.io.IOException;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.servlet.HandlerMapping;

import edu.uclm.esi.tysweb.beusu.service.LogService;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class LogInterceptor extends OncePerRequestFilter {

    private static final String CORRELATION_HEADER = "X-Correlation-Id";
    private final LogService logService;

    public LogInterceptor(LogService logService) {
        this.logService = logService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Instant receivedAt = Instant.now();
        HttpServletRequest auditedRequest = cacheJsonBody(request);
        String correlationId = correlationId(request.getHeader(CORRELATION_HEADER));
        try {
            chain.doFilter(auditedRequest, response);
        } catch (ServletException | IOException | RuntimeException exception) {
            int status = response.isCommitted() ? response.getStatus() : HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
            logResult(correlationId, receivedAt, auditedRequest, status);
            throw exception;
        }

        if (!request.isAsyncStarted()) {
            logResult(correlationId, receivedAt, auditedRequest, response.getStatus());
            return;
        }

        request.getAsyncContext().addListener(new AsyncListener() {
            @Override
            public void onComplete(AsyncEvent event) {
                logResult(correlationId, receivedAt, auditedRequest, response.getStatus());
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

    private String correlationId(String header) {
        if (header != null && header.length() == 36) {
            try {
                return UUID.fromString(header).toString();
            } catch (IllegalArgumentException ignored) {
                // Una cabecera externa inválida recibe un identificador nuevo.
            }
        }
        return UUID.randomUUID().toString();
    }

    private HttpServletRequest cacheJsonBody(HttpServletRequest request) {
        String contentType = request.getContentType();
        if (contentType == null) {
            return request;
        }
        String type = contentType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        if (MediaType.APPLICATION_JSON_VALUE.equals(type) || type.endsWith("+json")) {
            return new ContentCachingRequestWrapper(request, LogService.MAX_BODY_BYTES + 1);
        }
        return request;
    }

    private void logResult(String correlationId, Instant receivedAt, HttpServletRequest request, int status) {
        Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String resource = route == null ? "sin-ruta" : route.toString();
        byte[] body = request instanceof ContentCachingRequestWrapper cached ? cached.getContentAsByteArray() : null;
        this.logService.registrar(correlationId, receivedAt, request.getMethod(), resource, body, status);
    }
}
