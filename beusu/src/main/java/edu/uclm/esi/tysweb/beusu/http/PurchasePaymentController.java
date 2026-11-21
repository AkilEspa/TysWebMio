package edu.uclm.esi.tysweb.beusu.http;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.beusu.dto.PurchasePaymentRequest;
import edu.uclm.esi.tysweb.beusu.dto.PurchasePaymentResponse;
import edu.uclm.esi.tysweb.beusu.service.PaymentService;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/payments/purchases")
public class PurchasePaymentController {
    public enum Operation { intent, verify, capture, cancel }

    private final PaymentService payments;
    private final byte[] serviceKey;

    public PurchasePaymentController(PaymentService payments, @Value("${app.purchase.service-key}") String serviceKey) {
        this.payments = payments;
        this.serviceKey = serviceKey.strip().getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping("/{operation}")
    public PurchasePaymentResponse operate(@PathVariable Operation operation,
            @RequestHeader(name = "X-Purchase-Service-Key", required = false) String credential,
            @Valid @RequestBody PurchasePaymentRequest purchase) {
        if (this.serviceKey.length == 0) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "El servicio de compras no está configurado.");
        }
        if (credential == null || !MessageDigest.isEqual(this.serviceKey, credential.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "La operación requiere autorización entre servicios.");
        }
        return switch (operation) {
            case intent -> this.payments.preparePurchase(purchase);
            case verify -> this.payments.verifyPurchase(purchase);
            case capture -> this.payments.capturePurchase(purchase);
            case cancel -> this.payments.cancelPurchase(purchase);
        };
    }
}
