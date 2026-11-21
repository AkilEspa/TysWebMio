package edu.uclm.esi.tysweb.bealquileres.services;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

import edu.uclm.esi.tysweb.bealquileres.dao.MunicipioDao;
import edu.uclm.esi.tysweb.bealquileres.dao.ReservaCompraDao;
import edu.uclm.esi.tysweb.bealquileres.dao.VehiculoDao;
import edu.uclm.esi.tysweb.bealquileres.dto.VehiculoDto;
import edu.uclm.esi.tysweb.bealquileres.model.Municipio;
import edu.uclm.esi.tysweb.bealquileres.model.ReservaCompra.State;
import edu.uclm.esi.tysweb.bealquileres.model.Vehiculo;
import edu.uclm.esi.tysweb.bealquileres.services.PagoCompraClient.Order;
import edu.uclm.esi.tysweb.bealquileres.services.PagoCompraClient.Payment;
import edu.uclm.esi.tysweb.bealquileres.services.PagoCompraClient.PaymentState;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:purchase-tests;MODE=MySQL",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.sql.init.mode=never",
        "spring.datasource.hikari.maximum-pool-size=5",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.purchase.reconciliation-delay=1h",
        "app.purchase.price-per-vehicle-cents=120000"
})
class CompraServiceTests {
    private static final String BUYER = "empleado@example.com";
    private static final String MUNICIPALITY = "Ciudad Real";

    @Autowired CompraService service;
    @Autowired MunicipioDao municipios;
    @Autowired VehiculoDao vehiculos;
    @Autowired ReservaCompraDao reservas;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean PagoCompraClient pagos;

    @BeforeEach
    void inventory() {
        this.vehiculos.deleteAll();
        this.reservas.deleteAll();
        this.municipios.deleteAll();
        this.municipio(MUNICIPALITY, true);
        this.municipio("Daimiel", true);
    }

    @Test
    void reservaAntesDePagarYRecuperaUnaCapturaInterrumpida() {
        var stock = this.vehiculos.saveAll(Arrays.asList(new Vehiculo(), new Vehiculo()));
        var reservation = this.service.reservar(BUYER, MUNICIPALITY, 2);
        assertEquals(State.RESERVED, reservation.state());
        assertEquals(240000, reservation.amountInCents());
        assertEquals(reservation.id(), this.service.reservar(BUYER, MUNICIPALITY, 2).id());
        assertTrue(this.vehiculos.findAll().stream().allMatch(v -> v.getMunicipio() == null));
        assertStatus(HttpStatus.PAYMENT_REQUIRED, () -> this.service.confirmar(reservation.id(), BUYER, MUNICIPALITY));
        assertStatus(HttpStatus.NOT_FOUND, () -> this.service.prepararPago(reservation.id(), "otro@example.com", MUNICIPALITY));

        when(this.pagos.exchange(eq("intent"), any(Order.class))).thenAnswer(call -> {
            Order request = call.getArgument(1);
            assertEquals(reservation.id(), request.reservationId());
            assertEquals(BUYER, request.customerEmail());
            assertEquals(MUNICIPALITY, request.municipality());
            assertEquals(240000, request.amountInCents());
            assertNull(request.paymentIntentId());
            return new Payment("pi_compra", "pi_compra_secret", PaymentState.PENDING);
        });
        assertFalse(this.service.prepararPago(reservation.id(), BUYER, MUNICIPALITY).authorized());
        when(this.pagos.exchange(eq("verify"), any(Order.class)))
                .thenReturn(new Payment("pi_compra", null, PaymentState.PENDING),
                            new Payment("pi_compra", null, PaymentState.AUTHORIZED));
        assertStatus(HttpStatus.PAYMENT_REQUIRED, () -> this.service.confirmar(reservation.id(), BUYER, MUNICIPALITY));
        verify(this.pagos, never()).exchange(eq("capture"), any());

        when(this.pagos.exchange(eq("capture"), any(Order.class)))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE))
                .thenReturn(new Payment("pi_compra", null, PaymentState.PAID));
        assertStatus(HttpStatus.SERVICE_UNAVAILABLE, () -> this.service.confirmar(reservation.id(), BUYER, MUNICIPALITY));
        assertEquals(State.CAPTURING, this.service.actual(BUYER, MUNICIPALITY).state());
        assertStatus(HttpStatus.CONFLICT, () -> this.service.reservar("otro@example.com", "Daimiel", 1));
        this.service.reconcile();

        var completed = this.service.confirmar(reservation.id(), BUYER, MUNICIPALITY);
        assertEquals(State.COMPLETED, completed.state());
        assertEquals(stock.stream().map(Vehiculo::getId).toList(),
                completed.vehicles().stream().map(VehiculoDto::id).toList());
        verify(this.pagos, times(2)).exchange(eq("capture"), any());
    }

    @Test
    void caducaLaReservaYLiberaSuInventario() {
        var vehicle = this.vehiculos.save(new Vehiculo());
        var first = this.service.reservar(BUYER, MUNICIPALITY, 1);
        when(this.pagos.exchange(eq("intent"), any(Order.class)))
                .thenReturn(new Payment("pi_expira", "pi_expira_secret", PaymentState.PENDING));
        this.service.prepararPago(first.id(), BUYER, MUNICIPALITY);
        this.jdbc.update("update reserva_compra set expires_at = ? where id = ?",
                Timestamp.from(Instant.now().minusSeconds(60)), first.id());

        assertStatus(HttpStatus.GONE, () -> this.service.confirmar(first.id(), BUYER, MUNICIPALITY));
        var other = this.service.reservar("otro@example.com", "Daimiel", 1);
        assertEquals(other.id(), this.vehiculos.findById(vehicle.getId()).orElseThrow().getReservaCompra().getId());
        when(this.pagos.exchange(eq("cancel"), any(Order.class)))
                .thenReturn(new Payment("pi_expira", null, PaymentState.CANCELLED));
        this.service.reconcile();
        assertEquals(State.EXPIRED, this.service.actual(BUYER, MUNICIPALITY).state());
        verify(this.pagos, never()).exchange(eq("capture"), any());
        verify(this.pagos).exchange(eq("cancel"), argThat(order -> first.id().equals(order.reservationId())));
    }

    @Test
    void soloUnaReservaSimultaneaConsigueLaUltimaBicicleta() throws Exception {
        this.vehiculos.save(new Vehiculo());
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> this.race(start, BUYER, MUNICIPALITY));
            var second = executor.submit(() -> this.race(start, "otro@example.com", "Daimiel"));
            start.countDown();
            var results = java.util.List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
            assertTrue(results.contains(HttpStatus.CREATED) && results.contains(HttpStatus.CONFLICT));
            assertEquals(1, this.reservas.count());
        }
    }

    @Test
    void exigeMunicipioCargadoYReservaLaCantidadCompleta() {
        this.municipio("Valdepeñas", false);
        this.vehiculos.save(new Vehiculo());
        assertStatus(HttpStatus.CONFLICT, () -> this.service.reservar(BUYER, "Valdepeñas", 1));
        assertStatus(HttpStatus.CONFLICT, () -> this.service.reservar(BUYER, MUNICIPALITY, 2));
        assertEquals(0, this.reservas.count());
    }

    private HttpStatus race(CountDownLatch start, String buyer, String municipality) throws InterruptedException {
        start.await();
        try {
            this.service.reservar(buyer, municipality, 1);
            return HttpStatus.CREATED;
        } catch (ResponseStatusException exception) {
            return HttpStatus.valueOf(exception.getStatusCode().value());
        }
    }

    private void municipio(String name, boolean loaded) {
        var city = new Municipio();
        city.setName(name);
        if (loaded) city.markFeaturesLoaded(Instant.now());
        this.municipios.save(city);
    }

    private void assertStatus(HttpStatus status, Runnable operation) {
        assertEquals(status, assertThrows(ResponseStatusException.class, operation::run).getStatusCode());
    }
}
