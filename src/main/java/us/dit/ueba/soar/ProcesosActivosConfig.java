package us.dit.ueba.soar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.kie.kogito.process.impl.AbstractProcess;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;

/**
 * Permite elegir por configuración qué procesos BPMN se despliegan al arrancar, p.ej. en el perfil dev solo el que
 * se está desarrollando:
 *
 * <pre>
 * soar.procesos.activos=gestion_incidente_v2
 * </pre>
 *
 * Si la propiedad no está o está vacía se despliegan todos.
 * <p>
 * Kogito genera el código de todos los .bpmn2 en tiempo de compilación y no tiene una opción para elegir procesos
 * al arrancar. Lo que se hace aquí es localizar los procesos generados (beans que extienden {@link AbstractProcess};
 * el nombre del bean es el id del proceso) y, para los que no están en la lista, eliminar antes de crearlos los
 * beans de Spring que Kogito genera para ellos:
 * <ul>
 * <li>{@code <Prefijo>Process}: el proceso (sin él no aparece en {@code Processes})</li>
 * <li>{@code <Prefijo>Resource} y {@code <Prefijo>__<uuid>}: endpoints REST del proceso y de sus tareas humanas</li>
 * <li>{@code <Prefijo>MessageConsumer__<uuid>}: consumidores de mensajes (Kafka) que arrancan el proceso</li>
 * </ul>
 * donde {@code <Prefijo>} es el nombre de la clase del proceso sin "Process" (gestion_incidente →
 * Gestion_incidente). El patrón exige uno de esos sufijos tras el prefijo, así que desactivar
 * {@code gestion_incidente} no afecta a {@code gestion_incidente_v2}.
 */
@Configuration
public class ProcesosActivosConfig {

    public static final String PROPIEDAD = "soar.procesos.activos";

    private static final Logger LOG = LoggerFactory.getLogger(ProcesosActivosConfig.class);

    /** Estático: es un post-procesador de la factoría y debe crearse antes que el resto de beans. */
    @Bean
    static BeanDefinitionRegistryPostProcessor seleccionarProcesos(Environment env) {
        List<String> activos = Arrays.stream(env.getProperty(PROPIEDAD, String[].class, new String[0]))
                .map(String::trim).filter(id -> !id.isEmpty()).toList();
        return new Selector(activos);
    }

    static final class Selector implements BeanDefinitionRegistryPostProcessor {

        private final List<String> activos;

        Selector(List<String> activos) {
            this.activos = activos;
        }

        @Override
        public void postProcessBeanDefinitionRegistry(BeanDefinitionRegistry registry) {
            if (activos.isEmpty()) {
                return; // sin configurar: se despliegan todos
            }
            // id del proceso -> clase generada del proceso (p.ej. gestion_incidente -> ...Gestion_incidenteProcess)
            Map<String, String> procesos = new TreeMap<>();
            for (String nombre : registry.getBeanDefinitionNames()) {
                String clase = registry.getBeanDefinition(nombre).getBeanClassName();
                if (esProceso(clase)) {
                    procesos.put(nombre, clase);
                }
            }

            List<String> noEncontrados = activos.stream().filter(id -> !procesos.containsKey(id)).toList();
            if (!noEncontrados.isEmpty()) {
                LOG.warn("{}: no existen los procesos {}. Procesos disponibles: {}",
                        PROPIEDAD, noEncontrados, procesos.keySet());
            }

            List<Pattern> patrones = new ArrayList<>();
            List<String> desactivados = new ArrayList<>();
            procesos.forEach((id, clase) -> {
                if (!activos.contains(id)) {
                    desactivados.add(id);
                    String prefijo = clase.substring(0, clase.length() - "Process".length());
                    patrones.add(Pattern.compile(Pattern.quote(prefijo)
                            + "(Process|Resource|MessageConsumer__.+|__[0-9A-Fa-f_]+)"));
                }
            });

            for (String nombre : registry.getBeanDefinitionNames()) {
                BeanDefinition def = registry.getBeanDefinition(nombre);
                String clase = def.getBeanClassName();
                if (clase != null && patrones.stream().anyMatch(p -> p.matcher(clase).matches())) {
                    registry.removeBeanDefinition(nombre);
                    LOG.debug("Eliminado el bean {} ({})", nombre, clase);
                }
            }
            LOG.info("{}: procesos desplegados {}; no desplegados {}", PROPIEDAD,
                    activos.stream().filter(procesos::containsKey).toList(), desactivados);
        }

        private static boolean esProceso(String clase) {
            if (clase == null || !clase.endsWith("Process")) {
                return false;
            }
            try {
                return AbstractProcess.class.isAssignableFrom(
                        ClassUtils.forName(clase, Selector.class.getClassLoader()));
            } catch (ClassNotFoundException | LinkageError e) {
                return false;
            }
        }

        @Override
        public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
            // nada
        }
    }
}
