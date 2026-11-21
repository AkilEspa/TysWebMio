package edu.uclm.esi.tysweb.beusu.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.stripe.model.PaymentIntent;
import com.stripe.exception.StripeException;
import com.stripe.net.RequestOptions;
import com.stripe.param.PaymentIntentCreateParams;
import com.stripe.param.PaymentIntentCaptureParams;
import com.stripe.param.PaymentIntentCancelParams;
import edu.uclm.esi.tysweb.beusu.dto.PurchasePaymentRequest;
import edu.uclm.esi.tysweb.beusu.dto.PurchasePaymentResponse;
import edu.uclm.esi.tysweb.beusu.dto.PurchasePaymentResponse.State;
import java.util.Map;

@Service
public class PaymentService {

    @Value("${stripe.secret-key:}")
    private String stripeSecretKey;

    @Value("${app.stripe.connect-timeout-ms}")
    private int connectTimeout;

    @Value("${app.stripe.read-timeout-ms}")
    private int readTimeout;

    public PurchasePaymentResponse preparePurchase(PurchasePaymentRequest purchase) {
        try {
            if (purchase.paymentIntentId() != null) {
                return this.purchaseResponse(this.getPurchaseIntent(purchase), purchase, true);
            }
            var params = PaymentIntentCreateParams.builder()
                    .setAmount(purchase.amountInCents())
                    .setCurrency("eur")
                    .setCaptureMethod(PaymentIntentCreateParams.CaptureMethod.MANUAL)
                    .addAllowedPaymentMethodType(PaymentIntentCreateParams.AllowedPaymentMethodType.CARD);
            this.purchaseMetadata(purchase).forEach(params::putMetadata);
            var intent = PaymentIntent.create(params.build(), this.purchaseOptions("intent", purchase));
            return this.purchaseResponse(intent, purchase, true);
        } catch (StripeException exception) {
            throw this.stripeException(exception);
        }
    }

    public PurchasePaymentResponse verifyPurchase(PurchasePaymentRequest purchase) {
        try {
            return this.purchaseResponse(this.getPurchaseIntent(purchase), purchase, false);
        } catch (StripeException exception) {
            throw this.stripeException(exception);
        }
    }

    public PurchasePaymentResponse capturePurchase(PurchasePaymentRequest purchase) {
        try {
            PaymentIntent intent = this.getPurchaseIntent(purchase);
            if (this.purchaseState(intent, purchase) == State.AUTHORIZED) {
                intent = intent.capture(PaymentIntentCaptureParams.builder()
                        .setAmountToCapture(purchase.amountInCents()).build(), this.purchaseOptions("capture", purchase));
            }
            return this.purchaseResponse(intent, purchase, false);
        } catch (StripeException exception) {
            throw this.stripeException(exception);
        }
    }

    public PurchasePaymentResponse cancelPurchase(PurchasePaymentRequest purchase) {
        try {
            PaymentIntent intent = this.getPurchaseIntent(purchase);
            State state = this.purchaseState(intent, purchase);
            if (state == State.PENDING || state == State.AUTHORIZED) {
                intent = intent.cancel(PaymentIntentCancelParams.builder().build(), this.purchaseOptions("cancel", purchase));
            }
            return this.purchaseResponse(intent, purchase, false);
        } catch (StripeException exception) {
            throw this.stripeException(exception);
        }
    }

    private PaymentIntent getPurchaseIntent(PurchasePaymentRequest purchase) throws StripeException {
        String intentId = purchase.paymentIntentId();
        if (intentId == null || !intentId.startsWith("pi_")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Falta la referencia del pago de la reserva.");
        }
        return PaymentIntent.retrieve(intentId, this.requestOptions());
    }

    private PurchasePaymentResponse purchaseResponse(
            PaymentIntent intent, PurchasePaymentRequest purchase, boolean includeSecret) {
        State state = this.purchaseState(intent, purchase);
        return new PurchasePaymentResponse(intent.getId(), includeSecret && state == State.PENDING
                ? intent.getClientSecret() : null, state);
    }

    private State purchaseState(PaymentIntent intent, PurchasePaymentRequest purchase) {
        var metadata = intent.getMetadata();
        if ((purchase.paymentIntentId() != null && !purchase.paymentIntentId().equals(intent.getId()))
                || !Long.valueOf(purchase.amountInCents()).equals(intent.getAmount())
                || !"eur".equals(intent.getCurrency()) || !"manual".equals(intent.getCaptureMethod())
                || metadata == null || !metadata.entrySet().containsAll(this.purchaseMetadata(purchase).entrySet())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El pago de Stripe no coincide con la reserva.");
        }
        if ("requires_capture".equals(intent.getStatus())
                && Long.valueOf(purchase.amountInCents()).equals(intent.getAmountCapturable())) {
            return State.AUTHORIZED;
        }
        if ("succeeded".equals(intent.getStatus())) {
            if (!Long.valueOf(purchase.amountInCents()).equals(intent.getAmountReceived())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "El importe capturado no coincide con la reserva.");
            }
            return State.PAID;
        }
        return "canceled".equals(intent.getStatus()) ? State.CANCELLED : State.PENDING;
    }

    private Map<String, String> purchaseMetadata(PurchasePaymentRequest purchase) {
        return Map.of("purpose", "vehicle_purchase", "reservation_id", purchase.reservationId(),
                "quantity", Integer.toString(purchase.quantity()), "customer_email", purchase.customerEmail(),
                "municipality", purchase.municipality());
    }

    private RequestOptions purchaseOptions(String operation, PurchasePaymentRequest purchase) {
        return this.requestOptionsBuilder().setIdempotencyKey("purchase-" + operation + "-" + purchase.reservationId()).build();
    }

    public static final long RENTAL_ACCESS_CENTS = 10_000L;

    public PaymentIntent prepareRentalAccess(String userId, String previousIntentId) {
        String key = "rental-access-" + userId + (previousIntentId == null ? "" : "-" + previousIntentId);
        try {
            var params = PaymentIntentCreateParams.builder()
                    .setAmount(RENTAL_ACCESS_CENTS)
                    .setCurrency("eur")
                    .addAllowedPaymentMethodType(PaymentIntentCreateParams.AllowedPaymentMethodType.CARD)
                    .putMetadata("purpose", "rental_access")
                    .putMetadata("citizen_id", userId);
            return validateRentalAccess(userId, PaymentIntent.create(params.build(),
                    this.requestOptionsBuilder().setIdempotencyKey(key).build()));
        } catch (StripeException exception) {
            throw this.stripeException(exception);
        }
    }

    public PaymentIntent retrieveRentalAccess(String userId, String intentId) {
        try {
            return validateRentalAccess(userId, PaymentIntent.retrieve(intentId, this.requestOptions()));
        } catch (StripeException exception) {
            throw this.stripeException(exception);
        }
    }

    private PaymentIntent validateRentalAccess(String userId, PaymentIntent payment) {
        var metadata = payment.getMetadata();
        if (!Long.valueOf(RENTAL_ACCESS_CENTS).equals(payment.getAmount()) || !"eur".equals(payment.getCurrency())
                || metadata == null || !"rental_access".equals(metadata.get("purpose"))
                || !userId.equals(metadata.get("citizen_id"))
                || ("succeeded".equals(payment.getStatus())
                        && !Long.valueOf(RENTAL_ACCESS_CENTS).equals(payment.getAmountReceived()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El pago de Stripe no coincide con la cuota de alta.");
        }
        return payment;
    }

    private RequestOptions requestOptions() {
        return this.requestOptionsBuilder().build();
    }

    private RequestOptions.RequestOptionsBuilder requestOptionsBuilder() {
        if (stripeSecretKey == null || stripeSecretKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Stripe no está configurado.");
        }
        return RequestOptions.builder()
                .setApiKey(stripeSecretKey)
                .setConnectTimeout(connectTimeout)
                .setReadTimeout(readTimeout);
    }

    private ResponseStatusException stripeException(StripeException exception) {
        return new ResponseStatusException(
                HttpStatus.BAD_GATEWAY,
                "No se pudo completar la operación con Stripe.",
                exception);
    }
}
