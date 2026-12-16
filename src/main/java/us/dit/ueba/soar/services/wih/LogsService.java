package us.dit.ueba.soar.services.wih;

import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import us.dit.ueba.soar.ocsf.Actor;
import us.dit.ueba.soar.ocsf.Analytic;
import us.dit.ueba.soar.ocsf.DetectionFinding;
import us.dit.ueba.soar.ocsf.Evidences;
import us.dit.ueba.soar.ocsf.FindingInfo;
import us.dit.ueba.soar.ocsf.User;
import us.dit.ueba.soar.services.ocsf.OcsfMessageValidator;
import us.dit.ueba.soar.services.ocsf.OcsfValidationException;
import us.dit.ueba.soar.services.ocsf.OcsfValidationResult;

/**
 * Implementación de la tarea de servicio "Ajustar logs" del proceso
 * gestion-incidente.
 * Por ahora solo registra la incidencia; aquí irá la lógica real (p.ej. comando
 * OpenC2).
 * <p>
 * <b>Inyección por campo, no por constructor:</b> Kogito genera para cada tarea
 * de servicio un handler que, además
 * del constructor que usa Spring (recibe este bean ya inyectado), tiene otro
 * que hace {@code new LogsService()}.
 * Ese segundo constructor no se usa con Spring, pero tiene que compilar, así
 * que esta clase necesita un constructor
 * sin argumentos.
 */
@Component
public class LogsService {

    private static final Logger LOG = LoggerFactory.getLogger(LogsService.class);

    @Autowired
    private OcsfMessageValidator validator;

    /**
     * Ajusta los logs según la incidencia recibida.
     * <p>
     * Kogito construye el {@link DetectionFinding} directamente a partir del campo {@code data} del CloudEvent,
     * sin comprobar el esquema OCSF, así que aquí se valida antes de usarlo.
     *
     * @throws OcsfValidationException si la incidencia no cumple el esquema OCSF Detection Finding. La
     *         excepción interrumpe la ejecución del nodo: la instancia se queda detenida en esta tarea y el mensaje
     *         Kafka se descarta sin reintentos ({@code KafkaErrorConfig}).
     */
    public void ajustarLogs(String level, DetectionFinding incidencia) {
        LOG.info("Ajustando logs para el nivel: {}. TODO implementar la llamada al productor de comandos openC2",
                level);
        validar(incidencia);
        logDetectionFinding(incidencia);
        
    }

    /** Comprueba que la incidencia es un Detection Finding OCSF válido. */
    private void validar(DetectionFinding incidencia) {
        if (incidencia == null) {
            throw new IllegalArgumentException("La incidencia recibida está vacía");
        }
        OcsfValidationResult resultado = validator.validate(incidencia);
        if (!resultado.isValid() || !resultado.is(DetectionFinding.class)) {
            LOG.warn("Incidencia OCSF no válida (clase {}): {}", resultado.className(), resultado.errors());
            throw new OcsfValidationException(resultado);
        }
    }

    /**
     * Muestra en el log los campos principales de un Detection Finding (OCSF 2004),
     * indicando en cada línea
     * el getter con el que se obtiene. Los objetos opcionales (actor, analytic...)
     * pueden venir a null.
     */
    private void logDetectionFinding(DetectionFinding df) {
        LOG.info("===== Detection Finding (class_uid={}, {}) =====", df.getClassUid(), df.getClassName());

        // --- Datos generales del evento (atributos de primer nivel) ---
        LOG.info("df.getActivityName()          -> actividad: {} (id {})", df.getActivityName(), df.getActivityId());
        LOG.info("df.getTime()                  -> fecha del evento: {}", fecha(df.getTime()));
        LOG.info("df.getSeverity()              -> severidad: {} (id {})", df.getSeverity(), df.getSeverityId());
        LOG.info("df.getStatus()                -> estado: {} (id {})", df.getStatus(), df.getStatusId());
        LOG.info("df.getConfidenceScore()       -> confianza: {} ({})", df.getConfidenceScore(), df.getConfidence());
        LOG.info("df.getRiskScore()             -> puntuación de riesgo: {}", df.getRiskScore());
        LOG.info("df.getMessage()               -> mensaje: {}", df.getMessage());

        // --- Información del hallazgo: tipo de incidente, título y fechas ---
        FindingInfo info = df.getFindingInfo(); // obligatorio en OCSF
        LOG.info("df.getFindingInfo().getUid()            -> id del incidente: {}", info.getUid());
        LOG.info("df.getFindingInfo().getTitle()          -> título: {}", info.getTitle());
        LOG.info("df.getFindingInfo().getDesc()           -> descripción: {}", info.getDesc());
        LOG.info("df.getFindingInfo().getTypes()          -> tipos de incidente: {}", info.getTypes());
        LOG.info("df.getFindingInfo().getCreatedTime()    -> fecha de creación: {}", fecha(info.getCreatedTime()));
        LOG.info("df.getFindingInfo().getFirstSeenTime()  -> visto por primera vez: {}",
                fecha(info.getFirstSeenTime()));
        LOG.info("df.getFindingInfo().getLastSeenTime()   -> visto por última vez: {}", fecha(info.getLastSeenTime()));

        // --- Analítica que generó la detección ---
        Analytic analytic = info.getAnalytic();
        if (analytic != null) {
            LOG.info("df.getFindingInfo().getAnalytic().getName() -> analítica: {}", analytic.getName());
            LOG.info("df.getFindingInfo().getAnalytic().getType() -> tipo de analítica: {} (id {})", analytic.getType(),
                    analytic.getTypeId());
            LOG.info("df.getFindingInfo().getAnalytic().getDesc() -> descripción: {}", analytic.getDesc());
        } else {
            LOG.info("df.getFindingInfo().getAnalytic() -> sin analítica");
        }

        // --- Usuario implicado ---
        Actor actor = df.getActor();
        User user = actor != null ? actor.getUser() : null;
        if (user != null) {
            LOG.info("df.getActor().getUser().getName() -> usuario: {}", user.getName());
            LOG.info("df.getActor().getUser().getUid()  -> id de usuario: {}", user.getUid());
            LOG.info("df.getActor().getUser().getType() -> tipo de usuario: {} (id {})", user.getType(),
                    user.getTypeId());
        } else {
            LOG.info("df.getActor().getUser() -> sin usuario");
        }

        // --- Evidencias ---
        List<Evidences> evidences = df.getEvidences();
        if (evidences == null || evidences.isEmpty()) {
            LOG.info("df.getEvidences() -> sin evidencias");
            return;
        }
        LOG.info("df.getEvidences() -> {} evidencia(s)", evidences.size());
        for (int i = 0; i < evidences.size(); i++) {
            Evidences ev = evidences.get(i);
            LOG.info("df.getEvidences().get({}).getName() -> nombre: {}", i, ev.getName());
            if (ev.getUser() != null) {
                LOG.info("df.getEvidences().get({}).getUser().getName() -> usuario: {}", i, ev.getUser().getName());
            }
            // 'data' es un campo libre (Object); con Jackson llega como Map
            LOG.info("df.getEvidences().get({}).getData() -> datos: {}", i, ev.getData());
        }
    }

    /** Los tiempos OCSF son milisegundos desde epoch (UTC). */
    private static Instant fecha(Long epochMillis) {
        return epochMillis != null ? Instant.ofEpochMilli(epochMillis) : null;
    }
}
