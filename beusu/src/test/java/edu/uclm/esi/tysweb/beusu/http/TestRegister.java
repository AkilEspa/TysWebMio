package edu.uclm.esi.tysweb.beusu.http;

import java.net.SocketTimeoutException;
import java.util.Properties;
import java.time.LocalDateTime;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.client.ResourceAccessException;

import edu.uclm.esi.tysweb.beusu.dao.UserDao;
import edu.uclm.esi.tysweb.beusu.dto.RegistroRequest;
import edu.uclm.esi.tysweb.beusu.model.User;
import edu.uclm.esi.tysweb.beusu.model.AccountRole;
import edu.uclm.esi.tysweb.beusu.service.IdeeClient;
import edu.uclm.esi.tysweb.beusu.service.PaymentService;
import com.stripe.model.PaymentIntent;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;


@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:beusu-tests;MODE=MySQL;NON_KEYWORDS=USER;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.sql.init.mode=never",
    "app.purchase.service-key=internal-test-key",
    "app.frontend.citizen-public-url=http://localhost:4201",
    "spring.jpa.hibernate.ddl-auto=create-drop"
})
@ExtendWith(SpringExtension.class)
@AutoConfigureMockMvc
@Import(TestRegister.SynchronousEmailTasks.class)
@TestInstance (TestInstance.Lifecycle.PER_CLASS)
public class TestRegister {
    @TestConfiguration
    static class SynchronousEmailTasks {
        @Bean
        SyncTaskExecutor taskExecutor() {
            return new SyncTaskExecutor();
        }
    }

    private static final String VALID_REQUEST = """
        {"nombre":"Pepe","apellidos":"Lopez","email":"pepe.lopez@example.com","municipio":"Horcajo de los montes","latitud":"39.32","longitud":"-4.65","password":"Ppe123!A","confirmPassword":"Ppe123!A"}
        """;

    @Autowired
    private MockMvc server;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired 
    private UserDao userDao;

    @MockitoBean
    private IdeeClient idee;

    @MockitoBean
    private JavaMailSender mailSender;

    @MockitoBean
    private PaymentService payments;

    @Test
    void guardaLosMetadatosDeUnaPeticionSinCuerpo() throws Exception {
        this.server.perform(get("/users/validateSession")
                .header("X-Session-Token", "sesion-invalida"))
                .andExpect(status().isUnauthorized());

        var registro = this.jdbc.queryForMap(
                "SELECT * FROM registro_operaciones WHERE recurso = ? ORDER BY id DESC LIMIT 1",
                "/users/validateSession");
        assertEquals(6, registro.size());
        assertNotNull(registro.get("id"));
        assertNotNull(registro.get("fecha"));
        assertEquals("GET", registro.get("metodo"));
        assertEquals("/users/validateSession", registro.get("recurso"));
        assertNull(registro.get("body"));
        assertEquals(401, registro.get("estado"));
    }

    @Test
    void guardaElCuerpoDelLoginConLasCredencialesRedactadas() throws Exception {
        this.server.perform(post("/users/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email":"auditoria@example.com","password":"privada-para-la-prueba","code":"123456"}
                        """))
                .andExpect(status().isUnauthorized());

        String body = this.jdbc.queryForObject(
                "SELECT body FROM registro_operaciones WHERE recurso = ? ORDER BY id DESC LIMIT 1",
                String.class, "/users/login");
        assertEquals(
                "{\"email\":\"auditoria@example.com\",\"password\":\"[REDACTADO]\",\"code\":\"[REDACTADO]\"}",
                body);
    }

    @Test
    void activaElAlquilerSoloDespuesDeVerificarLaCuotaUnaVez() throws Exception {
        var citizen = new User();
        citizen.restartRegistration("Ana", "Ruiz", "alta@example.com", "Ppe123!A", AccountRole.CITIZEN, null, null, null);
        citizen.setHoraConfirmacion(LocalDateTime.now());
        citizen.setSessionToken("alta-ciudadana");
        citizen.setHoraSessionToken(LocalDateTime.now());
        this.userDao.save(citizen);
        var pending = new PaymentIntent();
        pending.setId("pi_alta");
        pending.setClientSecret("pi_alta_secret");
        pending.setStatus("requires_payment_method");
        var paid = new PaymentIntent();
        paid.setId("pi_alta");
        paid.setStatus("succeeded");
        when(this.payments.prepareRentalAccess(citizen.getId(), null)).thenReturn(pending);
        when(this.payments.retrieveRentalAccess(citizen.getId(), pending.getId())).thenReturn(pending, pending, paid);

        this.server.perform(get("/payments/alta")).andExpect(status().isUnauthorized());
        for (int i = 0; i < 2; i++) {
            this.server.perform(post("/payments/alta/intento").header("X-Session-Token", "alta-ciudadana"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.paid").value(false))
                    .andExpect(jsonPath("$.amountInCents").value(10000))
                    .andExpect(jsonPath("$.clientSecret").value("pi_alta_secret"));
        }
        this.server.perform(post("/payments/alta/confirmar").header("X-Session-Token", "alta-ciudadana"))
                .andExpect(status().isPaymentRequired());
        this.server.perform(get("/users/validateSession").header("X-Session-Token", "alta-ciudadana"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rentalAccessPaid").value(false));
        this.server.perform(post("/payments/alta/confirmar").header("X-Session-Token", "alta-ciudadana"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.paid").value(true));
        this.server.perform(post("/payments/alta/intento").header("X-Session-Token", "alta-ciudadana"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.paid").value(true));
        this.server.perform(get("/users/validateSession").header("X-Session-Token", "alta-ciudadana"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rentalAccessPaid").value(true));
        verify(this.payments).prepareRentalAccess(citizen.getId(), null);
        verify(this.payments, times(3)).retrieveRentalAccess(citizen.getId(), pending.getId());
    }

    @BeforeAll 
    void borrarDatos() {
        this.userDao.deleteAll();
    }

    @BeforeEach
    void prepararServiciosExternos() {
        when(idee.existe("Horcajo de los montes")).thenReturn(true);
        when(mailSender.createMimeMessage()).thenAnswer(call ->
                new MimeMessage(Session.getInstance(new Properties())));
    }

    @Test
    void testRegistrarNormal() throws Exception {


        String email = "pepe.lopez@example.com";
        RegistroRequest body = new RegistroRequest("Pepe",
        "Lopez", email,
        "Horcajo de los montes", 39.32, -4.65,
        "Ppe123!A", "Ppe123!A");

        RequestBuilder request = MockMvcRequestBuilders.
            put("/users/registerMunicipio")
            .contentType(MediaType.APPLICATION_JSON)
            .content(new ObjectMapper().writeValueAsString(body));
        this.server.perform(request)
            .andExpect(status().isOk());
        
        User user = this.userDao.findByEmail(email);
        assert user != null;

        assertNull(user.getHoraConfirmacion());
        assertNotEquals(body.password(), user.getPassword());
        assertTrue(new BCryptPasswordEncoder().matches(body.password(), user.getPassword()));

        assertFalse(user.getActivo());
        assertNotNull(user.getTokenCreacion());
        assertNotNull(user.getHoraCreacion());
        //assertNotNull(user.getHoraConfirmacion());
        

    }
    @Test
    void testRegistrarMunicipioNoExiste() throws Exception {
        String email = "pepe.lopez@conejo.com";
        when(idee.existe("villaConejo")).thenReturn(false);
        register(VALID_REQUEST.replace("Horcajo de los montes", "villaConejo")
                .replace("pepe.lopez@example.com", email))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.message").value("El municipio no existe"));
        assertNull(this.userDao.findByEmail(email));
    }

    @Test
    void respondeCon503SiIdeeNoEstaDisponible() throws Exception {
        when(idee.existe("Horcajo de los montes")).thenThrow(new ResourceAccessException("fallo de conexión"));
        register(VALID_REQUEST)
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.status").value(503))
            .andExpect(jsonPath("$.message").value("No se pudo conectar con IDEE para comprobar el municipio. Vuelve a intentarlo."));
    }

    @Test
    void distingueCuandoIdeeTardaEnResponder() throws Exception {
        when(idee.existe("Horcajo de los montes"))
                .thenThrow(new ResourceAccessException("fallo de lectura", new SocketTimeoutException()));
        register(VALID_REQUEST)
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.message").value("IDEE tardó demasiado en responder al comprobar el municipio. Vuelve a intentarlo."));
        verify(this.mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void revierteElRegistroSiFallaElEnvioDeCorreo() throws Exception {
        String email = "fallo.smtp@example.com";
        doThrow(new MailSendException("fallo de correo")).when(mailSender).send(any(MimeMessage.class));
        register(VALID_REQUEST.replace("pepe.lopez@example.com", email))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.message").value("No se pudo enviar el correo de confirmación. Vuelve a intentar el registro."));
        assertNull(this.userDao.findByEmail(email));
    }

    @Test
    void ocultaLosDetallesDeErroresInesperados() throws Exception {
        when(idee.existe("Horcajo de los montes")).thenThrow(new IllegalStateException("detalle interno"));
        register(VALID_REQUEST)
            .andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.status").value(500))
            .andExpect(jsonPath("$.message").value("No se pudo completar la operación por un error interno."))
            .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test
    void testRechazaEmailInvalido() throws Exception {
        register(VALID_REQUEST.replace("pepe.lopez@example.com", "correo-invalido"))
            .andExpect(status().isBadRequest())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.message").value("La petición contiene datos inválidos o incompletos."));
    }

    @Test
    void testRechazaCamposObligatoriosAusentes() throws Exception {
        register(VALID_REQUEST.replace("\"nombre\":\"Pepe\",", ""))
            .andExpect(status().isBadRequest());
    }

    @Test
    void testRechazaContrasenasDistintas() throws Exception {
        register(VALID_REQUEST.replace("\"confirmPassword\":\"Ppe123!A\"", "\"confirmPassword\":\"Different123!\""))
            .andExpect(status().isBadRequest());
    }

    @Test
    void testRechazaContrasenaInsegura() throws Exception {
        register(VALID_REQUEST.replace("Ppe123!A", "simple"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void testRechazaCoordenadasFueraDeRango() throws Exception {
        register(VALID_REQUEST.replace("\"latitud\":\"39.32\"", "\"latitud\":\"91\""))
            .andExpect(status().isBadRequest());
        register(VALID_REQUEST.replace("\"longitud\":\"-4.65\"", "\"longitud\":\"181\""))
            .andExpect(status().isBadRequest());
    }

    @Test
    void registraSinMunicipioYActivaAlCiudadanoSoloTrasVerificarLaCuota() throws Exception {
        String email = "alta.ciudadana@example.com";
        this.server.perform(put("/users/registerCitizen").contentType(MediaType.APPLICATION_JSON).content("""
            {"nombre":"Ana","apellidos":"López","email":"alta.ciudadana@example.com",
             "password":"Bici123!","confirmPassword":"Bici123!"}
            """)).andExpect(status().isOk());

        User pending = this.userDao.findByEmail(email);
        assertEquals(AccountRole.CITIZEN, pending.getRole());
        assertNull(pending.getMunicipio());
        assertNull(pending.getLatitud());
        assertNull(pending.getLongitud());
        verify(this.idee, never()).existe(any());

        String token = pending.getTokenCreacion();
        this.server.perform(get("/users/confirmar-cuenta").param("token", token))
                .andExpect(status().isSeeOther())
                .andExpect(redirectedUrl("http://localhost:4201/activar-cuenta#token=" + token));
        this.login(email, "Bici123!", "CITIZEN").andExpect(status().isUnauthorized());

        var intent = new PaymentIntent();
        intent.setId("pi_registro");
        intent.setStatus("requires_payment_method");
        intent.setClientSecret("pi_registro_secret");
        when(this.payments.prepareRentalAccess(pending.getId(), null)).thenReturn(intent);
        when(this.payments.retrieveRentalAccess(pending.getId(), intent.getId())).thenReturn(intent);
        this.registrationPayment("confirmar", token).andExpect(status().isPaymentRequired());
        this.registrationPayment("intento", token)
                .andExpect(status().isOk()).andExpect(jsonPath("$.paid").value(false))
                .andExpect(jsonPath("$.amountInCents").value(10000))
                .andExpect(jsonPath("$.clientSecret").value("pi_registro_secret"));
        this.registrationPayment("confirmar", token).andExpect(status().isPaymentRequired());
        assertFalse(this.userDao.findByEmail(email).getActivo());
        intent.setStatus("succeeded");
        this.registrationPayment("confirmar", token)
                .andExpect(status().isOk()).andExpect(jsonPath("$.paid").value(true));

        User active = this.userDao.findByEmail(email);
        assertTrue(active.getActivo());
        assertTrue(active.hasPaidRentalAccess());
        assertNull(active.getTokenCreacion());
        this.server.perform(get("/users/confirmar-cuenta").param("token", token))
                .andExpect(status().isNotFound());
        this.registrationPayment("intento", token).andExpect(status().isNotFound());
        verify(this.payments).prepareRentalAccess(pending.getId(), null);

        var mails = ArgumentCaptor.forClass(MimeMessage.class);
        verify(this.mailSender, times(2)).send(mails.capture());
        assertEquals("Tu cuenta está confirmada", mails.getAllValues().getLast().getSubject());
        this.login(email, "Bici123!", "CITIZEN")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SETUP_REQUIRED"))
                .andExpect(cookie().doesNotExist("sessionToken"));
        this.login(email, "Bici123!", "MUNICIPAL").andExpect(status().isForbidden());
    }

    @Test
    void recuperaLaContrasenaSinRevelarLaCuentaYRevocaLaSesion() throws Exception {
        String email = "recuperacion@example.com";
        User user = new User();
        user.restartRegistration("Ada", "López", email, "Anterior1!", AccountRole.CITIZEN, null, null, null);
        user.setHoraConfirmacion(LocalDateTime.now());
        user.setTokenCreacion(null);
        user.setTwoFactorEnabled(true);
        user.setTwoFactorSecret("JBSWY3DPEHPK3PXP");
        user.setHoraUltimaVerificacion2FA(LocalDateTime.now());
        user.setSessionToken("sesion-anterior");
        user.setHoraSessionToken(LocalDateTime.now());
        this.userDao.saveAndFlush(user);

        this.server.perform(post("/payments/purchases/intent")
                .header("X-Session-Token", "sesion-anterior")
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"reservationId":"5ab92958-749e-44db-9e78-50f66e83943b","quantity":1,
                     "customerEmail":"recuperacion@example.com","municipality":"Ciudad Real","amountInCents":120000}
                    """))
                .andExpect(status().isForbidden());
        this.requestPassword("desconocido@example.com").andExpect(status().isAccepted()).andExpect(content().string(""));
        verify(this.mailSender, never()).send(any(MimeMessage.class));

        this.requestPassword(email).andExpect(status().isAccepted()).andExpect(content().string(""));
        this.requestPassword(email).andExpect(status().isAccepted()).andExpect(content().string(""));
        var mails = ArgumentCaptor.forClass(MimeMessage.class);
        verify(this.mailSender, times(2)).send(mails.capture());
        String previous = this.recoveryToken(mails.getAllValues().getFirst());
        String current = this.recoveryToken(mails.getAllValues().getLast());
        assertNotEquals(previous, current);

        this.server.perform(get("/users/recuperar-contrasena").param("token", previous).param("portal", "CITIZEN"))
                .andExpect(redirectedUrl("http://localhost:4201/nueva-contrasena"));
        this.server.perform(get("/users/recuperar-contrasena").param("token", current))
                .andExpect(status().isSeeOther())
                .andExpect(redirectedUrl("http://localhost:4201/nueva-contrasena#token=" + current));

        this.resetPassword(previous).andExpect(status().isGone())
                .andExpect(jsonPath("$.message").value("El enlace no es válido o ha caducado. Solicita uno nuevo."));
        this.resetPassword(current).andExpect(status().isNoContent());
        this.resetPassword(current).andExpect(status().isGone());
        this.server.perform(get("/users/validateSession").header("X-Session-Token", "sesion-anterior"))
                .andExpect(status().isUnauthorized());
        this.login(email, "Anterior1!", "CITIZEN").andExpect(status().isUnauthorized());
        this.login(email, "Renovada1!", "CITIZEN").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CODE_REQUIRED"))
                .andExpect(cookie().doesNotExist("sessionToken"));
    }

    private String recoveryToken(MimeMessage message) throws Exception {
        var match = Pattern.compile("token=([\\w-]+)").matcher(message.getContent().toString());
        assertTrue(match.find());
        return match.group(1);
    }

    private ResultActions requestPassword(String email) throws Exception {
        return this.server.perform(post("/users/solicitar-contrasena").contentType(MediaType.APPLICATION_JSON)
                .content(new ObjectMapper().writeValueAsString(java.util.Map.of("email", email))));
    }

    private ResultActions registrationPayment(String operation, String token) throws Exception {
        return this.server.perform(post("/payments/alta/registro/" + operation).contentType(MediaType.APPLICATION_JSON)
                .content(new ObjectMapper().writeValueAsString(java.util.Map.of("token", token))));
    }

    private ResultActions resetPassword(String token) throws Exception {
        return this.server.perform(post("/users/restablecer-contrasena").contentType(MediaType.APPLICATION_JSON)
                .content(new ObjectMapper().writeValueAsString(java.util.Map.of(
                        "token", token, "password", "Renovada1!", "confirmPassword", "Renovada1!"))));
    }

    private ResultActions login(String email, String password, String portal) throws Exception {
        return this.server.perform(post("/users/login").param("portal", portal).contentType(MediaType.APPLICATION_JSON)
                .content(new ObjectMapper().writeValueAsString(java.util.Map.of("email", email, "password", password))));
    }

    private ResultActions register(String json) throws Exception {
        return this.server.perform(MockMvcRequestBuilders.put("/users/registerMunicipio")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json));
    }
}
