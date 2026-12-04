package us.dit.ueba.soar.services.wih;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import us.dit.ueba.soar.ocsf.DetectionFinding;

/**
 * Implementación de la tarea de servicio "Trace" del proceso gestion-incidente: registra las variables del proceso.
 * <p>
 * Como en {@link LogsService}, Kogito genera un handler que también hace {@code new ProcessLogger()}, así que esta
 * clase necesita un constructor sin argumentos. El método debe ser público y sus parámetros deben seguir el orden y
 * los tipos de las entradas de la tarea (user, lifeCycle, level, incidencia).
 */
@Component
public class ProcessLogger {

    private static final Logger LOG = LoggerFactory.getLogger(ProcessLogger.class);

    public void processVariables(String user, Integer lifeCycle, String level, DetectionFinding finding) {
        LOG.info("Variables del proceso -> user: {}, lifeCycle: {}, level: {}, finding: {}",
                user, lifeCycle, level, finding != null ? finding.getFindingInfo().getUid() : null);
    }
}
