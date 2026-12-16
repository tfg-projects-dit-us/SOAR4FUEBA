package us.dit.ueba.soar.services.wih;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import us.dit.ueba.soar.config.EvidenceTypes;
import us.dit.ueba.soar.integrations.velociraptor.vql.VqlInterface;

/**
 * Implementación de las tareas de servicio de los procesos que actúan sobre los
 * equipos a través de Velociraptor.
 * <p>
 * No habla directamente con la API gRPC: delega en {@link VqlInterface}
 * ({@code VqlService}), que prepara las
 * consultas VQL y las envía por el canal que configura
 * {@code VelociraptorConfig}.
 * <p>
 * <b>Inyección por campo y constructor sin argumentos:</b> igual que
 * {@link LogsService}, porque el handler que
 * genera Kogito para la tarea de servicio también hace
 * {@code new VelociraptorClient()}.
 */
@Component
public class VelociraptorClient {

    private static final Logger LOG = LoggerFactory.getLogger(VelociraptorClient.class);

    @Autowired
    private VqlInterface vqlService;

    /**
     * Tipos de evidencia configurados ({@code ueba.evidences}): uno por artefacto
     * desplegado
     */
    @Autowired
    private EvidenceTypes evidenceTypes;

    public VelociraptorClient() {
    }

    /**
     * Cambia el nivel de vigilancia de un usuario en todos los artefactos
     * desplegados.
     * <p>
     * Para cada tipo de evidencia {@code <ev>} de {@code ueba.evidences} (artefacto
     * {@code UEBA.SOAR.<ev>}), retira
     * al usuario de la tabla {@code Server.<ev>} y lo vuelve a añadir con el nuevo
     * nivel. Se retira primero porque
     * {@code add_server_table} añade una fila más y el usuario quedaría repetido
     * con los dos niveles.
     *
     * @param level nivel de vigilancia, uno de {@code ueba.user.vigilancelevels};
     *              si no lo es, {@code VqlService}
     *              usa {@code STANDARD}
     * @param user  usuario cuyo nivel se cambia
     */
    public void changeLogLevel4User(String level, String user) {
        LOG.info("Cambiando el nivel de vigilancia de {} a {} en todos los artefactos", user, level);
        if (user == null || user.isBlank()) {
            throw new IllegalArgumentException("Falta el usuario al que cambiar el nivel de vigilancia");
        }
        List<String> evidencias = evidenceTypes.getEvidences();
        if (evidencias == null || evidencias.isEmpty()) {
            LOG.warn("No hay artefactos configurados (ueba.evidences): no se cambia el nivel de {}", user);

        } else {
            for (String evidencia : evidencias) {
                LOG.info("Velociraptor: nivel {} para el usuario {} en Server.{}", level, user, evidencia);
                vqlService.addUser(evidencia, user, level);
            }
        }
    }
}
