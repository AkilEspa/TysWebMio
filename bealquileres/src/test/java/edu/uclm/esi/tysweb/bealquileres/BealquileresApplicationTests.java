package edu.uclm.esi.tysweb.bealquileres;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.server.ResponseStatusException;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import edu.uclm.esi.tysweb.bealquileres.dao.FeatureDao;
import edu.uclm.esi.tysweb.bealquileres.dao.AlquilerDao;
import edu.uclm.esi.tysweb.bealquileres.dao.MunicipioDao;
import edu.uclm.esi.tysweb.bealquileres.dao.VehiculoDao;
import edu.uclm.esi.tysweb.bealquileres.model.Alquiler;
import edu.uclm.esi.tysweb.bealquileres.model.Feature;
import edu.uclm.esi.tysweb.bealquileres.model.Municipio;
import edu.uclm.esi.tysweb.bealquileres.model.Vehiculo;
import edu.uclm.esi.tysweb.bealquileres.services.VehiculoService;
import edu.uclm.esi.tysweb.bealquileres.http.AlquilerController.CrearAlquilerRequest;
import edu.uclm.esi.tysweb.bealquileres.http.LogInterceptor;
import edu.uclm.esi.tysweb.bealquileres.services.AlquilerService;
import edu.uclm.esi.tysweb.bealquileres.services.SimuladorClient;
import edu.uclm.esi.tysweb.bealquileres.ws.WS;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
	"spring.datasource.url=jdbc:h2:mem:bealquileres-context;MODE=MySQL",
	"spring.datasource.username=sa",
	"spring.datasource.password=",
	"spring.sql.init.mode=never",
	"app.rental.simulation-retry=1h",
	"app.map.refresh-delay=1h",
	"app.simulador.service-key=simulacion-prueba",
	"spring.datasource.hikari.maximum-pool-size=5",
	"spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureMockMvc
class BealquileresApplicationTests {

	private static final RestClient.Builder USERS = new ExternalHttpConfiguration()
			.usersClient("http://beusu", Duration.ofSeconds(1), Duration.ofSeconds(1)).mutate();
	private static final MockRestServiceServer USERS_SERVER = MockRestServiceServer.bindTo(USERS).build();
	private static final Queue<IdeePage> IDEE = new ArrayDeque<>();

	private record IdeePage(String municipality, int offset, String body) {}

	@TestBean
	private RestClient usersClient;

	@TestBean
	private ClientHttpRequestFactory ideeRequestFactory;

	@TestBean
	private ClientHttpRequestFactory externalRequestFactory;

	static RestClient usersClient() {
		return USERS.build();
	}

	static ClientHttpRequestFactory ideeRequestFactory() {
		return (uri, method) -> {
			IdeePage page = IDEE.remove();
			assertEquals("/collections/address/items", uri.getPath());
			assertTrue(uri.getQuery().contains("component_AdminUnitName_4=" + page.municipality()));
			assertTrue(uri.getQuery().contains("offset=" + page.offset()));
			assertFalse(uri.getQuery().contains("component_AddressAreaName"));
			var response = new MockClientHttpResponse(page.body().getBytes(StandardCharsets.UTF_8), HttpStatus.OK);
			response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
			var request = new MockClientHttpRequest(method, uri);
			request.setResponse(response);
			return request;
		};
	}

	static ClientHttpRequestFactory externalRequestFactory() {
		return (uri, method) -> {
			assertEquals("www.cartociudad.es", uri.getHost());
			assertEquals("/services/api/route", uri.getPath());
			assertTrue(uri.getQuery().contains("orig=39.0,-4.0"));
			assertTrue(uri.getQuery().contains("dest=39.001,-4.002"));
			assertTrue(uri.getQuery().contains("vehicle=WALK"));
			var response = new MockClientHttpResponse("""
				{"found":"true","distance":"240.5","geom":"_e`mF~flWwBfEoAfE","time":"28860"}
				""".getBytes(StandardCharsets.UTF_8), HttpStatus.OK);
			response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
			var request = new MockClientHttpRequest(method, uri);
			request.setResponse(response);
			return request;
		};
	}

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private MunicipioDao municipioDao;

	@Autowired
	private FeatureDao featureDao;

	@Autowired
	private VehiculoDao vehiculoDao;

	@Autowired
	private AlquilerDao alquilerDao;

	@Autowired
	private VehiculoService vehiculos;

	@Autowired
	private AlquilerService alquileres;

	@MockitoBean
	private SimuladorClient simulator;

	@LocalServerPort
	private int port;

	@Autowired
	private WS socketHandler;

	@Autowired
	private ObjectMapper json;

	@Test
	void actualizaElMapaDelMunicipioYCierraLaDevolucionUnaSolaVez() throws Exception {
		var town = this.saveMunicipality("Flota WebSocket", true);
		var otherTown = this.saveMunicipality("Otra flota WebSocket", true);
		var origin = this.fleetStation(town, "Origen", 2, 38.61, -3.62);
		var destination = this.fleetStation(town, "Destino", 1, 38.62, -3.62);
		var otherStation = this.fleetStation(otherTown, "Otra estación", 1, 38.63, -3.62);
		this.stationedBike(otherTown, otherStation, 100);
		var bike = this.stationedBike(town, origin, 100);
		var municipalBike = this.assignedBike(town);
		var rental = this.alquileres.crearAlquiler("mapa@example.com", true, this.rentalRequest(bike, origin));
		assertEquals(1, this.alquilerDao.countByEstacionDestinoAndHoraFinIsNull(destination));
		assertEquals(HttpStatus.CONFLICT, org.junit.jupiter.api.Assertions.assertThrows(ResponseStatusException.class,
				() -> this.vehiculos.ubicarVehiculos(town.getName(), destination.getId(), List.of(municipalBike.getId())))
				.getStatusCode());

		var messages = new LinkedBlockingQueue<String>();
		this.expectSession("""
				{"nombre":"Ana","email":"mapa-ayto@example.com","municipio":"Flota WebSocket","role":"MUNICIPAL"}
				""");
		try (var client = HttpClient.newHttpClient()) {
			var socket = client.newWebSocketBuilder()
					.header("Origin", "http://localhost:4200")
					.header("X-Session-Token", "sesion-de-prueba")
					.buildAsync(URI.create("ws://localhost:" + this.port + "/ws"), new WebSocket.Listener() {
						private final StringBuilder message = new StringBuilder();

						@Override
						public java.util.concurrent.CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
							this.message.append(data);
							if (last) {
								messages.add(this.message.toString());
								this.message.setLength(0);
							}
							webSocket.request(1);
							return null;
						}
					}).get(10, TimeUnit.SECONDS);
			try {
				var snapshot = this.json.readTree(messages.poll(10, TimeUnit.SECONDS)).path("datos");
				assertEquals(town.getName(), snapshot.path("municipio").asString());
				assertEquals(2, snapshot.path("bicicletas").size());
				assertEquals("EN_VIAJE", snapshot.path("bicicletas").get(0).path("estado").asString());

				var path = "/internal/simulacion/alquileres/" + rental.id();
				String progress = this.position(bike, destination, 5000, 38.615);
				this.mvc.perform(put(path + "/progreso").contentType(MediaType.APPLICATION_JSON).content(progress))
						.andExpect(status().isForbidden());
				for (int i = 0; i < 2; i++) {
					this.notifySimulator(path + "/progreso", progress).andExpect(status().isNoContent());
				}
				this.socketHandler.actualizarMapas();
				var moving = this.json.readTree(messages.poll(10, TimeUnit.SECONDS)).path("datos").path("bicicletas").get(0);
				assertEquals(38.615, moving.path("latitud").asDouble());
				assertEquals(90, moving.path("bateria").asDouble());
				assertEquals(5000, moving.path("metros").asDouble());

				String arrival = this.position(bike, destination, 10000, 38.62);
				this.notifySimulator(path + "/llegada", arrival).andExpect(status().isNoContent());
				var end = this.alquilerDao.findById(rental.id()).orElseThrow().getHoraFin();
				this.notifySimulator(path + "/llegada", arrival).andExpect(status().isNoContent());
				this.notifySimulator(path + "/progreso", progress).andExpect(status().isNoContent());
				assertEquals(end, this.alquilerDao.findById(rental.id()).orElseThrow().getHoraFin());
				assertEquals(0, this.alquilerDao.countByEstacionDestinoAndHoraFinIsNull(destination));
				assertEquals(1, this.vehiculoDao.countByEstacion(destination));
				var parked = this.vehiculoDao.findById(bike.getId()).orElseThrow();
				assertEquals(10000, parked.getDistanciaTotal());
				assertEquals(80, parked.bateriaEn(end), 0.0001);
				assertEquals(92.5, parked.bateriaEn(end.plusMinutes(30)), 0.0001);
				assertEquals(100, parked.bateriaEn(end.plusHours(4)), 0.0001);

				this.socketHandler.actualizarMapas();
				var returned = this.json.readTree(messages.poll(10, TimeUnit.SECONDS)).path("datos").path("bicicletas").get(0);
				assertEquals("ESTACIONADA", returned.path("estado").asString());
				assertEquals("Destino", returned.path("estacion").asString());
				assertEquals("ENDED", this.alquileres.getAlquileresUsuario("mapa@example.com").getFirst().state());
				this.alquileres.crearAlquiler("mapa@example.com", true, this.rentalRequest(bike, destination));
				this.notifySimulator(path + "/llegada", arrival).andExpect(status().isNoContent());
				assertEquals(0, this.vehiculoDao.countByEstacion(destination));
			} finally {
				socket.abort();
			}
		}
		USERS_SERVER.verify();
	}

	private String position(Vehiculo bike, Feature station, int metres, double latitude) throws Exception {
		return this.json.writeValueAsString(new edu.uclm.esi.tysweb.bealquileres.http.SimulacionController.Posicion(
				bike.getId(), station.getId(), (double) metres, latitude, station.getLongitude(), 15.0, "Calle Mayor"));
	}

	private ResultActions notifySimulator(String path, String payload) throws Exception {
		return this.mvc.perform(put(path).header("X-Simulation-Service-Key", "simulacion-prueba")
				.contentType(MediaType.APPLICATION_JSON).content(payload));
	}

	@Test
	void consultaLaRutaAPieEnCartoCiudadParaLaEstacionSeleccionada() throws Exception {
		var town = this.saveMunicipality("Municipio de ruta a pie", true);
		var station = this.fleetStation(town, "Estación", 3, 39.001, -4.002);
		this.expectSession("""
			{"nombre":"Ana","email":"ana-ruta@example.com","role":"CITIZEN"}
			""");
		this.mvc.perform(get("/api/alquileres/ruta-a-pie").header("X-Session-Token", "sesion-de-prueba")
				.param("latitud", "39").param("longitud", "-4").param("estacionId", station.getId()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.distanciaMetros").value(240.5))
				.andExpect(jsonPath("$.trazado").value("_e`mF~flWwBfEoAfE"));
		USERS_SERVER.verify();
	}

	@Test
	void consultaLaEstacionCercanaYExigeLaCuotaDeLaSesion() throws Exception {
		var town = this.saveMunicipality("Municipio de prueba de alquiler", true);
		var origin = this.fleetStation(town, "Origen", 3, 38.762, -3.384);
		var destination = this.fleetStation(town, "Destino", 3, 38.765, -3.384);
		var emptyStation = this.fleetStation(town, "Sin bicicletas", 3, 38.7589, -3.384);
		var selected = this.stationedBike(town, origin, 53);
		var inactive = this.stationedBike(town, origin, 0);
		inactive.setActivo(false);
		this.vehiculoDao.save(inactive);
		this.stationedBike(town, destination, 60);

		this.expectSession("""
			{"nombre":"Ana","email":"ana-alquiler@example.com","role":"CITIZEN"}
			""");
		this.mvc.perform(get("/api/alquileres/disponibles").header("X-Session-Token", "sesion-de-prueba")
				.param("latitud", "38.762").param("longitud", "-3.384"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estacion.id").value(origin.getId()))
				.andExpect(jsonPath("$.estacion.distanciaMetros").value(0.0))
				.andExpect(jsonPath("$.estacion.latitud").value(38.762))
				.andExpect(jsonPath("$.estacion.longitud").value(-3.384))
				.andExpect(jsonPath("$.bicicletas.length()").value(1))
				.andExpect(jsonPath("$.bicicletas[0].id").value(selected.getId()))
				.andExpect(jsonPath("$.bicicletas[0].bateria").value(53));

		this.expectSession("""
			{"nombre":"Ana","email":"ana-alquiler@example.com","role":"CITIZEN"}
			""");
		this.mvc.perform(get("/api/alquileres/disponibles").header("X-Session-Token", "sesion-de-prueba")
				.param("latitud", "38.7596").param("longitud", "-3.384"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.estacion.id").value(emptyStation.getId()))
				.andExpect(jsonPath("$.bicicletas.length()").value(0));

		this.expectSession("""
			{"nombre":"Ana","email":"ana-alquiler@example.com","role":"CITIZEN"}
			""");
		this.mvc.perform(get("/api/alquileres/disponibles").header("X-Session-Token", "sesion-de-prueba"))
				.andExpect(status().isBadRequest());

		String body = """
			{"requestId":"%s","vehicleId":%d,"estacionId":"%s","latitud":38.762,"longitud":-3.384}
			""".formatted(UUID.randomUUID(), selected.getId(), origin.getId());
		this.expectSession("""
			{"nombre":"Ana","email":"ana-alquiler@example.com","role":"CITIZEN","rentalAccessPaid":false}
			""");
		this.mvc.perform(post("/api/alquileres").header("X-Session-Token", "sesion-de-prueba")
				.contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isPaymentRequired());
		assertEquals(2, this.vehiculoDao.countByEstacion(origin));

		this.expectSession("""
			{"nombre":"Ana","email":"ana-alquiler@example.com","role":"CITIZEN","rentalAccessPaid":true}
			""");
		this.mvc.perform(post("/api/alquileres").header("X-Session-Token", "sesion-de-prueba")
				.contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.state").value("IN_PROGRESS"))
				.andExpect(jsonPath("$.destino").value("Destino"));
		verify(this.simulator).startRental(any(), argThat(plan -> plan.waypointStationId().equals(emptyStation.getId())
				&& plan.destinationStationId().equals(destination.getId())));
		assertEquals(1, this.vehiculoDao.countByEstacion(origin));
		USERS_SERVER.verify();
	}

	@Test
	void unaBicicletaYUnaCuentaSoloPuedenTenerUnAlquilerAbierto() throws Exception {
		var town = this.saveMunicipality("Manzanares", true);
		var station = this.fleetStation(town, "Centro", 2, 38.890, -3.711);
		var bike = this.stationedBike(town, station, 80);
		var first = this.rentalRequest(bike, station);
		var second = this.rentalRequest(bike, station);
		this.checkConcurrentRentals("first-bike@example.com", first, "second-bike@example.com", second);
		assertEquals(0, this.vehiculoDao.countByEstacion(station));
		assertEquals(1L, this.alquileres.getAlquileresUsuario("first-bike@example.com").size()
				+ this.alquileres.getAlquileresUsuario("second-bike@example.com").size());

		var otherStation = this.fleetStation(town, "Norte", 2, 38.900, -3.711);
		var a = this.stationedBike(town, station, 80);
		var b = this.stationedBike(town, otherStation, 80);
		this.checkConcurrentRentals("single-citizen@example.com", this.rentalRequest(a, station),
				"SINGLE-CITIZEN@example.com", this.rentalRequest(b, otherStation));
		assertEquals(1, this.alquileres.getAlquileresUsuario("single-citizen@example.com").size());
		assertEquals(1, this.vehiculoDao.countByEstacion(station) + this.vehiculoDao.countByEstacion(otherStation));
	}

	@Test
	void conservaLaReservaSiFallaElSimuladorYRepiteLaMismaSolicitud() {
		var town = this.saveMunicipality("Moral de Calatrava", true);
		var station = this.fleetStation(town, "Centro", 1, 39.070, -3.613);
		var destination = this.fleetStation(town, "Destino", 2, 39.071, -3.613);
		var waypoint = this.fleetStation(town, "Intermedia", 2, 39.073, -3.613);
		var bike = this.stationedBike(town, station, 70);
		var request = this.rentalRequest(bike, station);
		doThrow(new ResourceAccessException("Servicio no disponible")).doNothing()
				.when(this.simulator).startRental(any(), any());

		var rental = this.alquileres.crearAlquiler("retry@example.com", true, request);
		assertEquals("START_PENDING", rental.state());
		assertNull(rental.horaFin());
		assertFalse(this.alquileres.disponibilidad(station.getLatitude(), station.getLongitude()).bicicletas().stream()
				.anyMatch(available -> available.id().equals(bike.getId())));

		this.alquileres.reintentarSimulaciones();
		var repeated = this.alquileres.crearAlquiler("retry@example.com", true, request);
		assertEquals(rental.id(), repeated.id());
		assertEquals("IN_PROGRESS", repeated.state());
		assertEquals(1, this.alquileres.getAlquileresUsuario("retry@example.com").size());
		verify(this.simulator, times(2))
				.startRental(eq(rental.id()), argThat(plan ->
						plan.vehicleId().equals(bike.getId()) && plan.originStationId().equals(station.getId())
						&& plan.destinationStationId().equals(destination.getId())
						&& plan.waypointStationId().equals(waypoint.getId()) && plan.metres() == 0));

		var returned = this.alquilerDao.findById(rental.id()).orElseThrow();
		returned.registrarDevolucion(LocalDateTime.now());
		this.alquilerDao.save(returned);
		assertEquals("ENDED", this.alquileres.getAlquileresUsuario("retry@example.com").getFirst().state());
		assertEquals("IN_PROGRESS", this.alquileres.crearAlquiler("retry@example.com", true,
				this.rentalRequest(this.stationedBike(town, station, 60), station)).state());
	}

	private Vehiculo stationedBike(Municipio town, Feature station, double battery) {
		var bike = new Vehiculo();
		bike.setMunicipio(town);
		bike.setBateria(battery);
		bike.ubicarEn(station);
		return this.vehiculoDao.save(bike);
	}

	private CrearAlquilerRequest rentalRequest(Vehiculo bike, Feature station) {
		return new CrearAlquilerRequest(UUID.randomUUID(), bike.getId(), station.getId(),
				station.getLatitude(), station.getLongitude());
	}

	private void checkConcurrentRentals(String firstEmail, CrearAlquilerRequest first, String secondEmail,
			CrearAlquilerRequest second) throws Exception {
		var start = new CountDownLatch(1);
		try (var executor = Executors.newFixedThreadPool(2)) {
			var a = executor.submit(() -> this.rentConcurrently(start, firstEmail, first));
			var b = executor.submit(() -> this.rentConcurrently(start, secondEmail, second));
			start.countDown();
			var results = List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
			assertTrue(results.contains(HttpStatus.CREATED) && results.contains(HttpStatus.CONFLICT), results.toString());
		}
	}

	private HttpStatus rentConcurrently(CountDownLatch start, String email, CrearAlquilerRequest request)
			throws InterruptedException {
		start.await();
		try {
			this.alquileres.crearAlquiler(email, true, request);
			return HttpStatus.CREATED;
		} catch (ResponseStatusException exception) {
			return HttpStatus.valueOf(exception.getStatusCode().value());
		}
	}

	@Test
	void ubicaYTrasladaUnicamenteLaFlotaMunicipalSinSuperarElAforo() throws Exception {
		String name = "Miguelturra";
		Municipio own = this.saveMunicipality(name, true);
		Municipio other = this.saveMunicipality("Poblete", true);
		Feature origin = this.fleetStation(own, "Origen", 2, 38.961, -3.889);
		Feature destination = this.fleetStation(own, "Destino", 1, 38.962, -3.891);
		Feature foreignStation = this.fleetStation(other, "Otra estación", 3, 38.939, -3.983);
		Feature address = this.saveFeature(own, "solo-direccion", null, true);
		Vehiculo first = this.assignedBike(own);
		Vehiculo second = this.assignedBike(own);
		Vehiculo foreign = this.assignedBike(other);
		this.vehiculoDao.save(new Vehiculo());

		this.municipalRequest(name, get("/api/vehiculos/flota"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
		this.municipalRequest(name, this.placement(origin, first, foreign)).andExpect(status().isNotFound());
		this.municipalRequest(name, this.placement(foreignStation, first)).andExpect(status().isNotFound());
		this.municipalRequest(name, this.placement(address, first)).andExpect(status().isNotFound());
		this.municipalRequest(name, this.placement(origin, first, first)).andExpect(status().isBadRequest());
		assertNull(this.vehiculoDao.findById(first.getId()).orElseThrow().getEstacion());

		var group = this.placement(origin, first, second);
		this.municipalRequest(name, group).andExpect(status().isOk())
				.andExpect(jsonPath("$[0].estacionId").value(origin.getId()))
				.andExpect(jsonPath("$[0].latitudActual").value(38.961))
				.andExpect(jsonPath("$[0].longitudActual").value(-3.889));
		this.municipalRequest(name, this.placement(origin, first, second)).andExpect(status().isOk());
		this.municipalRequest(name, this.placement(destination, first, second)).andExpect(status().isConflict());
		assertEquals(2, this.vehiculoDao.countByEstacion(origin));
		assertEquals(0, this.vehiculoDao.countByEstacion(destination));

		this.municipalRequest(name, this.placement(destination, first)).andExpect(status().isOk());
		this.municipalRequest(name, get("/api/municipios/estaciones"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].id").value(destination.getId()))
				.andExpect(jsonPath("$[0].ocupadas").value(1))
				.andExpect(jsonPath("$[1].ocupadas").value(1));
		USERS_SERVER.verify();
	}

	@Test
	void guardaElEstadoSinCambiarLaUbicacionNiPermitirGestionAjena() throws Exception {
		String name = "Almagro";
		Municipio municipio = this.saveMunicipality(name, true);
		Municipio otro = this.saveMunicipality("Bolaños de Calatrava", true);
		Feature station = this.fleetStation(municipio, "Estación principal", 2, 38.889, -3.713);
		Vehiculo stored = this.assignedBike(municipio);
		Vehiculo unplaced = this.assignedBike(municipio);
		this.vehiculos.ubicarVehiculos(name, station.getId(), List.of(stored.getId()));

		this.municipalRequest(otro.getName(), put("/api/vehiculos/{id}/estado", stored.getId())
				.contentType(MediaType.APPLICATION_JSON).content("{\"activo\":false}"))
				.andExpect(status().isNotFound());
		String payload = "{\"activo\":false,\"observacion\":\"  Pinchada  \"}";
		this.municipalRequest(name, put("/api/vehiculos/{id}/estado", stored.getId())
				.contentType(MediaType.APPLICATION_JSON).content(payload))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.activo").value(false))
				.andExpect(jsonPath("$.observacion").value("Pinchada"))
				.andExpect(jsonPath("$.estacionId").value(station.getId()));
		String body = this.jdbc.queryForObject(
				"SELECT body FROM registro_operaciones WHERE recurso = ? ORDER BY id DESC LIMIT 1",
				String.class, "/api/vehiculos/{id}/estado");
		assertEquals(this.json.readTree(payload), this.json.readTree(body));
		assertEquals(1, this.vehiculoDao.countByEstacion(station));
		assertFalse(this.vehiculoDao.findVehiculosAlquilables(LocalDateTime.now()).stream()
				.anyMatch(vehicle -> List.of(stored.getId(), unplaced.getId()).contains(vehicle.getId())));

		this.municipalRequest(name, put("/api/vehiculos/{id}/estado", stored.getId())
				.contentType(MediaType.APPLICATION_JSON).content("{\"activo\":true,\"observacion\":\" \"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(true));
		assertNull(this.vehiculoDao.findById(stored.getId()).orElseThrow().getObservacion());
		assertTrue(this.vehiculoDao.findVehiculosAlquilables(LocalDateTime.now()).stream()
				.anyMatch(vehicle -> vehicle.getId().equals(stored.getId())));

		this.alquilerDao.save(new Alquiler(stored, "ciudadana@example.com", "pi-fase5-en-curso", 1, 500L, LocalDateTime.now()));
		this.municipalRequest(name, this.placement(station, stored)).andExpect(status().isConflict());
		USERS_SERVER.verify();
	}

	@Test
	void dosPeticionesSimultaneasNoPuedenOcuparLaUltimaPlaza() throws Exception {
		String name = "Malagón";
		Municipio municipio = this.saveMunicipality(name, true);
		Feature station = this.fleetStation(municipio, "Última plaza", 1, 39.165, -3.854);
		Vehiculo first = this.assignedBike(municipio);
		Vehiculo second = this.assignedBike(municipio);
		var start = new CountDownLatch(1);
		try (var executor = Executors.newFixedThreadPool(2)) {
			var a = executor.submit(() -> this.ubicacionSimultanea(start, name, station.getId(), first.getId()));
			var b = executor.submit(() -> this.ubicacionSimultanea(start, name, station.getId(), second.getId()));
			start.countDown();
			var results = List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
			assertTrue(results.contains(HttpStatus.OK) && results.contains(HttpStatus.CONFLICT), results.toString());
		}
		assertEquals(1, this.vehiculoDao.countByEstacion(station));
	}

	private HttpStatus ubicacionSimultanea(CountDownLatch start, String municipio, String stationId, Long vehicleId)
			throws InterruptedException {
		start.await();
		try {
			this.vehiculos.ubicarVehiculos(municipio, stationId, List.of(vehicleId));
			return HttpStatus.OK;
		} catch (ResponseStatusException exception) {
			return HttpStatus.valueOf(exception.getStatusCode().value());
		}
	}

	private Vehiculo assignedBike(Municipio municipio) {
		Vehiculo vehicle = new Vehiculo();
		vehicle.setMunicipio(municipio);
		return this.vehiculoDao.save(vehicle);
	}

	private Feature fleetStation(Municipio municipio, String name, int capacity, double latitude, double longitude) {
		Feature feature = new Feature();
		feature.setMunicipio(municipio);
		feature.setName(name);
		feature.setCapacidad(capacity);
		feature.setLatitude(latitude);
		feature.setLongitude(longitude);
		feature.markIdeeVerified();
		return this.featureDao.save(feature);
	}

	private MockHttpServletRequestBuilder placement(Feature station, Vehiculo... bikes) {
		String ids = Arrays.stream(bikes).map(bike -> bike.getId().toString()).collect(Collectors.joining(","));
		return post("/api/vehiculos/ubicaciones").contentType(MediaType.APPLICATION_JSON)
				.content("{\"estacionId\":\"%s\",\"vehiculoIds\":[%s]}".formatted(station.getId(), ids));
	}

	@Test
	void cargaDireccionesPorMunicipioYUbicaUnaEstacionSobreUnPuntoExistente() throws Exception {
		String name = "Ciudad Real";
		Municipio municipality = this.saveMunicipality(name, false);
		Feature existing = this.saveFeature(municipality, "idee-1", 6, false);
		Feature arbitrary = this.saveFeature(municipality, null, 5, false);
		Municipio other = this.saveMunicipality("Daimiel", true);
		Feature foreign = this.saveFeature(other, "idee-foreign", null, true);

		this.municipalRequest(name, get("/api/municipios/estado"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.cargado").value(false));
		this.municipalRequest(name, station(existing.getId(), "3")).andExpect(status().isConflict());

		this.queuePage(name, 0, 2, "idee-1", "Calle Mayor", "[-3.92,38.98]");
		this.queuePage(name, 1, 2, "idee-2", "Calle Toledo", "[-3.91,38.99]");
		this.municipalRequest(name, post("/api/municipios/load").param("offset", "9")
				.contentType(MediaType.APPLICATION_JSON).content("{\"municipio\":\"Daimiel\"}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.totalPuntos").value(2));
		assertTrue(IDEE.isEmpty());
		this.municipalRequest(name, post("/api/municipios/load")).andExpect(status().isConflict());

		this.municipalRequest(name, get("/api/municipios/puntos").param("size", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.totalPaginas").value(2))
				.andExpect(jsonPath("$.puntos[0].id").value(existing.getId()))
				.andExpect(jsonPath("$.puntos[0].capacidad").value(6))
				.andExpect(jsonPath("$.puntos[0].latitud").value(38.98))
				.andExpect(jsonPath("$.puntos[0].longitud").value(-3.92));
		this.municipalRequest(name, get("/api/municipios/puntos").param("q", "toledo"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.puntos.length()").value(1))
				.andExpect(jsonPath("$.puntos[0].nombre").value("Calle Toledo"));

		this.municipalRequest(name, station(foreign.getId(), "7")).andExpect(status().isNotFound());
		this.municipalRequest(name, station(arbitrary.getId(), "7")).andExpect(status().isNotFound());
		Feature newPoint = this.featureDao.findAllByMunicipioAndIdeeIdIsNotNullOrderById(municipality)
				.stream().filter(point -> "idee-2".equals(point.getIdeeId())).findFirst().orElseThrow();
		this.municipalRequest(name, station(newPoint.getId(), "1.5")).andExpect(status().isBadRequest());
		this.municipalRequest(name, station(newPoint.getId(), "7"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").value(newPoint.getId()))
				.andExpect(jsonPath("$.capacidad").value(7));
		this.municipalRequest(name, station(newPoint.getId(), "8")).andExpect(status().isConflict());
		this.municipalRequest(name, get("/api/municipios/estaciones"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
		assertEquals(5, this.featureDao.findById(arbitrary.getId()).orElseThrow().getCapacidad());
		USERS_SERVER.verify();
	}

	@Test
	void revierteLaCargaCuandoUnaDireccionDeIdeeEsInvalida() throws Exception {
		String name = "Valdepeñas";
		this.queuePage(name, 0, 2, "val-1", "Calle Mayor", "[-3.38,38.76]");
		this.queuePage(name, 1, 2, "val-2", "Calle Real", "[-3.38]");
		this.municipalRequest(name, post("/api/municipios/load")).andExpect(status().isBadGateway());
		assertNull(this.municipioDao.findByName(name));
		assertTrue(IDEE.isEmpty());

		this.queuePage(name, 0, 1, "val-1", "Calle Mayor", "[-3.38,38.76]");
		this.municipalRequest(name, post("/api/municipios/load")).andExpect(status().isCreated());
		USERS_SERVER.verify();
	}

	private void queuePage(String name, int offset, int total, String id, String address, String coordinates) {
		IDEE.add(new IdeePage(name, offset, """
				{"numberMatched":%d,"features":[{"type":"Feature","id":"%s",
				 "geometry":{"type":"Point","coordinates":%s},"properties":{"component_ThoroughfareName":"%s",
				 "locator_designator_addressNumber":1,"component_AdminUnitName_4":"%s","component_AdminUnitName_3":"Ciudad Real"}}]}
				""".formatted(total, id, coordinates, address, name)));
	}

	private Municipio saveMunicipality(String name, boolean loaded) {
		Municipio municipio = new Municipio();
		municipio.setName(name);
		if (loaded) municipio.markFeaturesLoaded(Instant.now());
		return this.municipioDao.save(municipio);
	}

	private Feature saveFeature(Municipio municipio, String ideeId, Integer capacity, boolean verified) {
		Feature feature = new Feature();
		feature.setMunicipio(municipio);
		feature.setIdeeId(ideeId);
		feature.setLatitude(-3.93);
		feature.setLongitude(38.98);
		feature.setCapacidad(capacity);
		if (verified) feature.markIdeeVerified();
		return this.featureDao.save(feature);
	}

	private MockHttpServletRequestBuilder station(String pointId, String capacity) {
		return post("/api/municipios/estaciones").contentType(MediaType.APPLICATION_JSON)
				.content("{\"puntoId\":\"%s\",\"capacidad\":%s}".formatted(pointId, capacity));
	}

	private ResultActions municipalRequest(String municipality, MockHttpServletRequestBuilder request) throws Exception {
		this.expectSession("""
				{"email":"empleado@example.com","role":"MUNICIPAL","municipio":"%s"}
				""".formatted(municipality));
		return mvc.perform(request.header("X-Session-Token", "sesion-de-prueba"));
	}

	@Test
	void aplicaElRolYElMunicipioDeLaSesionValidadaPorBeusu() throws Exception {
		this.expectSession("""
				{"email":"ciudadano@example.com","role":"CITIZEN","municipio":null}
				""");
		mvc.perform(get("/api/vehiculos/getVehiculos").header("X-Session-Token", "sesion-de-prueba"))
				.andExpect(status().isForbidden());

		this.expectSession("""
				{"email":"empleado@example.com","role":"MUNICIPAL","municipio":"Ciudad Real"}
				""");
		mvc.perform(get("/api/municipios/getEstaciones/Puertollano").header("X-Session-Token", "sesion-de-prueba"))
				.andExpect(status().isForbidden());

		this.expectSession("""
				{"email":"ciudadano@example.com","role":"CITIZEN","municipio":null}
				""");
		mvc.perform(get("/api/alquileres/mios").header("X-Session-Token", "sesion-de-prueba"))
				.andExpect(status().isOk()).andExpect(content().json("[]"));
		USERS_SERVER.verify();
	}

	private void expectSession(String body) {
		USERS_SERVER.verify();
		USERS_SERVER.reset();
		USERS_SERVER.expect(requestTo("http://beusu/users/validateSession"))
				.andExpect(header("X-Session-Token", "sesion-de-prueba"))
				.andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
	}

	@Test
	void propagaABeusuElIdentificadorDeLaPeticion() throws Exception {
		USERS_SERVER.verify();
		USERS_SERVER.reset();
		var correlationSeen = new AtomicReference<String>();
		USERS_SERVER.expect(requestTo("http://beusu/users/validateSession"))
				.andExpect(request -> correlationSeen.set(request.getHeaders().getFirst("X-Correlation-Id")))
				.andRespond(withSuccess("""
						{"email":"auditoria@example.com","role":"CITIZEN","municipio":null}
						""", MediaType.APPLICATION_JSON));

		var operation = mvc.perform(get("/api/alquileres/mios")
				.header("X-Session-Token", "sesion-de-prueba")
				.header("X-Correlation-Id", "valor-del-frontend"))
				.andExpect(status().isOk())
				.andReturn();
		USERS_SERVER.verify();

		assertEquals(correlationSeen.get(), UUID.fromString(correlationSeen.get()).toString());
		assertEquals(correlationSeen.get(), operation.getRequest().getAttribute(LogInterceptor.CORRELATION_ATTRIBUTE));
		var registro = jdbc.queryForMap(
				"SELECT * FROM registro_operaciones WHERE recurso = ? ORDER BY id DESC LIMIT 1",
				"/api/alquileres/mios");
		assertEquals(6, registro.size());
		assertEquals("GET", registro.get("metodo"));
		assertEquals("/api/alquileres/mios", registro.get("recurso"));
		assertEquals(200, registro.get("estado"));
	}

	@Test
	void devuelveYRegistraUnRechazoDeSesionSinDatosDeLaPeticion() throws Exception {
		Logger audit = (Logger) LoggerFactory.getLogger("tysweb.audit");
		var entries = new ListAppender<ILoggingEvent>();
		entries.start();
		audit.addAppender(entries);
		try {
			mvc.perform(get("/api/municipios/getEstaciones/valor-en-ruta")
					.queryParam("token", "valor-en-query")
					.header("Authorization", "valor-en-cabecera"))
				.andExpect(status().isUnauthorized())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.status").value(401))
				.andExpect(jsonPath("$.message").value("Inicia sesión para continuar."));

			assertEquals(1, entries.list.size());
			String entry = entries.list.getFirst().getFormattedMessage();
			assertTrue(entry.matches("fecha=\\S+ metodo=GET recurso=/api/municipios/getEstaciones/\\{municipio} estado=401 correlacion=\\S+"));
			assertFalse(entry.contains("valor-en-"));
			var registro = jdbc.queryForMap(
					"SELECT recurso, estado FROM registro_operaciones WHERE recurso = ? ORDER BY id DESC LIMIT 1",
					"/api/municipios/getEstaciones/{municipio}");
			assertEquals("/api/municipios/getEstaciones/{municipio}", registro.get("recurso"));
			assertEquals(401, registro.get("estado"));
		} finally {
			audit.detachAppender(entries);
			entries.stop();
		}
	}
}
