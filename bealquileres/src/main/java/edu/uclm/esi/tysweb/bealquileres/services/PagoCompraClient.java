package edu.uclm.esi.tysweb.bealquileres.services;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.bealquileres.model.ReservaCompra;

@Component
public class PagoCompraClient {
    enum PaymentState { PENDING, AUTHORIZED, PAID, CANCELLED }

    record Order(String reservationId, int quantity, String customerEmail, String municipality,
            long amountInCents, String paymentIntentId) {
        Order(ReservaCompra reservation) {
            this(reservation.getId(), reservation.getQuantity(), reservation.getBuyer(), reservation.getMunicipio().getName(),
                    reservation.getAmountInCents(), reservation.getPaymentIntentId());
        }
    }

    record Payment(String paymentIntentId, String clientSecret, PaymentState state) {}

    private final RestClient usersClient;
    private final String serviceKey;

    public PagoCompraClient(RestClient usersClient, @Value("${app.purchase.service-key}") String serviceKey) {
        this.usersClient = usersClient;
        this.serviceKey = serviceKey.strip();
    }

    void requireConfigured() {
        if (this.serviceKey.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "El servicio de compras no está configurado.");
        }
    }

    Payment exchange(String operation, Order order) {
        this.requireConfigured();
        Payment payment;
        try {
            payment = this.usersClient.post()
                    .uri("/payments/purchases/{operation}", operation)
                    .header("X-Purchase-Service-Key", this.serviceKey)
                    .body(order)
                    .retrieve()
                    .body(Payment.class);
        } catch (HttpClientErrorException.Forbidden exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "La clave interna de compra no coincide entre beusu y bealquileres.", exception);
        } catch (RestClientResponseException exception) {
            String message = exception.getStatusCode().value() == 503
                    ? "beusu no tiene disponible el servicio de compra. Comprueba la clave interna y la configuración de Stripe."
                    : "El servicio de pagos rechazó la operación. Puedes volver a consultar la misma reserva.";
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, message, exception);
        } catch (RestClientException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "No se pudo comprobar el pago. Puedes volver a consultar la misma reserva.", exception);
        }
        if (payment == null || payment.state() == null || payment.paymentIntentId() == null
                || !payment.paymentIntentId().startsWith("pi_")
                || (order.paymentIntentId() != null && !order.paymentIntentId().equals(payment.paymentIntentId()))) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "El servicio de pagos no devolvió el pago de esta reserva.");
        }
        return payment;
    }
}
