package edu.uclm.esi.tysweb.bealquileres.http;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @Override
    protected ResponseEntity<Object> handleErrorResponseException(
            ErrorResponseException exception, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (exception instanceof ResponseStatusException functionalError
                && status.value() != 500
                && functionalError.getReason() != null
                && !functionalError.getReason().isBlank()) {
            return handleExceptionInternal(
                    exception, new ApiError(status.value(), functionalError.getReason()), headers, status, request);
        }
        return super.handleErrorResponseException(exception, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> createResponseEntity(
            Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        HttpHeaders jsonHeaders = new HttpHeaders();
        jsonHeaders.putAll(headers);
        jsonHeaders.setContentType(MediaType.APPLICATION_JSON);
        ApiError error = body instanceof ApiError apiError ? apiError : ApiError.forStatus(status.value());
        return new ResponseEntity<>(error, jsonHeaders, status);
    }

    @ExceptionHandler(RestClientException.class)
    public ResponseEntity<Object> handleExternalServiceFailure(RestClientException exception, WebRequest request) {
        HttpStatus status = exception instanceof ResourceAccessException
                ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.BAD_GATEWAY;
        return handleExceptionInternal(exception, ApiError.forStatus(status.value()), HttpHeaders.EMPTY, status, request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpectedFailure(Exception exception, WebRequest request) {
        LOGGER.error("Error no controlado durante una petición HTTP ({})", exception.getClass().getName());
        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
        return handleExceptionInternal(exception, ApiError.forStatus(status.value()), HttpHeaders.EMPTY, status, request);
    }
}
