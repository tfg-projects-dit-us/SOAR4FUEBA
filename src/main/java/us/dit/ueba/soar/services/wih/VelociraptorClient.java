package us.dit.ueba.soar.services.wih;

import java.io.File;
import java.io.IOException;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import io.grpc.ChannelCredentials;
import io.grpc.Grpc;
import io.grpc.ManagedChannel;
import io.grpc.StatusRuntimeException;
import io.grpc.TlsChannelCredentials;
import jakarta.annotation.PreDestroy;
import us.dit.ueba.soar.velociraptor.proto.APIGrpc;
import us.dit.ueba.soar.velociraptor.proto.VQLCollectorArgs;
import us.dit.ueba.soar.velociraptor.proto.VQLEnv;
import us.dit.ueba.soar.velociraptor.proto.VQLRequest;
import us.dit.ueba.soar.velociraptor.proto.VQLResponse;

/**
 * Cliente de la API gRPC de Velociraptor, usado como implementación de tareas de servicio de los procesos.
 * <p>
 * {@link #changeLogLevel4User(String, String)} modifica la tabla de monitorización de clientes del servidor
 * (las consultas de eventos que se despliegan en los endpoints) para el artefacto configurado en
 * {@code velociraptor.artifact}:
 * <ul>
 * <li>Nivel {@code OFF}, {@code NONE} o vacío: quita el artefacto de la tabla ({@code rm_client_monitoring}),
 * es decir, deja de recoger trazas.</li>
 * <li>Cualquier otro nivel: añade el artefacto a la tabla ({@code add_client_monitoring}) con los parámetros
 * {@code TargetUser} y {@code LogLevel}. El artefacto debe declarar esos dos parámetros y usarlos para filtrar.</li>
 * </ul>
 * Usuario y nivel se pasan a la VQL como variables ({@code env} de {@link VQLCollectorArgs}), nunca concatenados en
 * el texto de la consulta, para que un valor con comillas no pueda alterarla.
 * <p>
 * La conexión es mTLS con los certificados de un fichero api_client de Velociraptor (ver README, "Cliente
 * Velociraptor"). Si no se configuran, el cliente no se conecta y solo registra lo que habría hecho, lo que permite
 * ejecutar los procesos y los tests sin servidor.
 * <p>
 * <b>Inyección por campo y constructor sin argumentos:</b> igual que {@link LogsService}, porque el handler que
 * genera Kogito para la tarea de servicio también hace {@code new VelociraptorClient()}.
 */
@Component
public class VelociraptorClient {

    private static final Logger LOG = LoggerFactory.getLogger(VelociraptorClient.class);

    /** Niveles que desactivan las trazas */
    private static final Set<String> NIVELES_DESACTIVAR = Set.of("OFF", "NONE");

    private static final String VQL_ACTIVAR = """
            SELECT add_client_monitoring(artifact=Artifact,
                                         parameters=dict(TargetUser=TargetUser, LogLevel=LogLevel)) AS Result
            FROM scope()""";

    private static final String VQL_DESACTIVAR = """
            SELECT rm_client_monitoring(artifact=Artifact) AS Result
            FROM scope()""";

    /** host:puerto de la API gRPC (api_connection_string del fichero api_client) */
    @Value("${velociraptor.api.address:localhost:8001}")
    private String address;

    /** Ficheros PEM extraídos del api_client: CA del servidor, certificado y clave (PKCS#8) del cliente */
    @Value("${velociraptor.api.ca-cert:}")
    private String caCert;

    @Value("${velociraptor.api.client-cert:}")
    private String clientCert;

    @Value("${velociraptor.api.client-key:}")
    private String clientKey;

    /** Nombre del certificado del servidor: Velociraptor lo emite para "VelociraptorServer", no para su host */
    @Value("${velociraptor.api.server-name:VelociraptorServer}")
    private String serverName;

    @Value("${velociraptor.api.timeout-seconds:30}")
    private long timeoutSeconds;

    /** Artefacto de eventos de cliente cuyas trazas se activan, desactivan o cambian de nivel */
    @Value("${velociraptor.artifact:Custom.Linux.Events.LogonLogoff}")
    private String artifact;

    private ManagedChannel channel;

    public VelociraptorClient() {
    }

    /**
     * Activa, desactiva o cambia el nivel de las trazas de un usuario.
     *
     * @param level nivel de trazas; {@code OFF}, {@code NONE} o vacío las desactiva
     * @param user  usuario cuyas trazas se ajustan
     */
    public void changeLogLevel4User(String level, String user) {
        boolean desactivar = level == null || level.isBlank()
                || NIVELES_DESACTIVAR.contains(level.trim().toUpperCase(Locale.ROOT));
        String vql = desactivar ? VQL_DESACTIVAR : VQL_ACTIVAR;
        LOG.info("Velociraptor: {} trazas del usuario {} (nivel {}) con el artefacto {}",
                desactivar ? "desactivando" : "activando", user, level, artifact);
//Esto no es correcto, es un autogenerado que hay que revisar y que está relacionado con los artefactos que tengamos en velociraptor

        VQLCollectorArgs args = VQLCollectorArgs.newBuilder()
                .addEnv(env("Artifact", artifact))
                .addEnv(env("TargetUser", user == null ? "" : user))
                .addEnv(env("LogLevel", level == null ? "" : level.trim()))
                .addQuery(VQLRequest.newBuilder().setName("soar-changeLogLevel4User").setVQL(vql))
                .setTimeout(timeoutSeconds)
                .build();
        query(args);
    }

    /** Ejecuta la consulta y registra las filas y los logs que devuelve el servidor */
    private void query(VQLCollectorArgs args) {
        if (caCert.isBlank() || clientCert.isBlank() || clientKey.isBlank()) {
            LOG.warn("Velociraptor no configurado (velociraptor.api.ca-cert/client-cert/client-key): no se envía {}",
                    args.getQuery(0).getVQL());
            return;
        }
        try {
            Iterator<VQLResponse> respuestas = APIGrpc.newBlockingStub(channel())
                    .withDeadlineAfter(timeoutSeconds, TimeUnit.SECONDS)
                    .query(args);
            while (respuestas.hasNext()) {
                VQLResponse r = respuestas.next();
                if (!r.getLog().isEmpty()) {
                    LOG.info("Velociraptor log: {}", r.getLog().strip());
                }
                if (!r.getResponse().isEmpty()) {
                    LOG.info("Velociraptor respuesta: {}", r.getResponse());
                }
            }
        } catch (StatusRuntimeException e) {
            throw new IllegalStateException("Error en la consulta a Velociraptor (" + address + "): " + e.getStatus(), e);
        }
    }

    private static VQLEnv env(String key, String value) {
        return VQLEnv.newBuilder().setKey(key).setValue(value).build();
    }

    /** El canal se crea en el primer uso y se reutiliza (es thread-safe y caro de crear) */
    private synchronized ManagedChannel channel() {
        if (channel == null) {
            try {
                ChannelCredentials credenciales = TlsChannelCredentials.newBuilder()
                        .trustManager(new File(caCert))
                        .keyManager(new File(clientCert), new File(clientKey))
                        .build();
                channel = Grpc.newChannelBuilder(address, credenciales)
                        .overrideAuthority(serverName)
                        .build();
            } catch (IOException e) {
                throw new IllegalStateException("No se pueden leer los certificados de Velociraptor", e);
            }
        }
        return channel;
    }

    @PreDestroy
    synchronized void cerrar() throws InterruptedException {
        if (channel != null) {
            channel.shutdown().awaitTermination(5, TimeUnit.SECONDS);
        }
    }
}
