package edu.uclm.esi.tysweb.beusu.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.stripe.model.PaymentIntent;
import com.stripe.net.RequestOptions;
import com.stripe.param.PaymentIntentCaptureParams;
import com.stripe.param.PaymentIntentCreateParams;

import edu.uclm.esi.tysweb.beusu.dto.PurchasePaymentRequest;
import edu.uclm.esi.tysweb.beusu.dto.PurchasePaymentResponse.State;

class PurchasePaymentTests {
    private static final String RESERVATION = "5ab92958-749e-44db-9e78-50f66e83943b";
    private final PaymentService service = new PaymentService();

    @BeforeEach
    void configure() {
        ReflectionTestUtils.setField(this.service, "stripeSecretKey", "sk_test_fixture");
        ReflectionTestUtils.setField(this.service, "connectTimeout", 2000);
        ReflectionTestUtils.setField(this.service, "readTimeout", 5000);
    }

    @Test
    void preparaUnaAutorizacionManualVinculadaALaReserva() throws Exception {
        try (var stripe = mockStatic(PaymentIntent.class)) {
            stripe.when(() -> PaymentIntent.create(any(PaymentIntentCreateParams.class), any(RequestOptions.class)))
                    .thenAnswer(call -> {
                        PaymentIntentCreateParams params = call.getArgument(0);
                        RequestOptions options = call.getArgument(1);
                        assertEquals(120000L, params.getAmount());
                        assertEquals("eur", params.getCurrency());
                        assertEquals(PaymentIntentCreateParams.CaptureMethod.MANUAL, params.getCaptureMethod());
                        assertEquals(java.util.List.of(PaymentIntentCreateParams.AllowedPaymentMethodType.CARD),
                                params.getAllowedPaymentMethodTypes());
                        assertEquals(RESERVATION, params.getMetadata().get("reservation_id"));
                        assertEquals("purchase-intent-" + RESERVATION, options.getIdempotencyKey());
                        var intent = fixture("requires_payment_method");
                        intent.setClientSecret("pi_fixture_secret");
                        return intent;
                    });
            assertEquals("pi_fixture_secret", this.service.preparePurchase(request(null)).clientSecret());
        }
    }

    @Test
    void compruebaLaAutorizacionYElImporteCapturadoEnStripe() throws Exception {
        var authorized = spy(fixture("requires_capture"));
        authorized.setAmountCapturable(120000L);
        var captured = fixture("succeeded");
        captured.setAmountReceived(120000L);
        doAnswer(call -> {
            PaymentIntentCaptureParams params = call.getArgument(0);
            RequestOptions options = call.getArgument(1);
            assertEquals(120000L, params.getAmountToCapture());
            assertEquals("purchase-capture-" + RESERVATION, options.getIdempotencyKey());
            return captured;
        }).when(authorized).capture(any(PaymentIntentCaptureParams.class), any(RequestOptions.class));

        try (var stripe = mockStatic(PaymentIntent.class)) {
            stripe.when(() -> PaymentIntent.retrieve(eq("pi_fixture"), any(RequestOptions.class)))
                    .thenReturn(authorized, authorized, captured);
            assertEquals(State.AUTHORIZED, this.service.verifyPurchase(request("pi_fixture")).state());
            assertEquals(State.PAID, this.service.capturePurchase(request("pi_fixture")).state());
            assertEquals(State.PAID, this.service.capturePurchase(request("pi_fixture")).state());
            verify(authorized, times(1)).capture(any(PaymentIntentCaptureParams.class), any(RequestOptions.class));
        }
    }

    @Test
    void rechazaUnPagoAjenoODeImporteIncompleto() {
        var captured = fixture("succeeded");
        captured.setAmountReceived(500L);
        var other = fixture("requires_capture");
        other.getMetadata().put("reservation_id", "otra-reserva");
        try (var stripe = mockStatic(PaymentIntent.class)) {
            stripe.when(() -> PaymentIntent.retrieve(eq("pi_fixture"), any(RequestOptions.class)))
                    .thenReturn(captured, other);
            assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                    () -> this.service.verifyPurchase(request("pi_fixture"))).getStatusCode());
            assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                    () -> this.service.capturePurchase(request("pi_fixture"))).getStatusCode());
        }
    }

    @Test
    void cobraCienEurosYCompruebaElImporteYLaCuentaDeLaCuota() {
        var paid = new PaymentIntent();
        paid.setId("pi_cuota");
        paid.setAmount(10_000L);
        paid.setAmountReceived(10_000L);
        paid.setStatus("succeeded");
        paid.setCurrency("eur");
        paid.setMetadata(Map.of("purpose", "rental_access", "citizen_id", "ciudadana"));

        try (var stripe = mockStatic(PaymentIntent.class)) {
            stripe.when(() -> PaymentIntent.create(any(PaymentIntentCreateParams.class), any(RequestOptions.class)))
                    .thenAnswer(call -> {
                        PaymentIntentCreateParams params = call.getArgument(0);
                        RequestOptions options = call.getArgument(1);
                        assertEquals(10_000L, params.getAmount());
                        assertEquals("eur", params.getCurrency());
                        assertEquals(paid.getMetadata(), params.getMetadata());
                        assertEquals("rental-access-ciudadana", options.getIdempotencyKey());
                        return paid;
                    });
            stripe.when(() -> PaymentIntent.retrieve(eq("pi_cuota"), any(RequestOptions.class))).thenReturn(paid);
            assertSame(paid, this.service.prepareRentalAccess("ciudadana", null));
            assertSame(paid, this.service.retrieveRentalAccess("ciudadana", "pi_cuota"));
            assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                    () -> this.service.retrieveRentalAccess("otra-ciudadana", "pi_cuota")).getStatusCode());
            paid.setAmountReceived(9500L);
            assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                    () -> this.service.retrieveRentalAccess("ciudadana", "pi_cuota")).getStatusCode());
        }
    }

    private PurchasePaymentRequest request(String intentId) {
        return new PurchasePaymentRequest(RESERVATION, 1, "empleado@example.com", "Ciudad Real", 120000, intentId);
    }

    private PaymentIntent fixture(String status) {
        var intent = new PaymentIntent();
        intent.setId("pi_fixture");
        intent.setAmount(120000L);
        intent.setStatus(status);
        intent.setCurrency("eur");
        intent.setCaptureMethod("manual");
        intent.setMetadata(new java.util.HashMap<>(Map.of("purpose", "vehicle_purchase", "reservation_id", RESERVATION,
                "quantity", "1", "customer_email", "empleado@example.com", "municipality", "Ciudad Real")));
        return intent;
    }
}
