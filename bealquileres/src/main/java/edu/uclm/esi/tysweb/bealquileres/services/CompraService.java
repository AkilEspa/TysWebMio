package edu.uclm.esi.tysweb.bealquileres.services;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.bealquileres.dao.MunicipioDao;
import edu.uclm.esi.tysweb.bealquileres.dao.ReservaCompraDao;
import edu.uclm.esi.tysweb.bealquileres.dao.VehiculoDao;
import edu.uclm.esi.tysweb.bealquileres.dto.VehiculoDto;
import edu.uclm.esi.tysweb.bealquileres.model.Municipio;
import edu.uclm.esi.tysweb.bealquileres.model.ReservaCompra;
import edu.uclm.esi.tysweb.bealquileres.model.ReservaCompra.State;
import edu.uclm.esi.tysweb.bealquileres.model.Vehiculo;
import edu.uclm.esi.tysweb.bealquileres.services.PagoCompraClient.Order;
import edu.uclm.esi.tysweb.bealquileres.services.PagoCompraClient.PaymentState;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

@Service
public class CompraService {
    public record Compra(String id, State state, int quantity, long unitPriceInCents, long amountInCents,
                          Instant expiresAt, String municipio, List<VehiculoDto> vehicles) {}
    public record PaymentForm(String clientSecret, boolean authorized) {}
    private record Checkout(State state, Instant expiresAt, Order order) {}

    private static final Logger LOGGER = LoggerFactory.getLogger(CompraService.class);
    private final ReservaCompraDao reservas;
    private final MunicipioDao municipios;
    private final VehiculoDao vehiculos;
    private final PagoCompraClient pagos;
    private final EntityManager entityManager;
    private final TransactionTemplate tx;
    private final long unitPrice;
    private final Duration duration;

    public CompraService(ReservaCompraDao reservas, MunicipioDao municipios, VehiculoDao vehiculos,
            PagoCompraClient pagos, EntityManager entityManager, PlatformTransactionManager transactionManager,
            @Value("${app.purchase.price-per-vehicle-cents}") long unitPrice,
            @Value("${app.purchase.reservation-duration}") Duration duration) {
        if (unitPrice < 50 || unitPrice > 99_999_999 || duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException("El precio y el plazo de reserva deben ser válidos.");
        }
        this.reservas = reservas;
        this.municipios = municipios;
        this.vehiculos = vehiculos;
        this.pagos = pagos;
        this.entityManager = entityManager;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.unitPrice = unitPrice;
        this.duration = duration;
    }

    public long precioUnitario() {
        return this.unitPrice;
    }

    public Compra actual(String email, String municipality) {
        return this.tx.execute(status -> {
            Municipio municipio = this.municipios.findByNameIgnoreCase(municipality);
            return municipio == null ? null : this.reservas
                    .findFirstByBuyerAndMunicipioOrderByCreatedAtDescIdDesc(normalize(email), municipio)
                    .map(this::toCompra).orElse(null);
        });
    }

    public Compra reservar(String email, String municipality, int quantity) {
        if (quantity < 1 || quantity > 100 || this.unitPrice * quantity > 99_999_999) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La cantidad supera el límite de la compra.");
        }
        this.pagos.requireConfigured();
        this.expireDue();
        return this.tx.execute(status -> this.reserveStock(normalize(email), municipality, quantity));
    }

    private Compra reserveStock(String buyer, String municipality, int quantity) {
        Municipio found = this.municipios.findByNameIgnoreCase(municipality);
        Municipio municipio = found == null ? null : this.municipios.findByNameForUpdate(found.getName());
        if (municipio == null || !municipio.hasLoadedFeatures()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Carga los puntos de interés de tu municipio antes de comprar.");
        }
        var last = this.reservas.findFirstByBuyerAndMunicipioOrderByCreatedAtDescIdDesc(buyer, municipio);
        if (last.isPresent()) {
            var previous = this.lock(last.get().getId());
            if (previous.hasExpired(Instant.now())) {
                this.release(previous, false);
            } else if (previous.getState() == State.RESERVED || previous.getState() == State.CAPTURING) {
                if (previous.getQuantity() != quantity) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Ya tienes una reserva con otra cantidad.");
                }
                return this.toCompra(previous);
            }
        }

        var stock = this.vehiculos.findStockForUpdate(PageRequest.of(0, quantity));
        if (stock.size() != quantity || stock.stream().anyMatch(vehicle ->
                vehicle.getMunicipio() != null || vehicle.getReservaCompra() != null)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No hay suficientes bicicletas libres para esa cantidad.");
        }
        Instant now = Instant.now();
        var reservation = this.reservas.save(new ReservaCompra(municipio, buyer, quantity, this.unitPrice, now, now.plus(this.duration)));
        stock.forEach(vehicle -> vehicle.setReservaCompra(reservation));
        return this.toCompra(reservation);
    }

    public PaymentForm prepararPago(String id, String email, String municipality) {
        Order order = this.tx.execute(status -> {
            var reservation = this.requireOwner(this.lock(id), email, municipality);
            this.requireReserved(reservation);
            return new Order(reservation);
        });
        var payment = this.pagos.exchange("intent", order);
        if (payment.state() == PaymentState.CANCELLED) {
            this.releaseUncaptured(id);
            throw expired();
        }
        this.tx.executeWithoutResult(status -> {
            var reservation = this.lock(id);
            this.requireReserved(reservation);
            if (reservation.getPaymentIntentId() != null && !reservation.getPaymentIntentId().equals(payment.paymentIntentId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "La reserva ya tiene otro pago.");
            }
            reservation.linkPayment(payment.paymentIntentId());
        });
        boolean authorized = payment.state() == PaymentState.AUTHORIZED || payment.state() == PaymentState.PAID;
        return new PaymentForm(payment.clientSecret(), authorized);
    }

    public Compra confirmar(String id, String email, String municipality) {
        Checkout checkout = this.tx.execute(status -> {
            var reservation = this.requireOwner(this.lock(id), email, municipality);
            if (reservation.getState() == State.RESERVED) {
                this.requireReserved(reservation);
                if (reservation.getPaymentIntentId() == null) throw notAuthorized();
            }
            if (reservation.getState() == State.EXPIRED) throw expired();
            return this.checkout(reservation);
        });

        if (checkout.state() == State.RESERVED) {
            var payment = this.pagos.exchange("verify", checkout.order());
            if (payment.state() == PaymentState.CANCELLED) {
                this.releaseUncaptured(id);
                throw expired();
            }
            if (payment.state() != PaymentState.AUTHORIZED && payment.state() != PaymentState.PAID) {
                throw notAuthorized();
            }
            checkout = this.tx.execute(status -> {
                var reservation = this.lock(id);
                if (reservation.getState() == State.RESERVED) {
                    this.requireReserved(reservation);
                    reservation.startCapture();
                }
                if (reservation.getState() == State.EXPIRED) throw expired();
                return this.checkout(reservation);
            });
        }
        if (checkout.state() == State.CAPTURING) {
            this.settle(checkout);
        }
        return this.tx.execute(status -> this.toCompra(this.lock(id)));
    }

    public void cancelar(String id, String email, String municipality) {
        this.tx.executeWithoutResult(status -> {
            var reservation = this.requireOwner(this.lock(id), email, municipality);
            if (reservation.getState() == State.EXPIRED) return;
            if (reservation.getState() != State.RESERVED) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "La compra ya se está confirmando o está completada.");
            }
            this.release(reservation, false);
        });
    }

    @Scheduled(fixedDelayString = "${app.purchase.reconciliation-delay}",
            initialDelayString = "${app.purchase.reconciliation-delay}")
    public void reconcile() {
        this.expireDue();
        for (String id : this.reservas.findPendingPaymentActions(State.CAPTURING, State.EXPIRED)) {
            try {
                Checkout checkout = this.tx.execute(status -> this.checkout(this.lock(id)));
                if (checkout.state() == State.CAPTURING) {
                    this.settle(checkout);
                } else if (checkout.state() == State.EXPIRED) {
                    this.closeExpiredPayment(checkout.order());
                }
            } catch (RuntimeException exception) {
                LOGGER.warn("Pendiente de conciliar la compra {} ({})", id, exception.getClass().getSimpleName());
            }
        }
    }

    private void settle(Checkout checkout) {
        Order order = checkout.order();
        var payment = this.pagos.exchange("capture", order);
        if (payment.state() == PaymentState.PENDING && !checkout.expiresAt().isAfter(Instant.now())) {
            payment = this.pagos.exchange("cancel", order);
        }
        if (payment.state() == PaymentState.PAID) {
            this.tx.executeWithoutResult(status -> this.assign(order.reservationId()));
        } else if (payment.state() == PaymentState.CANCELLED) {
            this.tx.executeWithoutResult(status -> {
                var reservation = this.lock(order.reservationId());
                if (reservation.getState() == State.CAPTURING) this.release(reservation, true);
            });
        }
    }

    private void assign(String id) {
        var reservation = this.lock(id);
        if (reservation.getState() != State.CAPTURING) return;
        var stock = this.vehiculos.findByReservaCompraOrderById(reservation);
        if (stock.size() != reservation.getQuantity() || stock.stream().anyMatch(vehicle -> vehicle.getMunicipio() != null)) {
            throw new IllegalStateException("La reserva no contiene todas sus bicicletas.");
        }
        for (Vehiculo vehicle : stock) {
            vehicle.setMunicipio(reservation.getMunicipio());
            vehicle.setPaymentIntentId(reservation.getPaymentIntentId());
        }
        reservation.complete();
    }

    private void expireDue() {
        for (String id : this.reservas.findExpired(State.RESERVED, Instant.now())) {
            this.tx.executeWithoutResult(status -> {
                var reservation = this.lock(id);
                if (reservation.hasExpired(Instant.now())) this.release(reservation, false);
            });
        }
    }

    private void releaseUncaptured(String id) {
        this.tx.executeWithoutResult(status -> {
            var reservation = this.lock(id);
            if (reservation.getState() == State.RESERVED) this.release(reservation, true);
        });
    }

    private void closeExpiredPayment(Order order) {
        if (this.pagos.exchange("cancel", order).state() == PaymentState.CANCELLED) {
            this.tx.executeWithoutResult(status -> this.lock(order.reservationId()).closeIntent());
        }
    }

    private void release(ReservaCompra reservation, boolean intentClosed) {
        this.vehiculos.findByReservaCompraOrderById(reservation).forEach(vehicle -> vehicle.setReservaCompra(null));
        reservation.expire();
        if (intentClosed) reservation.closeIntent();
    }

    private void requireReserved(ReservaCompra reservation) {
        if (reservation.getState() == State.EXPIRED || reservation.hasExpired(Instant.now())) throw expired();
        if (reservation.getState() != State.RESERVED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La reserva ya está en confirmación o completada.");
        }
    }

    private ReservaCompra lock(String id) {
        var reservation = this.reservas.findForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe esa reserva."));
        this.entityManager.refresh(reservation, LockModeType.PESSIMISTIC_WRITE);
        return reservation;
    }

    private ReservaCompra requireOwner(ReservaCompra reservation, String email, String municipality) {
        if (!reservation.getBuyer().equals(normalize(email)) || !reservation.getMunicipio().getName().equalsIgnoreCase(municipality)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe esa reserva.");
        }
        return reservation;
    }

    private Compra toCompra(ReservaCompra reservation) {
        State state = reservation.hasExpired(Instant.now()) ? State.EXPIRED : reservation.getState();
        var vehicles = state == State.COMPLETED ? this.vehiculos.findByReservaCompraOrderById(reservation)
                .stream().map(VehiculoDto::from).toList() : List.<VehiculoDto>of();
        return new Compra(reservation.getId(), state, reservation.getQuantity(), reservation.getUnitPriceInCents(),
                reservation.getAmountInCents(), reservation.getExpiresAt(), reservation.getMunicipio().getName(), vehicles);
    }

    private Checkout checkout(ReservaCompra reservation) {
        return new Checkout(reservation.getState(), reservation.getExpiresAt(), new Order(reservation));
    }

    private static String normalize(String email) { return email.strip().toLowerCase(Locale.ROOT); }

    private static ResponseStatusException expired() {
        return new ResponseStatusException(HttpStatus.GONE, "La reserva ya no está disponible. Realiza una nueva.");
    }

    private static ResponseStatusException notAuthorized() {
        return new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED, "Stripe todavía no ha autorizado el importe de la reserva.");
    }
}
