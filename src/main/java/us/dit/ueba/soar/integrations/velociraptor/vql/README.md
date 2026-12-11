# Paquete `vql`: peticiones a Velociraptor

Este paquete envía peticiones a Velociraptor desde el consumer: registrar un artefacto de evidencia, activar su monitorización y añadir o retirar usuarios vigilados.

En todos los casos la petición es una **consulta VQL** (el lenguaje de consultas de Velociraptor). Se envía por **gRPC** al método `Query` de la API del servidor. El paquete no implementa la comunicación gRPC: la delega en clases generadas automáticamente. Lo que aporta es **qué consulta enviar, con qué variables y cómo**.

---

## 1. Las piezas

Las clases que intervienen son de dos tipos: las **generadas** a partir del contrato gRPC y las **escritas en este proyecto**.

### 1.1 Clases generadas (gRPC / Protocol Buffers)

Se generan al compilar (`mvn generate-sources`) a partir de [`src/main/proto/api.proto`](../../../../../../../../proto/api.proto) y se escriben en `target/generated-sources/protobuf/`, paquete `us.dit.ueba.openc2consumer.integrations.velociraptor.proto`. **No se editan a mano**: si hay que cambiar algo, se cambia el `.proto`. Los detalles de la generación están en [`grpc.md`](../../../../../../../../../../grpc.md).

| Clase | Generada por | Qué representa |
|---|---|---|
| `Api.VQLCollectorArgs` | `protoc` | **La petición completa**: una o varias consultas y sus variables. También admite límites (`timeout`, `max_row`, `max_wait`, `ops_per_second`, `org_id`), que este proyecto no usa. |
| `Api.VQLRequest` | `protoc` | **Una consulta**: un nombre (`Name`) y el texto VQL (`VQL`). |
| `Api.VQLEnv` | `protoc` | **Una variable**: par `key`/`value`. Dentro de la consulta VQL se usa como una variable más, por su nombre. |
| `Api.VQLResponse` | `protoc` | **Un fragmento de respuesta**. El servidor envía varios: filas en JSON (`Response`), columnas, mensajes de log (`log`), etc. |
| `APIGrpc` | `protoc-gen-grpc-java` | Punto de entrada del servicio `proto.API`. Fabrica los stubs (`newBlockingStub`, `newStub`). |
| `APIGrpc.APIBlockingStub` | `protoc-gen-grpc-java` | **Cliente síncrono**. `query(VQLCollectorArgs)` devuelve un `Iterator<VQLResponse>` (*server streaming*). |

Los mensajes de Protocol Buffers son **inmutables** y se construyen con `newBuilder()…build()`.

### 1.2 Clases del proyecto

**En este paquete (`vql`):**

| Clase | Papel |
|---|---|
| `VqlInterface` | **Contrato** de las operaciones que el resto del consumer puede pedir a Velociraptor. No sabe nada de gRPC ni de VQL. |
| `VqlService` | **Orquestador** (`@Service("vqlService")`). Implementa `VqlInterface`: valida los datos, obtiene la consulta, construye la petición, la envía y procesa las respuestas. Es la única clase que habla con el stub gRPC. |
| `VqlQueries` | **Catálogo de consultas**. Devuelve el texto VQL de cada operación. No envía nada ni conoce gRPC. Las consultas fijas están en el código; la de registro de artefacto se lee de un fichero `.artifact`. |
| `ArgsBuilder` | **Constructor de peticiones** (patrón *Builder*). Junta texto VQL, nombre y variables en un `VQLCollectorArgs`. Oculta los builders de Protocol Buffers. |

**Fuera del paquete, pero necesarias:**

| Clase | Papel |
|---|---|
| `velociraptor.VelociraptorConfig` | Crea el `ManagedChannel` (host/puerto) y el `APIBlockingStub` como beans de Spring. Se activa con cualquier perfil distinto de `test`. |
| `velociraptor.config.EvidenceTypes` | Lista de evidencias admitidas (`ueba.evidences`), en minúsculas. |
| `velociraptor.config.VigilanceLevels` | Lista de niveles de vigilancia admitidos (`ueba.user.vigilancelevels`), en mayúsculas. |

### 1.3 La filosofía

Cada clase tiene una sola responsabilidad y depende solo de lo imprescindible:

- **Qué se pide**: `VqlInterface`, en términos de negocio (evidencia, usuario, nivel).
- **Qué VQL lo hace**: `VqlQueries`, solo texto.
- **Cómo se empaqueta**: `ArgsBuilder`, de texto y variables a mensaje protobuf.
- **Cómo se envía y qué se hace con la respuesta**: `VqlService`, junto con el stub gRPC.

Las consultas VQL son **plantillas con variables**: los datos concretos (usuario, tabla, artefacto) no se pegan al texto, sino que viajan como `VQLEnv`. Así el texto VQL es fijo y reutilizable.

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

- **`Proyecto_vql`** y **`Proyecto_config`** son código de este proyecto. **`Generado_gRPC`** son las clases que produce el compilador a partir de `api.proto`.
- `VqlService` es la única clase que toca el stub gRPC. Las demás clases del paquete no dependen de la red.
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
2. **Obtener el texto VQL** de `VqlQueries`. Es una plantilla que usa variables (`TableName`, `TargetUser`…) sin conocer sus valores.
3. **Construir la petición** con `ArgsBuilder`:
   ```java
   VQLCollectorArgs args = new ArgsBuilder(query)          // texto VQL
           .setName(type + "_openc2_soar_add_user")        // nombre de la consulta
           .setVariable("TableName", "Server." + type)     // variables → VQLEnv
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
    actor C as Cliente (consumer)
    participant S as VqlService
    participant Q as VqlQueries
    participant B as ArgsBuilder
    participant G as APIBlockingStub<br/>(generado)
    participant V as Servidor Velociraptor

    C->>S: addUser("userlogon", "alice", "CRITICAL")
    S->>S: validatedEvidenceType("userlogon")<br/>isValidVigilanceLevel("CRITICAL")
    S->>Q: addUser()
    Q-->>S: texto VQL (plantilla)
    S->>B: new ArgsBuilder(vql)
    S->>B: setName("userlogon_openc2_soar_add_user")
    S->>B: setVariable("TableName", "Server.userlogon")
    S->>B: setVariable("TargetUser", "alice")
    S->>B: setVariable("TargetLevel", "CRITICAL")
    S->>B: buildArgs()
    B-->>S: VQLCollectorArgs
    S->>G: query(args)
    G->>V: gRPC /proto.API/Query
    loop server streaming
        V-->>G: VQLResponse
        G-->>S: iterator.next()
        S->>S: log.info(response.getLog())
    end
    S-->>C: (fin; o RuntimeException si falla)
```

### 3.2 Qué pasa en el servidor

Velociraptor recibe el `VQLCollectorArgs` y **define cada `VQLEnv` como variable** antes de ejecutar el texto VQL. Por eso la plantilla puede usar los nombres directamente:

```sql
SELECT add_server_table(
    name = TableName,                 -- VQLEnv "TableName"  = "Server.userlogon"
    row = dict(
        Username = TargetUser,        -- VQLEnv "TargetUser" = "alice"
        VigilanceLevel = get(item = scope(), field = 'TargetLevel', default = 'STANDARD')
    )
) FROM scope()
```

---

## 4. Operaciones disponibles

| Método de `VqlService` | VQL (`VqlQueries`) | Nombre de la consulta | Variables (`VQLEnv`) |
|---|---|---|---|
| `sendNewArtefact(ev)` | `newArtifact(ev, artifactsPath)`: lee `<artifacts.path>/<ev>.artifact` | `<ev>_openc2_soar_new_artefact` | — |
| `startMonitoring(ev)` | `startMonitoring()` | `<ev>_openc2_soar_start_monitoring` | `ArtifactName = UEBA.SOAR.<ev>` |
| `addUser(ev, user[, nivel])` | `addUser()` | `<ev>_openc2_soar_add_user` | `TableName = Server.<ev>`, `TargetUser`, `TargetLevel` |
| `deleteUser(ev, user)` | `deleteUser()` | `<ev>_openc2_soar_delete_user` | `TableName = Server.<ev>`, `TargetUser` |

Convenciones de nombres que relacionan las piezas para una evidencia `<ev>`:

- Fichero de definición: `<artifacts.path>/<ev>.artifact` (registra el artefacto `UEBA.SOAR.<ev>`).
- Artefacto de cliente en Velociraptor: `UEBA.SOAR.<ev>`.
- Tabla de usuarios vigilados en el servidor: `Server.<ev>`. El artefacto la consulta para filtrar y decidir el nivel de detalle.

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
4. **Test** en `VqlServiceTest`: con el `APIBlockingStub` simulado, comprueba el nombre, el texto y las variables del `VQLCollectorArgs` enviado.

---

## 6. Limitaciones conocidas

- **Solo se procesan los logs de la respuesta.** Las filas que devuelve la consulta (`VQLResponse.getResponse()`) se descartan, así que una operación de consulta que necesite datos tendría que ampliar `logServerResponses`.
- **`deleteUser` concatena el usuario en una cadena VQL** (`"Username = '" + TargetUser + "'"`). Un nombre que contenga `'` rompería la condición. Conviene validar o escapar el nombre de usuario.
- **No se fija `timeout` ni `max_wait`** en `VQLCollectorArgs`. Una consulta que no termine dejaría bloqueado el hilo que recorre el iterador.
- **Canal sin TLS.** `VelociraptorConfig` usa `usePlaintext()`, pero un servidor Velociraptor real exige TLS mutuo (ver `grpc.md`).
