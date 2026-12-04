package us.dit.ueba.soar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.kie.kogito.process.Processes;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

/**
 * Comprueba que con {@code soar.procesos.activos} solo se despliegan los procesos indicados.
 */
@SpringBootTest(classes = KogitoApplication.class,
        properties = ProcesosActivosConfig.PROPIEDAD + "=gestion_incidente_v2")
class ProcesosActivosConfigTest {

    @Autowired
    Processes processes;

    @Autowired
    ApplicationContext context;

    @Test
    void soloDespliegaLosProcesosActivos() {
        assertEquals(Set.of("gestion_incidente_v2"), Set.copyOf(processes.processIds()));
        assertFalse(context.containsBean("gestion_incidente"), "v1 no debe estar desplegado");
        assertFalse(context.containsBean("greetings"));
    }
}
