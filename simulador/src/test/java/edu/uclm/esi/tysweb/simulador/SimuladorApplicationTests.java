package edu.uclm.esi.tysweb.simulador;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.ResourceAccessException;

import edu.uclm.esi.tysweb.simulador.dao.FeatureDao;
import edu.uclm.esi.tysweb.simulador.dao.MunicipioDao;
import edu.uclm.esi.tysweb.simulador.dto.Instruction;
import edu.uclm.esi.tysweb.simulador.dto.InstructionsData;
import edu.uclm.esi.tysweb.simulador.dto.RouteResponse;
import edu.uclm.esi.tysweb.simulador.model.Feature;
import edu.uclm.esi.tysweb.simulador.model.Municipio;
import edu.uclm.esi.tysweb.simulador.services.AlquileresClient;
import edu.uclm.esi.tysweb.simulador.services.CartoCiudadRouteClient;
import edu.uclm.esi.tysweb.simulador.services.SimuladorService;

@SpringBootTest(properties = {
	"spring.datasource.url=jdbc:h2:mem:simulador-test;MODE=MySQL",
	"spring.datasource.username=sa",
	"spring.datasource.password=",
	"spring.datasource.driver-class-name=org.h2.Driver",
	"spring.jpa.hibernate.ddl-auto=create-drop",
	"spring.jpa.open-in-view=false",
	"app.simulador.service-key=test-key",
	"app.simulador.report-delay=100ms"
})
@AutoConfigureMockMvc
class SimuladorApplicationTests {
	@Autowired private MockMvc mvc;
	@Autowired private FeatureDao features;
	@Autowired private MunicipioDao municipios;
	@Autowired private SimuladorService simulator;
	@MockitoBean private CartoCiudadRouteClient carto;
	@MockitoBean private AlquileresClient rentals;

	@Test
	void iniciaUnaSolaRutaCircularParaElMismoAlquiler() throws Exception {
		var town = new Municipio();
		town.setName("Daimiel");
		this.municipios.save(town);
		var station = this.point(town, 39.070);
		var waypoint = this.point(town, 39.071);
		this.mockRoutes();
		String trip = """
			{"vehicleId":42,"originStationId":"%s","destinationStationId":"%s","battery":90,"metres":9}
			""".formatted(station.getId(), station.getId());
		var arrival = new AlquileresClient.Posicion(42, station.getId(), 10, station.getLatitude(),
				station.getLongitude(), 0, station.getName());
		doAnswer(call -> {
			var moving = this.simulator.getVehiculos(town.getName()).getFirst();
			assertEquals(89.998, moving.bateria(), 0.0001);
			throw new ResourceAccessException("bealquileres no responde");
		}).doNothing().when(this.rentals).informar(1, arrival, true);
		this.mvc.perform(post("/simulador/alquileres/1").contentType(MediaType.APPLICATION_JSON).content(trip))
				.andExpect(status().isForbidden());
		for (int i = 0; i < 2; i++) {
			this.mvc.perform(post("/simulador/alquileres/1").header("X-Simulation-Service-Key", "test-key")
					.contentType(MediaType.APPLICATION_JSON).content(trip.replace("\"battery\":90", "\"battery\":" + (90 - i))))
					.andExpect(status().isNoContent());
		}
		verify(this.carto).getRoute(station.getLatitude(), station.getLongitude(), waypoint.getLatitude(), waypoint.getLongitude());
		verify(this.carto).getRoute(waypoint.getLatitude(), waypoint.getLongitude(), station.getLatitude(), station.getLongitude());
		verify(this.carto, times(2)).getRoute(anyDouble(), anyDouble(), anyDouble(), anyDouble());
		var bikes = this.simulator.getVehiculos(town.getName());
		assertEquals(1, bikes.size());
		assertEquals("0042", bikes.getFirst().matricula());
		verify(this.rentals, timeout(16_000).times(2)).informar(1, arrival, true);
	}

	@Test
	void calculaLosDosTramosDeLaRutaPorLaEstacionIntermedia() throws Exception {
		var town = new Municipio();
		town.setName("Ciudad Real");
		this.municipios.save(town);
		var origin = this.point(town, 38.990);
		var waypoint = this.point(town, 38.992);
		var destination = this.point(town, 38.991);
		this.mockRoutes();
		String trip = """
			{"vehicleId":43,"originStationId":"%s","waypointStationId":"%s","destinationStationId":"%s","battery":90,"metres":0}
			""".formatted(origin.getId(), waypoint.getId(), destination.getId());

		this.mvc.perform(post("/simulador/alquileres/2").header("X-Simulation-Service-Key", "test-key")
				.contentType(MediaType.APPLICATION_JSON).content(trip)).andExpect(status().isNoContent());

		verify(this.carto).getRoute(origin.getLatitude(), origin.getLongitude(), waypoint.getLatitude(), waypoint.getLongitude());
		verify(this.carto).getRoute(waypoint.getLatitude(), waypoint.getLongitude(), destination.getLatitude(), destination.getLongitude());
		verify(this.carto, times(2)).getRoute(anyDouble(), anyDouble(), anyDouble(), anyDouble());
	}

	private void mockRoutes() {
		when(this.carto.getRoute(anyDouble(), anyDouble(), anyDouble(), anyDouble())).thenAnswer(call -> {
			var instruction = new Instruction(List.of(), "En ruta", List.of(call.getArgument(3), call.getArgument(2)),
					"5 m", "", List.of(call.getArgument(1), call.getArgument(0)));
			return new RouteResponse("5 m", "", "true", "", "", new InstructionsData(List.of(instruction)));
		});
	}

	private Feature point(Municipio town, double latitude) {
		var point = new Feature();
		point.setMunicipio(town);
		point.setName("Punto de interés");
		point.setLatitude(latitude);
		point.setLongitude(-3.613);
		ReflectionTestUtils.setField(point, "ideeVerified", true);
		return this.features.save(point);
	}
}
