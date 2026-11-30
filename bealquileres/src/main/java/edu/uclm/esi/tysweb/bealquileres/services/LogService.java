package edu.uclm.esi.tysweb.bealquileres.services;

import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import edu.uclm.esi.tysweb.bealquileres.dao.RegistroOperacionDao;
import edu.uclm.esi.tysweb.bealquileres.model.RegistroOperacion;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.node.ObjectNode;

@Service
public class LogService {

    public static final int MAX_BODY_BYTES = 8192;

    private static final Logger LOGGER = LoggerFactory.getLogger(LogService.class);
    private static final Logger AUDIT = LoggerFactory.getLogger("tysweb.audit");
    private static final int MAX_METHOD_LENGTH = 32;
    private static final Set<String> SENSITIVE_FIELDS = Set.of(
            "password", "confirmpassword", "newpassword", "currentpassword", "token", "sessiontoken",
            "accesstoken", "refreshtoken", "idtoken", "resettoken", "authorization", "cookie", "apikey",
            "secret", "clientsecret", "code", "verificationcode", "otp", "pin", "card", "cardnumber", "cvv", "cvc",
            "firma", "firmapng", "signature", "signaturepng", "email", "customeremail", "nombre", "apellidos",
            "latitud", "longitud", "latitude", "longitude", "observacion", "street");
    private static final Set<String> AUDITED_FIELDS = Set.of(
            "activo", "cantidad", "quantity", "capacidad", "amountincents", "vehicleid", "vehiculoids", "estacionid",
            "puntoid", "requestid", "destinationstationid", "reservationid", "metres", "kmh");
    private static final Pattern UUID = Pattern.compile("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");

    private final RegistroOperacionDao registros;
    private final ObjectMapper json;
    private final ObjectReader jsonReader;

    public LogService(RegistroOperacionDao registros, ObjectMapper json) {
        this.registros = registros;
        this.json = json;
        this.jsonReader = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public void registrar(String correlationId, Instant receivedAt, String method, String resource, byte[] body,
            int status) {
        String storedMethod = method.substring(0, Math.min(method.length(), MAX_METHOD_LENGTH));
        AUDIT.info("fecha={} metodo={} recurso={} estado={} correlacion={}",
                receivedAt, storedMethod, resource, status, correlationId);
        try {
            this.registros.save(new RegistroOperacion(receivedAt, storedMethod, resource, bodyForAudit(resource, body), status));
        } catch (RuntimeException exception) {
            LOGGER.warn("No se pudo guardar la auditoría en la base de datos. correlacion={} error={}",
                    correlationId, exception.getClass().getSimpleName());
        }
    }

    private String bodyForAudit(String resource, byte[] body) {
        if (body == null || body.length == 0) {
            return null;
        }
        if (body.length > MAX_BODY_BYTES) {
            return "[Cuerpo superior a 8192 bytes]";
        }
        try {
            JsonNode content = this.jsonReader.readTree(body);
            if (content.isMissingNode()) {
                return "[JSON no válido]";
            }
            if (content instanceof ObjectNode object) {
                return this.json.writeValueAsString(this.project(object));
            }
            if ("/api/vehiculos/createVehicles".equals(resource) && content.isIntegralNumber()) {
                return this.json.writeValueAsString(content);
            }
            return "[JSON omitido en auditoría]";
        } catch (JacksonException ignored) {
            return "[JSON no válido]";
        }
    }

    private ObjectNode project(ObjectNode object) {
        ObjectNode audited = this.json.createObjectNode();
        for (var field : object.properties()) {
            String key = field.getKey().toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
            if (SENSITIVE_FIELDS.contains(key)) {
                audited.put(key, "[REDACTADO]");
            } else if (AUDITED_FIELDS.contains(key) && isOperationalValue(key, field.getValue())) {
                audited.set(key, field.getValue());
            }
        }
        return audited;
    }

    private static boolean isOperationalValue(String key, JsonNode value) {
        if ("vehiculoids".equals(key) && value.isArray()) {
            for (JsonNode id : value) {
                if (!id.isIntegralNumber()) return false;
            }
            return true;
        }
        return value.isBoolean() || value.isNumber()
                || (value.isTextual() && key.endsWith("id") && UUID.matcher(value.asString()).matches());
    }
}
