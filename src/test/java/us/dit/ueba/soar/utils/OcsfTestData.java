package us.dit.ueba.soar.utils;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import us.dit.ueba.soar.ocsf.DetectionFinding;

/**
 * Mensajes OCSF de prueba para los tests que envían eventos por Kafka.
 */
public final class OcsfTestData {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String SAMPLE = "/ocsf/detection_finding-sample.json";

    private OcsfTestData() {
    }

    /**
     * Evento OCSF Detection Finding válido (el de {@value #SAMPLE}) con el título indicado. Como el título es
     * distinto en cada test, sirve para localizar la instancia de proceso que crea el evento (ver
     * {@link #titulo(Object)}).
     *
     * @return el evento como objeto JSON, listo para ir en el campo {@code data} de un CloudEvent
     */
    public static ObjectNode detectionFinding(String titulo) {
        try (InputStream in = OcsfTestData.class.getResourceAsStream(SAMPLE)) {
            ObjectNode evento = (ObjectNode) MAPPER.readTree(in);
            ((ObjectNode) evento.path("finding_info")).put("title", titulo);
            return evento;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * CloudEvent (JSON estructurado) como el que espera Kogito. {@code type} es el nombre del mensaje BPMN y
     * {@code data} va como objeto JSON (no como texto escapado): Kogito lo convierte en el tipo de la variable
     * del proceso, p.ej. {@link DetectionFinding}.
     */
    public static String cloudEvent(String tipo, JsonNode datos) {
        ObjectNode ce = MAPPER.createObjectNode()
                .put("specversion", "1.0")
                .put("id", UUID.randomUUID().toString())
                .put("source", "/tests/soar4fueba")
                .put("type", tipo)
                .put("datacontenttype", "application/json")
                .set("data", datos);
        return ce.toString();
    }

    /**
     * Título ({@code finding_info.title}) de una incidencia, tal como aparece en una variable del proceso o en la
     * respuesta de una API: un {@link DetectionFinding}, un {@code Map} o un {@link JsonNode}. {@code null} si no
     * tiene.
     */
    public static String titulo(Object incidencia) {
        if (incidencia == null) {
            return null;
        }
        JsonNode titulo = MAPPER.valueToTree(incidencia).path("finding_info").path("title");
        return titulo.isTextual() ? titulo.asText() : null;
    }
}
