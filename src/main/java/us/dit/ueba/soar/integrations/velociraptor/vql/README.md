# Paquete `vql`: peticiones a Velociraptor

> ⚠️ **Solución temporal.** Que los procesos del SOAR manejen directamente un cliente de Velociraptor **no es la idea del proyecto**. Se ha hecho así de forma temporal, para poder probar el ciclo completo cuanto antes.
>
> En la arquitectura prevista, el SOAR no conoce las herramientas de los equipos: emite comandos OpenC2 y un componente aparte los traduce para cada herramienta.
>
> - **Este paquete**, con todo el código de Velociraptor (cliente gRPC, consultas VQL, artefactos y certificados), **debería ir en otro proyecto: [openc2consumer](https://github.com/tfg-projects-dit-us/openc2consumer)**. Ese proyecto recibe los comandos OpenC2 y los ejecuta en Velociraptor.
> - **En este proyecto (SOAR4FUEBA)** habrá que integrar el código de **[openc2producer](https://github.com/tfg-projects-dit-us/openc2producer)**, para que los procesos emitan comandos OpenC2 en lugar de llamar a Velociraptor.
>
> Esta separación en componentes **aún está pendiente**, porque en ella participan varios desarrolladores.

Este paquete envía peticiones a Velociraptor desde el SOAR: registrar un artefacto de evidencia, activar su monitorización y añadir o retirar usuarios vigilados (o cambiar su nivel de vigilancia).

En todos los casos la petición es una **consulta VQL** (el lenguaje de consultas de Velociraptor). Se envía por **gRPC** al método `Query` de la API del servidor. El paquete no implementa la comunicación gRPC: la delega en clases generadas automáticamente. Lo que aporta es **qué consulta enviar, con qué variables y cómo**.

---

## 1. Las piezas

Las clases que intervienen son de dos tipos: las **generadas** a partir del contrato gRPC y las **escritas en este proyecto**.

### 1.1 Clases generadas (gRPC / Protocol Buffers)

Se generan en cada build (fase `generate-sources`; para generarlas solas, `mvn generate-sources`) a partir de [`src/main/proto/api.proto`](../../../../../../../../proto/api.proto). Se escriben en `target/generated-sources/protobuf/`, en el paquete `us.dit.ueba.soar.integrations.velociraptor`, el que fija la opción `java_package` del `.proto`. Con `java_multiple_files = true`, cada mensaje es una clase independiente. **No se editan a mano**: si hay que cambiar algo, se cambia el `.proto`. Los detalles de la generación (plugin, versiones de gRPC y protobuf) están en el apartado [Cliente Velociraptor de versiones.md](../../../../../../../../../../versiones.md#cliente-velociraptor).

| Clase | Generada por | Qué representa |
|---|---|---|
| `VQLCollectorArgs` | `protoc` | **La petición completa**: una o varias consultas y sus variables. También admite límites (`timeout`, `max_row`, `max_wait`, `ops_per_second`, `org_id`), que este proyecto no usa. |
| `VQLRequest` | `protoc` | **Una consulta**: un nombre (`Name`) y el texto VQL (`VQL`). |
| `VQLEnv` | `protoc` | **Una variable**: par `key`/`value`. Dentro de la consulta VQL se usa como una variable más, por su nombre. |
| `VQLResponse` | `protoc` | **Un fragmento de respuesta**. El servidor envía varios: filas en JSON (`Response`), columnas, mensajes de log (`log`), etc. |
| `APIGrpc` | `protoc-gen-grpc-java` | Punto de entrada del servicio `proto.API`. Fabrica los stubs (`newBlockingStub`, `newStub`). |
| `APIGrpc.APIBlockingStub` | `protoc-gen-grpc-java` | **Cliente síncrono**. `query(VQLCollectorArgs)` devuelve un `Iterator<VQLResponse>` (*server streaming*). |

Los mensajes de Protocol Buffers son **inmutables** y se construyen con `newBuilder()…build()`.

### 1.2 Clases del proyecto

**En este paquete (`vql`):**

| Clase | Papel |
|---|---|
| `VqlInterface` | **Contrato** de las operaciones que el resto del SOAR puede pedir a Velociraptor. No sabe nada de gRPC ni de VQL. |
| `VqlService` | **Orquestador** (`@Service("vqlService")`). Implementa `VqlInterface`: valida los datos, obtiene la consulta, construye la petición, la envía y procesa las respuestas. Es la única clase que habla con el stub gRPC. |
| `VqlQueries` | **Catálogo de consultas**. Devuelve el texto VQL de cada operación. No envía nada ni conoce gRPC. Las consultas fijas están en el código; la de registro de artefacto se lee de un fichero `.artifact`. Hoy las consultas de `addUser` y `deleteUser` están, de forma provisional, en `VqlService` (ver la [nota final](#nota-consultas-provisionales-de-adduser-y-deleteuser)). |
| `ArgsBuilder` | **Constructor de peticiones** (patrón *Builder*). Junta texto VQL, nombre y variables en un `VQLCollectorArgs`. Oculta los builders de Protocol Buffers. |

**Fuera del paquete, pero necesarias:**

| Clase | Papel |
|---|---|
| `integrations.velociraptor.VelociraptorConfig` | Crea el `ManagedChannel` (host/puerto, con TLS mutuo) y los stubs `APIBlockingStub` y `APIStub` como beans de Spring. Se activa con cualquier perfil distinto de `test`. Ver [§6](#6-configuración-de-seguridad). |
| `config.EvidenceTypes` | Lista de evidencias admitidas (`ueba.evidences`), en minúsculas. |
| `config.VigilanceLevels` | Lista de niveles de vigilancia admitidos (`ueba.user.vigilancelevels`), en mayúsculas. |
| `services.wih.VelociraptorClient` | **Quien usa el paquete.** Es la clase que llaman las tareas de servicio de los procesos BPMN. Depende solo de `VqlInterface` (ver [§4.1](#41-uso-desde-los-procesos)). |

### 1.3 La filosofía

Cada clase tiene una sola responsabilidad y depende solo de lo imprescindible:

- **Qué se pide**: `VqlInterface`, en términos de negocio (evidencia, usuario, nivel).
- **Qué VQL lo hace**: `VqlQueries`, solo texto.
- **Cómo se empaqueta**: `ArgsBuilder`, de texto y variables a mensaje protobuf.
- **Cómo se envía y qué se hace con la respuesta**: `VqlService`, junto con el stub gRPC.

Los procesos no conocen Velociraptor: `VelociraptorClient` solo ve `VqlInterface`. Así se puede cambiar la forma de hablar con Velociraptor (otras consultas, otros artefactos o, en el futuro, OpenC2) sin tocar los procesos ni las tareas de servicio. Esta separación es la base del diseño y se mantiene.

Las consultas VQL son **plantillas con variables**: los datos concretos (usuario, evidencia, nivel, artefacto) no se pegan al texto, sino que viajan como `VQLEnv`. Así el texto VQL es fijo y reutilizable, y un valor con comillas no puede romper la consulta ni inyectar VQL.

---

## 2. Diagrama de clases (UML)

```mermaid
classDiagram
    direction LR

    namespace Proyecto_vql {
        class VqlInterface {
            <<interface>>
            +sendNewArtefact(evidenceType)
            +startMonitoring(evidenceType)
            +addUser(evidenceType, username)
            +addUser(evidenceType, username, vigilanceLevel)
            +deleteUser(evidenceType, username)
        }
        class VqlService {
            <<Service>>
            -APIBlockingStub blockingStub
            -String artifactsPath
            -EvidenceTypes evidenceTypes
            -VigilanceLevels vigilanceLevels
            +getServiceDescriptor() String
            -validatedEvidenceType(String) String
            -send(VQLCollectorArgs)
            -logServerResponses(Iterator~VQLResponse~)
        }
        class VqlQueries {
            <<utility>>
            +newArtifact(evidenceType, artifactsPath) String
            +startMonitoring() String
            +addUser() String
            +deleteUser() String
        }
        class ArgsBuilder {
            <<builder>>
            -String query
            -String name
            -Map variables
            +setName(String) ArgsBuilder
            +setVariable(String, String) ArgsBuilder
            +buildArgs() VQLCollectorArgs
        }
    }

    namespace Proyecto_config {
        class VelociraptorClient {
            <<Component>>
            +changeLogLevel4User(level, user)
        }
        class VelociraptorConfig {
            <<Configuration>>
            +velociraptorChannel() ManagedChannel
            +velociraptorBlockingStub(ManagedChannel) APIBlockingStub
        }
        class EvidenceTypes {
            <<ConfigurationProperties>>
            +getEvidences() List~String~
        }
        class VigilanceLevels {
            <<ConfigurationProperties>>
            +getVigilanceLevels() List~String~
        }
    }

    namespace Generado_gRPC {
        class APIBlockingStub {
            <<generado>>
            +query(VQLCollectorArgs) Iterator~VQLResponse~
        }
        class VQLCollectorArgs {
            <<generado>>
            +getQueryList() List~VQLRequest~
            +getEnvList() List~VQLEnv~
        }
        class VQLRequest {
            <<generado>>
            +getName() String
            +getVQL() String
        }
        class VQLEnv {
            <<generado>>
            +getKey() String
            +getValue() String
        }
        class VQLResponse {
            <<generado>>
            +getResponse() String
            +getLog() String
        }
    }

    VelociraptorClient --> VqlInterface : usa
    VqlInterface <|.. VqlService : implementa
    VqlService ..> VqlQueries : obtiene el texto VQL
    VqlService ..> ArgsBuilder : construye la petición
    VqlService --> APIBlockingStub : envía
    VqlService --> EvidenceTypes : valida evidencia
    VqlService --> VigilanceLevels : valida nivel
    VelociraptorConfig ..> APIBlockingStub : crea el bean
    ArgsBuilder ..> VQLCollectorArgs : crea
    ArgsBuilder ..> VQLRequest : crea
    ArgsBuilder ..> VQLEnv : crea
    VQLCollectorArgs "1" *-- "1..*" VQLRequest : query
    VQLCollectorArgs "1" *-- "0..*" VQLEnv : env
    APIBlockingStub ..> VQLResponse : devuelve (stream)
```

Cómo leerlo:

- **`Proyecto_vql`** y **`Proyecto_config`** son código de este proyecto (`Proyecto_config` agrupa las clases de fuera del paquete). **`Generado_gRPC`** son las clases que produce el compilador a partir de `api.proto`.
- `VelociraptorClient` solo conoce `VqlInterface`.
- `VqlService` es la única clase que toca el stub gRPC. Las demás clases del paquete no dependen de la red.
- `VqlQueries.addUser()` y `VqlQueries.deleteUser()` aparecen porque siguen en el código, pero hoy no se usan (ver la [nota final](#nota-consultas-provisionales-de-adduser-y-deleteuser)).
- `ArgsBuilder` es la única clase que construye mensajes protobuf.
- Las flechas discontinuas (`..>`) son dependencias de uso; las continuas (`-->`), referencias que la clase guarda como atributo.

---

## 3. Procedimiento para crear y enviar una petición

Todas las operaciones de `VqlService` siguen los mismos seis pasos.

```mermaid
flowchart LR
    A["1 · Validar<br/>evidencia y nivel"] --> B["2 · Obtener el VQL<br/>VqlQueries"]
    B --> C["3 · Construir la petición<br/>ArgsBuilder"]
    C --> D["4 · Enviar<br/>APIBlockingStub.query"]
    D --> E["5 · Recorrer respuestas<br/>Iterator&lt;VQLResponse&gt;"]
    E --> F["6 · Errores<br/>RuntimeException"]
```

1. **Validar**. `validatedEvidenceType` comprueba que la evidencia está en `ueba.evidences` y la pasa a minúsculas. Si no está, lanza `IllegalArgumentException`. En `addUser`, un nivel que no está en `ueba.user.vigilancelevels` se sustituye por `STANDARD`.
2. **Obtener el texto VQL**. Es una plantilla que usa variables (`TargetEvidence`, `TargetUser`…) sin conocer sus valores. Para `sendNewArtefact` y `startMonitoring` la da `VqlQueries`. Para `addUser` y `deleteUser`, provisionalmente, está escrita en el propio `VqlService` (ver la [nota final](#nota-consultas-provisionales-de-adduser-y-deleteuser)) y llama al artefacto `UEBA.SOAR.ManageEntity`:
   ```sql
   SELECT * FROM Artifact.UEBA.SOAR.ManageEntity(
     Action="ADD",
     Evidence=TargetEvidence,
     Username=TargetUser,
     VigilanceLevel=TargetLevel
   )
   ```
3. **Construir la petición** con `ArgsBuilder`:
   ```java
   VQLCollectorArgs args = new ArgsBuilder(query)          // texto VQL
           .setName(type + "_openc2_soar_add_user")        // nombre de la consulta (obligatorio)
           .setVariable("TargetEvidence", type)            // variables → VQLEnv
           .setVariable("TargetUser", username)
           .setVariable("TargetLevel", selectedLevel)
           .buildArgs();                                    // → VQLCollectorArgs
   ```
   `buildArgs()` crea un `VQLRequest` (nombre + VQL), lo añade al `VQLCollectorArgs` y añade cada variable como `VQLEnv`. Si falta el nombre o el texto, lanza `IllegalArgumentException`.
4. **Enviar**: `send(args)` llama a `blockingStub.query(args)`. El stub serializa el mensaje y hace la llamada `/proto.API/Query` sobre el canal de `VelociraptorConfig`.
5. **Recorrer las respuestas**. `query` devuelve un `Iterator<VQLResponse>`; cada `next()` espera el siguiente fragmento del servidor. `logServerResponses` lo recorre **hasta el final**, que es cuando la consulta ha terminado, y copia al log de la aplicación los mensajes `log` del servidor. Las filas de resultado (`getResponse()`) no se usan.
6. **Errores**. Cualquier excepción, por ejemplo una `StatusRuntimeException` de gRPC al invocar o al recorrer el iterador, se registra y se relanza como `RuntimeException` con un mensaje de la operación y la causa original.

### 3.1 Secuencia de una petición (ejemplo: `addUser`)

```mermaid
sequenceDiagram
    autonumber
    actor C as VelociraptorClient
    participant S as VqlService
    participant B as ArgsBuilder
    participant G as APIBlockingStub<br/>(generado)
    participant V as Servidor Velociraptor<br/>(UEBA.SOAR.ManageEntity)
    participant E as Endpoints<br/>(UEBA.SOAR.UpdateEntities)

    C->>S: addUser("userlogon", "alice", "CRITICAL")
    S->>S: validatedEvidenceType("userlogon")<br/>isValidVigilanceLevel("CRITICAL")
    S->>S: texto VQL: Artifact.UEBA.SOAR.ManageEntity(Action="ADD", ...)
    S->>B: new ArgsBuilder(vql)
    S->>B: setName("userlogon_openc2_soar_add_user")
    S->>B: setVariable("TargetEvidence", "userlogon")
    S->>B: setVariable("TargetUser", "alice")
    S->>B: setVariable("TargetLevel", "CRITICAL")
    S->>B: buildArgs()
    B-->>S: VQLCollectorArgs
    S->>G: query(args)
    G->>V: gRPC /proto.API/Query (TLS mutuo)
    V->>V: lee entities.userlogon, quita "alice",<br/>la añade con CRITICAL y guarda el fichero
    V->>E: collect_client(UpdateEntities, Evidence, Content)
    loop server streaming
        V-->>G: VQLResponse
        G-->>S: iterator.next()
        S->>S: log.info(response.getLog())
    end
    S-->>C: (fin; o RuntimeException si falla)
```

### 3.2 Qué pasa en el servidor

Velociraptor recibe el `VQLCollectorArgs` y **define cada `VQLEnv` como variable** antes de ejecutar el texto VQL. Por eso la plantilla puede usar los nombres directamente y pasarlos como parámetros al artefacto:

```sql
SELECT * FROM Artifact.UEBA.SOAR.ManageEntity(
  Action="ADD",
  Evidence=TargetEvidence,    -- VQLEnv "TargetEvidence" = "userlogon"
  Username=TargetUser,        -- VQLEnv "TargetUser"     = "alice"
  VigilanceLevel=TargetLevel  -- VQLEnv "TargetLevel"    = "CRITICAL"
)
```

`Artifact.UEBA.SOAR.ManageEntity(...)` ejecuta el artefacto **dentro de la propia consulta de la API**, en el servidor y con los permisos del usuario del certificado de cliente (ver [§6](#6-configuración-de-seguridad)). No crea una colección aparte.

#### Por qué un artefacto y un fichero, y no una tabla del servidor

Los artefactos de monitorización de los endpoints (tipo `CLIENT_EVENT`) se ejecutan en los clientes y **no pueden leer las tablas del servidor**. Por eso la lista de usuarios vigilados se guarda en un **fichero JSON**, una copia en el servidor y otra en cada cliente, y las trazas se filtran según la copia local.

El artefacto de servidor `UEBA.SOAR.ManageEntity` (definido en [`manageentity.artifact`](../../../../../../../../resources/integrations/velociraptor/artifacts/manageentity.artifact) y ya desplegado en el servidor) mantiene ese fichero:

| Parámetro | Valores | Uso |
|---|---|---|
| `Action` | `ADD` / `REMOVE` | Añadir (o actualizar el nivel) o retirar el usuario. |
| `Evidence` | p. ej. `userlogon` | Tipo de evidencia; elige el fichero. |
| `Username` | nombre de usuario | Usuario afectado. |
| `VigilanceLevel` | `STANDARD`, `SUSPICIOUS`, `CRITICAL` | Nivel; solo se usa con `ADD`. |

Lo que hace, paso a paso:

1. Calcula la ruta del fichero maestro: `/etc/velociraptor/server_tables/entities.<Evidence>`, y crea la carpeta si no existe.
2. Lee el fichero. Si no existe o está vacío, parte de una lista vacía (`read_file(...) || "[]"`).
3. **Quita** de la lista la fila del usuario, si estaba.
4. Si `Action = ADD`, **añade** la fila `{username, vigilance_level}`. Así `ADD` sirve tanto para dar de alta como para cambiar el nivel, y `REMOVE` deja la lista sin el usuario. Las dos partes se unen con el plugin `chain`.
5. Serializa la lista a JSON y la **guarda** en el fichero del servidor.
6. **Propaga** el contenido a todos los clientes con `collect_client(... artifacts=["UEBA.SOAR.UpdateEntities"], env=dict(Evidence, Content))`, que actualiza la copia local de cada endpoint. Devuelve una fila por cliente (`client_id` y la colección lanzada).

Cosas a tener en cuenta:

- En VQL, `LET x = ...` es **perezoso**: se vuelve a evaluar cada vez que se usa `x`. Por eso todas las variables del artefacto usan `LET x <= ...`, que lo evalúa **una sola vez**. Así se garantiza que se ejecutan las líneas que solo producen efectos (`mkdir`, `write_file`) y que la lista no se recalcula para cada cliente. Si se cambia el artefacto, hay que mantener los `<=`.
- Dentro de `foreach(row=..., query={...})`, cada elemento se llama `_value`, no `row`. Escribir `SELECT * FROM row` da el error `Plugin row not found`.
- El usuario de la API necesita permisos para ejecutar comandos (`execve`), escribir ficheros (`write_file`) y lanzar colecciones (`collect_client`).
- El proceso de Velociraptor tiene que poder escribir en `/etc/velociraptor/server_tables`.
- Cambiar `manageentity.artifact` en el proyecto **no cambia el servidor**: hay que volver a desplegarlo.
- El nombre del fichero usa la evidencia en minúsculas (`entities.userlogon`), porque `VqlService` la normaliza así. El artefacto de cliente debe usar el mismo nombre.

---

## 4. Operaciones disponibles

| Método de `VqlService` | VQL (`VqlQueries`) | Nombre de la consulta | Variables (`VQLEnv`) |
|---|---|---|---|
| `sendNewArtefact(ev)` | `newArtifact(ev, artifactsPath)`: lee `<artifacts.path>/<ev>.artifact` | `<ev>_openc2_soar_new_artefact` | — |
| `startMonitoring(ev)` | `startMonitoring()` | `<ev>_openc2_soar_start_monitoring` | `ArtifactName = UEBA.SOAR.<ev>` |
| `addUser(ev, user[, nivel])` | En `VqlService` (provisional): `Artifact.UEBA.SOAR.ManageEntity(Action="ADD", …)` | `<ev>_openc2_soar_add_user` | `TargetEvidence = <ev>`, `TargetUser`, `TargetLevel` |
| `deleteUser(ev, user)` | En `VqlService` (provisional): `Artifact.UEBA.SOAR.ManageEntity(Action="REMOVE", …)` | `<ev>_openc2_soar_delete_user` | `TargetEvidence = <ev>`, `TargetUser` |

`addUser(ev, user)` sin nivel equivale a `addUser(ev, user, "STANDARD")`. Un nivel que no esté en `ueba.user.vigilancelevels` también se sustituye por `STANDARD` (y se registra un error en el log). Como `ManageEntity` quita al usuario antes de añadirlo, `addUser` también sirve para **cambiar** el nivel de un usuario que ya estaba vigilado.

### 4.1 Uso desde los procesos

Los procesos BPMN no llaman a este paquete directamente. Sus tareas de servicio ("Ajustar logs" y "Reajustar logs" en `gestion_incidente_v2`) llaman a `VelociraptorClient.changeLogLevel4User(level, user)`. Ese método recorre todas las evidencias de `ueba.evidences` y, para cada una, llama a `VqlInterface.addUser(evidencia, user, level)`. Así el nivel del usuario se cambia en todos los artefactos desplegados.

Antes el método retiraba al usuario (`deleteUser`) y luego lo volvía a añadir, porque `add_server_table` duplicaba la fila. Con `ManageEntity` basta con `addUser`.

Convenciones de nombres que relacionan las piezas para una evidencia `<ev>`:

- Fichero de definición: `<artifacts.path>/<ev>.artifact` (registra el artefacto `UEBA.SOAR.<ev>`).
- Artefacto de cliente en Velociraptor: `UEBA.SOAR.<ev>`.
- Artefacto de servidor que gestiona los usuarios: `UEBA.SOAR.ManageEntity` (común a todas las evidencias).
- Artefacto de cliente que recibe la lista actualizada: `UEBA.SOAR.UpdateEntities`.
- Fichero de usuarios vigilados: `entities.<ev>` (en el servidor, en `/etc/velociraptor/server_tables/`, y una copia en cada cliente). El artefacto `UEBA.SOAR.<ev>` lo consulta para filtrar y decidir el nivel de detalle.

---

## 5. Cómo añadir una operación nueva

1. **VQL**: añade un método a `VqlQueries` que devuelva la plantilla. Usa **variables** para los datos, no concatenación.
2. **Contrato**: declara la operación en `VqlInterface`.
3. **Implementación** en `VqlService`, siguiendo el mismo esquema que el resto:
   ```java
   public void miOperacion(String evidenceType, String dato) {
       String type = validatedEvidenceType(evidenceType);
       try {
           VQLCollectorArgs args = new ArgsBuilder(VqlQueries.miOperacion())
                   .setName(type + "_openc2_soar_mi_operacion")
                   .setVariable("MiVariable", dato)
                   .buildArgs();
           send(args);
       } catch (Exception e) {
           throw operationError("Error en mi operación por gRPC", e);
       }
   }
   ```
4. **Test**: con el `APIBlockingStub` simulado (Mockito), comprueba el nombre, el texto y las variables del `VQLCollectorArgs` enviado. Todavía no existe un `VqlServiceTest`; hoy solo se prueba `VelociraptorClient` ([VelociraptorClientTest](../../../../../../../../../test/java/us/dit/ueba/soar/services/wih/VelociraptorClientTest.java)), con `VqlInterface` simulada.

---

## 6. Configuración de seguridad

La API gRPC de Velociraptor **solo acepta conexiones con TLS mutuo**. No hay usuario y contraseña: cada lado se identifica con un certificado.

- **El SOAR comprueba al servidor**: el certificado que presenta el servidor tiene que estar firmado por la CA de Velociraptor (o ser exactamente el certificado en el que confiamos).
- **El servidor comprueba al SOAR**: el SOAR presenta un **certificado de cliente** firmado por la CA de Velociraptor. El nombre (CN) de ese certificado es el **usuario de Velociraptor** con el que se ejecutan las consultas y se comprueban los permisos.

Si el canal se abre sin TLS (`usePlaintext()`) o contra un puerto que no es el de la API, el servidor corta la conexión y el cliente recibe:

```
io.grpc.StatusRuntimeException: UNAVAILABLE: Network closed for unknown reason
```

### 6.1 Las piezas

| Fichero | Qué es | Dónde se genera | ¿Secreto? | Lo usa |
|---|---|---|---|---|
| `server.config.yaml` | Configuración completa del servidor. **Incluye la clave privada de la CA.** | Servidor Velociraptor (instalación) | **Sí, el que más** | Solo el servidor |
| `api.config.yaml` | Configuración del cliente de la API: CA, certificado y clave del cliente, dirección. | Servidor Velociraptor (paso 2) | **Sí** (contiene la clave) | Se extrae de él |
| `api_client.crt` | Certificado del cliente (`CN=soar`), firmado por la CA. | Se extrae de `api.config.yaml` | No | SOAR |
| `api_client.key` | Clave privada del cliente, en formato PKCS#8. | Se extrae y convierte (pasos 3 y 4) | **Sí** | SOAR |
| `servidor.crt` | Certificado del servidor (`CN=VelociraptorServer`). | Servidor Velociraptor (instalación) | No | SOAR (confianza) |
| `velociraptor_ca.crt` | Certificado de la CA (`O=Velociraptor CA`). Alternativa recomendada a `servidor.crt`. | Se extrae de `api.config.yaml` | No | SOAR (confianza) |

Todos los ficheros están en formato **PEM** (texto, entre líneas `-----BEGIN …-----` y `-----END …-----`).

### 6.2 Resumen de los pasos

| Paso | Máquina | Qué se hace |
|---|---|---|
| 1 | Servidor Velociraptor | Comprobar que la API escucha en la red (`bind_address`, `bind_port`). |
| 2 | Servidor Velociraptor | Generar el cliente de la API (`api.config.yaml`). |
| 3 | Cualquiera con `openssl`/`sed` | Extraer certificado y clave de `api.config.yaml`. |
| 4 | Cualquiera con `openssl` | Convertir la clave a PKCS#8. |
| 5 | Cualquiera con `openssl` | Comprobar que la clave y el certificado son pareja. |
| 6 | Cualquiera | Preparar el certificado de confianza (servidor o CA). |
| 7 | Máquina del SOAR | Copiar los ficheros y proteger la clave. |
| 8 | Proyecto | Configurar `application.properties`. |

Los pasos 3 a 5 pueden hacerse en el propio servidor (Linux) o en Windows con **Git Bash**, que incluye `sed` y `openssl`. Los comandos se ejecutan en la carpeta donde está `api.config.yaml`.

### 6.3 Paso 1 — Comprobar que la API escucha en la red

En el servidor, en `server.config.yaml`, la sección `API` debe quedar así:

```yaml
API:
  bind_address: 0.0.0.0   # todas las interfaces; con 127.0.0.1 solo acepta conexiones locales
  bind_port: 8001         # puerto de la API gRPC → velociraptor.port
  bind_scheme: tcp
```

No hay que confundir los puertos del servidor:

| Sección | Puerto por defecto | Para qué |
|---|---|---|
| `API` | **8001** | API gRPC. **Es el que usa el SOAR.** |
| `GUI` | 8889 | Consola web (HTTPS). |
| `Frontend` | 8000 | Conexión de los clientes (endpoints). |
| `Monitoring` | 8003 | Métricas. |

Si se cambia `bind_address`, hay que reiniciar el servicio:

```bash
sudo systemctl restart velociraptor_server
```

Comprobaciones:

```bash
# En el servidor: el puerto debe aparecer como 0.0.0.0:8001 o *:8001
sudo ss -tlnp | grep 8001

# Desde la máquina del SOAR (Linux)
nc -zv 10.10.10.106 8001
```

```powershell
# Desde la máquina del SOAR (Windows)
Test-NetConnection 10.10.10.106 -Port 8001
```

Si el puerto escucha en el servidor pero no se llega desde el SOAR, hay un cortafuegos en medio (`ufw`, `firewalld` o el de la red).

### 6.4 Paso 2 — Generar el cliente de la API

**Se ejecuta en el servidor de Velociraptor**, porque necesita la clave privada de la CA, que solo está en `server.config.yaml`:

```bash
sudo velociraptor --config /etc/velociraptor/server.config.yaml \
     config api_client --name soar --role administrator,api api.config.yaml
```

(Ajustar la ruta de `server.config.yaml` a la instalación.)

Qué hace:

1. Lee la CA de `server.config.yaml`.
2. Crea una **clave privada nueva** y un **certificado** con `CN=soar`, firmado por la CA (válido un año).
3. Da de alta en Velociraptor el usuario `soar` con los roles indicados:
   - `api`: permite conectarse por la API gRPC.
   - `administrator`: incluye los permisos que necesita el artefacto `UEBA.SOAR.ManageEntity`, que ejecuta comandos (`execve` → EXECVE), escribe ficheros (`write_file` → FILESYSTEM_WRITE) y lanza colecciones en los clientes (`collect_client` → COLLECT_CLIENT). Si no se quiere dar `administrator`, hay que conceder esos permisos uno a uno.
4. Escribe todo en `api.config.yaml`:

```yaml
ca_certificate: |
  -----BEGIN CERTIFICATE-----
  ...                              ← certificado de la CA
  -----END CERTIFICATE-----
client_cert: |
  -----BEGIN CERTIFICATE-----
  ...                              ← certificado del cliente (CN=soar)
  -----END CERTIFICATE-----
client_private_key: |
  -----BEGIN RSA PRIVATE KEY-----
  ...                              ← clave privada del cliente (PKCS#1)
  -----END RSA PRIVATE KEY-----
api_connection_string: localhost:8001
name: soar
```

`api_connection_string` es solo orientativo (el generador suele poner `localhost`); la aplicación no lo lee, usa `velociraptor.host` y `velociraptor.port`.

Este fichero está pensado para los clientes oficiales de Velociraptor. La aplicación Java no lo lee: necesita cada pieza en un fichero PEM suelto. De ahí los pasos siguientes.

### 6.5 Paso 3 — Extraer el certificado y la clave

```bash
sed -n '/^client_cert:/,/END CERTIFICATE/p' api.config.yaml | sed '1d;s/^ *//' > api_client.crt
sed -n '/^client_private_key:/,/END RSA PRIVATE KEY/p' api.config.yaml | sed '1d;s/^ *//' > clave_rsa.pem
```

Qué hace cada parte:

- `sed -n '/^client_cert:/,/END CERTIFICATE/p'`: imprime solo las líneas desde `client_cert:` hasta la primera `END CERTIFICATE`.
- `sed '1d;s/^ *//'`: borra la primera línea (`client_cert: |`) y quita la sangría del YAML.

Resultado: `api_client.crt` empieza por `-----BEGIN CERTIFICATE-----` y `clave_rsa.pem` por `-----BEGIN RSA PRIVATE KEY-----`. También puede hacerse a mano copiando cada bloque sin los espacios iniciales.

Para comprobar el certificado:

```bash
openssl x509 -in api_client.crt -noout -subject -issuer -enddate
# subject=O=Velociraptor, CN=soar
# issuer=O=Velociraptor CA
# notAfter=...
```

### 6.6 Paso 4 — Convertir la clave a PKCS#8

```bash
openssl pkcs8 -topk8 -nocrypt -in clave_rsa.pem -out api_client.key
```

**No genera una clave nueva**: es la misma clave guardada con otra estructura.

- Velociraptor la guarda en **PKCS#1** (`-----BEGIN RSA PRIVATE KEY-----`).
- gRPC/Netty en Java solo lee **PKCS#8** (`-----BEGIN PRIVATE KEY-----`). Con PKCS#1 la aplicación no arranca.
- `-topk8` convierte a PKCS#8 y `-nocrypt` la deja sin contraseña (la aplicación no tiene dónde pedirla).

Después de convertirla, `clave_rsa.pem` ya no hace falta y debe borrarse.

### 6.7 Paso 5 — Comprobar que la clave y el certificado son pareja

```bash
openssl x509 -in api_client.crt -noout -modulus
openssl rsa  -in api_client.key -noout -modulus
```

Las dos salidas deben ser **idénticas**. Si no lo son, la clave no corresponde al certificado y el servidor rechazará la conexión.

### 6.8 Paso 6 — El certificado de confianza

El SOAR tiene que confiar en algo para validar al servidor. Hay dos opciones:

| Opción | Fichero | Ventaja | Inconveniente |
|---|---|---|---|
| Certificado del servidor | `servidor.crt` (`CN=VelociraptorServer`) | Es el que se usa ahora. | Caduca (el actual, el **12/05/2027**). Al renovarlo Velociraptor, el SOAR deja de conectar hasta que se sustituya. |
| **Certificado de la CA** (recomendado) | `velociraptor_ca.crt` (`O=Velociraptor CA`) | Vale para cualquier certificado que emita la CA, también los renovados. La CA actual caduca en 2036. | — |

Para extraer el de la CA:

```bash
sed -n '/^ca_certificate:/,/END CERTIFICATE/p' api.config.yaml | sed '1d;s/^ *//' > velociraptor_ca.crt
```

Ninguno de los dos es secreto, así que pueden ir dentro del proyecto. Actualmente `servidor.crt` está en `src/main/resources/integrations/velociraptor/certs/` y se carga desde el classpath. Para usar la CA, basta con dejar `velociraptor_ca.crt` en esa carpeta y cambiar `velociraptor.tls.trust-cert`.

El certificado del servidor está emitido para el nombre `VelociraptorServer`, no para su IP. Por eso el código indica ese nombre aparte (`velociraptor.tls.authority`, ver 6.11).

### 6.9 Paso 7 — Instalar los ficheros en la máquina del SOAR

```bash
# Desde la máquina donde se han preparado los ficheros
scp api_client.crt api_client.key usuario@maquina-soar:/etc/soar/velociraptor/

# En la máquina del SOAR: solo el usuario de la aplicación puede leer la clave
sudo chown usuario-soar /etc/soar/velociraptor/api_client.key
sudo chmod 600 /etc/soar/velociraptor/api_client.key
```

La ruta `/etc/soar/velociraptor/` es una propuesta; puede ser otra, siempre que coincida con `application.properties`. En Windows se usa una ruta como `C:/soar/velociraptor/`.

### 6.10 Paso 8 — `application.properties`

```properties
velociraptor.host=10.10.10.106
velociraptor.port=8001
velociraptor.ssl=true
velociraptor.tls.trust-cert=classpath:integrations/velociraptor/certs/servidor.crt
velociraptor.tls.client-cert=file:/etc/soar/velociraptor/api_client.crt
velociraptor.tls.client-key=file:/etc/soar/velociraptor/api_client.key
velociraptor.tls.authority=VelociraptorServer
```

| Propiedad | Por defecto | Significado |
|---|---|---|
| `velociraptor.host` | `localhost` | IP o nombre del servidor de Velociraptor. |
| `velociraptor.port` | `8001` | Puerto de la API (`API.bind_port`). **No** el 8889 de la consola web. |
| `velociraptor.ssl` | `true` | `true`: TLS mutuo. `false`: canal sin cifrar (solo para pruebas contra un servidor sin TLS; un Velociraptor real lo rechaza). |
| `velociraptor.tls.trust-cert` | — | Certificado en el que se confía para validar al servidor (6.8). |
| `velociraptor.tls.client-cert` | — | Certificado del cliente (`api_client.crt`). |
| `velociraptor.tls.client-key` | — | Clave del cliente en PKCS#8 (`api_client.key`). |
| `velociraptor.tls.authority` | `VelociraptorServer` | Nombre esperado en el certificado del servidor. |

Las rutas son recursos de Spring: admiten `classpath:` (dentro del jar) y `file:` (sistema de ficheros). **La clave siempre con `file:`**, fuera del jar y del repositorio. Como cualquier propiedad de Spring, se pueden sobrescribir en producción con variables de entorno (`VELOCIRAPTOR_TLS_CLIENT_KEY=...`) o con `--velociraptor.tls.client-key=...` al arrancar.

### 6.11 Cómo lo usa el código

[`VelociraptorConfig`](../VelociraptorConfig.java) crea el canal según `velociraptor.ssl`:

```java
ChannelCredentials creds = TlsChannelCredentials.newBuilder()
        .trustManager(trust)        // velociraptor.tls.trust-cert → valida al servidor
        .keyManager(cert, key)      // client-cert + client-key   → nos identifica ante el servidor
        .build();

ManagedChannel channel = Grpc.newChannelBuilderForAddress(host, port, creds)
        .overrideAuthority(authority)   // "VelociraptorServer": nos conectamos por IP,
        .build();                       // pero el certificado está emitido para ese nombre
```

- `TlsChannelCredentials` es la API estándar de gRPC para TLS; no hace falta ninguna dependencia aparte de `grpc-netty-shaded`, que ya está en el `pom.xml`.
- Si falta alguno de los tres ficheros, la aplicación **no arranca** y el mensaje indica qué propiedad revisar. Así el fallo aparece al desplegar y no a mitad de un proceso.
- Con `velociraptor.ssl=false` se usa `usePlaintext()` y se escribe un aviso en el log.

### 6.12 Protección de los secretos

- `api.config.yaml`, `clave_rsa.pem` y `api_client.key` permiten actuar en Velociraptor como el usuario `soar` (administrador). `server.config.yaml` contiene la clave de la CA, con la que se pueden crear certificados de cualquier usuario y suplantar al servidor ante los endpoints.
- Ninguno debe subirse al repositorio. En el `.gitignore` están excluidos:
  ```
  resources/api.config.yaml
  resources/api_client.crt
  resources/clave_rsa.pem
  resources/api_client.key
  resources/server.config.yaml
  ```
- Lo recomendable es no guardar `server.config.yaml` fuera del servidor y borrar `clave_rsa.pem` y `api.config.yaml` una vez instalados `api_client.crt` y `api_client.key`.

### 6.13 Caducidad y renovación

| Certificado | Caduca | Qué hacer |
|---|---|---|
| Cliente `soar` (`api_client.crt`) | 16/12/2027 | Repetir los pasos 2 a 7 y reiniciar la aplicación. |
| Servidor (`servidor.crt`) | 12/05/2027 | Si se confía en él, sustituirlo por el nuevo. Si se confía en la CA, no hay que hacer nada. |
| CA (`velociraptor_ca.crt`) | 09/05/2036 | — |

Para ver la fecha de cualquiera:

```bash
openssl x509 -in fichero.crt -noout -enddate
```

### 6.14 Problemas frecuentes

| Error | Causa probable |
|---|---|
| `UNAVAILABLE: Network closed for unknown reason` | Canal sin TLS (`velociraptor.ssl=false`) o puerto equivocado (p. ej. 8889 en vez de 8001). |
| `UNAVAILABLE: io exception` / `Connection refused` | La API no escucha en esa interfaz (`bind_address: 127.0.0.1`), puerto incorrecto o cortafuegos. |
| `No subject alternative names matching IP address` / error de nombre | Falta `velociraptor.tls.authority` o no coincide con el nombre del certificado del servidor. |
| `PKIX path building failed` / `unable to find valid certification path` | El certificado de confianza no es el del servidor ni el de su CA (p. ej. `servidor.crt` renovado). |
| `bad_certificate` / `certificate_unknown` en el handshake | El certificado de cliente no está firmado por la CA de este servidor, ha caducado o la clave no es su pareja. |
| Error al leer la clave (`Invalid PEM`, `not a valid PKCS#8`…) | La clave está en PKCS#1 (`BEGIN RSA PRIVATE KEY`): falta el paso 4. |
| `PERMISSION_DENIED` | El usuario `soar` no tiene los roles o permisos necesarios (paso 2). |
| `No se encuentra el fichero indicado en velociraptor.tls...` (al arrancar) | La ruta de la propiedad no existe en la máquina. |

---

## 7. Limitaciones conocidas

- **Solo se procesan los logs de la respuesta.** Las filas que devuelve la consulta (`VQLResponse.getResponse()`) se descartan, así que una operación de consulta que necesite datos tendría que ampliar `logServerResponses`.
- **No se fija `timeout` ni `max_wait`** en `VQLCollectorArgs`. Una consulta que no termine dejaría bloqueado el hilo que recorre el iterador.
- **`ManageEntity` sin probar del todo en el servidor.** La versión actual del artefacto (con `chain`, `<=` y la lista vacía inicial) falta por validar en Velociraptor, en especial la escritura del fichero con `write_file`. Si esa función no existiera, la alternativa es `copy(filename=JsonContent, accessor="data", dest=ServerFile)`.
- **`artifacts.path` en `application.properties`.** Su valor actual (`integrations\velociraptor\artifacts`) usa barras invertidas, que en un `.properties` son caracteres de escape. Además, `VqlQueries.newArtifact` lo trata como una ruta del sistema de ficheros, no del classpath. Conviene revisarlo antes de usar `sendNewArtefact`.

---

## Nota: consultas provisionales de `addUser` y `deleteUser`

Lo que hacen ahora `addUser` y `deleteUser` (escribir la consulta a `UEBA.SOAR.ManageEntity` directamente en `VqlService`) es **provisional y desaparecerá**. Se hizo así para probar cuanto antes la gestión de usuarios con ficheros, después de comprobar que los artefactos de los endpoints no pueden leer las tablas del servidor.

Lo que **se mantiene** es la filosofía de trabajo con la interfaz: los procesos y `VelociraptorClient` solo dependen de `VqlInterface`, y cada clase del paquete conserva su responsabilidad (§1.3). Cuando se sustituya esta solución provisional, los cambios quedarán dentro del paquete y no afectarán a quien usa la interfaz.

Mientras tanto:

- `VqlQueries.addUser()` y `VqlQueries.deleteUser()` siguen en el código, pero son de la versión anterior (tablas `Server.<ev>` con `add_server_table`/`remove_server_table`) y no se usan.
- En `VqlService` se conservan comentadas las versiones anteriores de `addUser` y `deleteUser`.
- Los comentarios Javadoc de `VqlInterface.deleteUser` y de `VelociraptorClient.changeLogLevel4User` hablan todavía de la tabla `Server.<ev>`.
