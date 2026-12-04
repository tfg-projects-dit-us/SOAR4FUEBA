package us.dit.ueba.soar;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import java.io.InputStream;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.kie.kogito.Model;
import org.kie.kogito.process.Process;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.fasterxml.jackson.databind.ObjectMapper;

import us.dit.ueba.soar.ocsf.DetectionFinding;
import us.dit.ueba.soar.services.wih.ProcessLogger;

/**
 * Comprueba que la tarea "Decisiones detection" de gestion_incidente_v2 evalúa detection-decision.dmn con el
 * Detection Finding de ejemplo y copia sus decisiones (user, lifeCycle, logLevel) a las variables del proceso,
 * que recibe a continuación la tarea "Trace" (ProcessLogger).
 */
@SpringBootTest(classes = KogitoApplication.class)
class GestionIncidenteV2DecisionTest {

    /** Id en el BPMN de la Business Rule Task "Decisiones detection" */
    private static final String TAREA_DECISION = "_1D205E21-C76C-4F4F-8445-E05FB50664A3";

    @Autowired
    @Qualifier("gestion_incidente_v2")
    Process<? extends Model> proceso;

    @MockitoSpyBean
    ProcessLogger processLogger;

    @Test
    void laTablaDeDecisionRellenaLasVariablesDelProceso() throws Exception {
        DetectionFinding df;
        try (InputStream in = getClass().getResourceAsStream("/ocsf/detection_finding-sample.json")) {
            df = new ObjectMapper().readValue(in, DetectionFinding.class);
        }
        arrancarEnLaDecision(proceso, df);

        // Ejemplo: actor.user.name = USERDEMO, activity_id = 1, severity_id = 3 -> regla ">=3" -> "HIGH"
        verify(processLogger).processVariables(eq("USERDEMO"), eq(1), eq("HIGH"), any(DetectionFinding.class));
    }

    /** El proceso solo tiene un evento de inicio de mensaje (Kafka): se arranca directamente en la tarea de decisión */
    private static <T extends Model> void arrancarEnLaDecision(Process<T> p, DetectionFinding df) {
        T model = p.createModel();
        model.fromMap(Map.of("incidencia", df));
        p.createInstance(model).startFrom(TAREA_DECISION);
    }
}
