package edu.uclm.esi.tysweb.bealquileres.http;

import java.math.BigDecimal;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import edu.uclm.esi.tysweb.bealquileres.services.CompraService;
import edu.uclm.esi.tysweb.bealquileres.services.CompraService.Compra;
import edu.uclm.esi.tysweb.bealquileres.services.CompraService.PaymentForm;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

@RestController
@RequestMapping("/api/vehiculos")
public class CompraController {
    public record Price(long unitPriceInCents) {}
    public record ReserveRequest(
            @NotNull @DecimalMin("1") @DecimalMax("100") @Digits(integer = 3, fraction = 0) BigDecimal quantity) {}

    private final CompraService compras;

    public CompraController(CompraService compras) {
        this.compras = compras;
    }

    @GetMapping("/precio")
    public Price precio() {
        return new Price(this.compras.precioUnitario());
    }

    @GetMapping("/reservas/actual")
    public ResponseEntity<Compra> actual(
            @RequestAttribute("authenticatedUserEmail") String buyer,
            @RequestAttribute("authenticatedMunicipality") String municipality) {
        return ResponseEntity.ok(this.compras.actual(buyer, municipality));
    }

    @PostMapping("/reservas")
    @ResponseStatus(HttpStatus.CREATED)
    public Compra reservar(@Valid @RequestBody ReserveRequest request,
            @RequestAttribute("authenticatedUserEmail") String buyer,
            @RequestAttribute("authenticatedMunicipality") String municipality) {
        return this.compras.reservar(buyer, municipality, request.quantity().intValueExact());
    }

    @PostMapping("/reservas/{id}/pago")
    public PaymentForm iniciarPago(@PathVariable String id,
            @RequestAttribute("authenticatedUserEmail") String buyer,
            @RequestAttribute("authenticatedMunicipality") String municipality) {
        return this.compras.prepararPago(id, buyer, municipality);
    }

    @PostMapping("/reservas/{id}/confirmar")
    public Compra confirmar(@PathVariable String id,
            @RequestAttribute("authenticatedUserEmail") String buyer,
            @RequestAttribute("authenticatedMunicipality") String municipality) {
        return this.compras.confirmar(id, buyer, municipality);
    }

    @PostMapping("/reservas/{id}/cancelar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancelar(@PathVariable String id,
            @RequestAttribute("authenticatedUserEmail") String buyer,
            @RequestAttribute("authenticatedMunicipality") String municipality) {
        this.compras.cancelar(id, buyer, municipality);
    }
}
