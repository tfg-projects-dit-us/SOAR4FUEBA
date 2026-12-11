![GitHub top Language](https://img.shields.io/github/languages/top/tfg-projects-dit-us/SOAR4FUEBA)
![GitHub forks](https://img.shields.io/github/forks/tfg-projects-dit-us/SOAR4FUEBA?style=social)
![GitHub contributors](https://img.shields.io/github/contributors/tfg-projects-dit-us/SOAR4FUEBA)
![GitHub Repo stars](https://img.shields.io/github/stars/tfg-projects-dit-us/SOAR4FUEBA?style=social)
![GitHub repo size](https://img.shields.io/github/repo-size/tfg-projects-dit-us/SOAR4FUEBA)
![GitHub watchers](https://img.shields.io/github/watchers/tfg-projects-dit-us/SOAR4FUEBA)


# SOAR4FUEBA

## Introducción
El proyecto SOAR4FUEBA es una solución para la Orquestación, automatización y respuesta de seguridad (SOAR) que utiliza los estándares del OMG (BPMN y DMN) para la orquestación y automatización de procesos de seguridad en una organización. 

Está desarrollada en el marco del proyecto de investigación PID2024-155581OB-C21 – Forensic UEBA: Detección temprana de ciberataques con custodia forense de evidencias digitales en entornos corporativos (FUEBA+)

## Estándares utilizados

### OpenC2

Las tareas de servicio que requieran la ejecución de comandos en máquinas remotas utilizarán el estándar openc2 para comandar las instrucciones. Se reutiliza el código disponible en https://github.com/oasis-open/openc2-lycan-java, para ello se ha creado el fork https://github.com/tfg-projects-dit-us/openc2-lycan-java, donde se actualiza la versión de java y otras librerías.
Dado que este proyecto no está en los repositorios abiertos de maven es necesario clonarlo de https://github.com/tfg-projects-dit-us/openc2-lycan-java e instalarlo en el repositorio maven central con el comando
 
    ```
    mvn clean install    
    ```
A partir de ese momento podrá incluir la dependencia en su proyecto usando 

    ```
    <dependency>
      <groupId>org.oasis.openc2</groupId>
      <artifactId>lycan</artifactId>
      <version>1.0.0</version>
    </dependency>
    
    ```
    En este proyecto esa dependencia ya está incluida, por lo que no es necesario modificar el pom

### BPMN y DMN
Los procesos se especifican usando la notación formal BPMN
Las reglas se especifican usando la notación formal DMN

### OCSF
Los mensajes de seguridad que se envían y reciben por Kafka siguen el estándar [OCSF](https://ocsf.io) (*Open Cybersecurity Schema Framework*). Las clases Java de los mensajes se generan en el build a partir de los esquemas oficiales, y los mensajes se pueden validar contra esos esquemas al ejecutar. Se explica en [ocsf.md](ocsf.md) y en el apartado [Ejecución](#ejecución).

## Versión inicial

La versión inicial ha sido creada usando el arquetipo org.kie.kogito.kogito-springboot-archetype - 1.10.0.Final. Se ha incluido la dependencia de la librería para la gestión de openC2, que debe ser instalada previamente (como se indica en el apartado openC2)

## Actualización del **24 de noviembre de 2026**
### Migración del proyecto a versiones actuales de los frameworks utilizados

| Componente  | Versión anterior | Versión nueva |
|-------------|------------------|---------------|
| Java        | 11               | 21            |
| Spring Boot | 2.3.10.RELEASE   | 3.5.10        |
| Kogito      | 1.10.0.Final     | 10.2.0 (Apache KIE) |

> Inicialmente se migró a Kogito 10.0.0 con Spring Boot 3.2.10. Después se subió a Kogito 10.2.0 con Spring Boot 3.5.10, la versión de Spring Boot con la que está construido Kogito 10.2.0. Así el motor queda alineado con la versión 10.2.0 de la extensión de VS Code *Apache KIE BPMN Editor* que se usa para modelar los procesos.

Cambios realizados:

- Se importa el BOM `org.kie.kogito:kogito-spring-boot-bom` en `dependencyManagement` para gestionar las versiones de Kogito.
- Se sustituye el antiguo `org.kie.kogito:kogito-springboot-starter`, que ya no existe en Kogito 10, por `org.jbpm:jbpm-with-drools-spring-boot-starter`. Este starter incluye el soporte de procesos (BPMN), decisiones (DMN), reglas (DRL) y predicciones (PMML).
- Se añade la dependencia `spring-boot-starter-webflux`.
- Desde Kogito 10.2.0, el `kogito-maven-plugin` ya no se engancha automáticamente al ciclo de vida de Maven. Por eso se declara explícitamente su goal `generateModel`, que se ejecuta en la fase `process-classes`. Sin él no se genera el código de los procesos y decisiones, y la aplicación no arranca (falta el bean `ConfigBean`).

### Se añade Kafka

Los procesos pueden recibir y enviar eventos a través de Kafka.

Dependencias añadidas:

| Dependencia | Versión | Gestionada por |
|-------------|---------|----------------|
| `org.kie:kie-addons-springboot-messaging` | 10.2.0 | `kogito-spring-boot-bom` |
| `org.springframework.kafka:spring-kafka` | 3.3.12 (kafka-clients 3.9.1) | `spring-boot-starter-parent` |

- El addon `kie-addons-springboot-messaging` conecta los eventos de mensaje BPMN con Kafka. Los eventos de recepción (inicio o intermedio) consumen de un topic y los eventos de envío (intermedio o fin) publican en un topic. Los eventos se intercambian en formato [CloudEvents](https://cloudevents.io/).
- La versión de `spring-kafka` no se fija en el pom, sino que la gestiona Spring Boot. Así se garantiza la compatibilidad con Spring y Kogito. Forzar un cliente Kafka 4.x podría provocar errores al ejecutar. El cliente 3.9 funciona con brokers Kafka modernos, incluido Kafka 4.x con KRaft.

Configuración en `src/main/resources/application.properties`:

```properties
spring.kafka.bootstrap-servers=${KAFKA_BOOTSTRAP_SERVERS:localhost:9092}
spring.kafka.consumer.group-id=soar4fueba
spring.kafka.consumer.auto-offset-reset=earliest
```

- La dirección del broker se puede cambiar con la variable de entorno `KAFKA_BOOTSTRAP_SERVERS`.
- El `group-id` es obligatorio: sin él la aplicación no arranca.
- Por defecto, los mensajes se reciben del topic `kogito_incoming_stream` y se publican en `kogito_outgoing_stream`. Para asignar un topic concreto a cada mensaje BPMN:

```properties
kogito.addon.cloudevents.kafka.kogito_incoming_stream.<NombreMensaje>=<topic>
kogito.addon.cloudevents.kafka.kogito_outgoing_stream.<NombreMensaje>=<topic>
```

En los tests (`src/test/resources/application.properties`) se desactiva el arranque de los consumidores (`spring.kafka.listener.auto-startup=false`), de modo que las pruebas no necesitan un broker Kafka en ejecución.

### Seguridad (usuarios y tareas humanas)

La API REST exige autenticación (HTTP Basic con `spring-boot-starter-security`), excepto `/actuator/health`. Kogito toma de Spring Security el usuario y sus grupos (`kogito.security.auth.enabled=true`), y con esa identidad decide qué tareas humanas puede ver, reclamar o completar cada uno: los grupos del usuario deben coincidir con los `GroupId` de la tarea en el BPMN.

De momento los usuarios son **de prueba** y se definen en `application.properties`:

```properties
soar.security.users.analista.password={noop}analista
soar.security.users.analista.groups=soc
```

```sh
curl -u analista:analista http://localhost:8080/usertasks/instance
```

Los parámetros `?user=&group=` solo sirven para actuar en nombre de otro si el usuario autenticado tiene un grupo de `kogito.security.auth.impersonation.allowed-for-roles` (por defecto `admin`). Para conectar un proveedor de identidad real (Keycloak/OIDC, LDAP...) basta con cambiar [SeguridadConfig](src/main/java/us/dit/ueba/soar/security/SeguridadConfig.java).

### Consola SOC (gestión de tareas humanas)

Interfaz web para los analistas del grupo `soc`, en http://localhost:8080/soc/. Tras identificarse, el usuario puede:

- ver sus tareas **pendientes** (las de sus grupos, libres o reclamadas) y las **terminadas**, filtrarlas (todas, sin asignar, mías) y buscar en ellas. La lista se refresca cada 15 segundos;
- **consultar** una tarea: la incidencia, los datos de la tarea y las variables de la instancia del proceso;
- **reclamarla** (o liberarla), **ejecutarla** rellenando su resultado (se puede guardar como borrador) y **cerrarla** (completarla). El formulario se construye a partir de las variables de salida de la tarea en el BPMN, así que sirve para cualquier tarea humana sin tocar la página.

Piezas:

| Pieza | Función |
|-------|---------|
| [soc/index.html, app.js, styles.css](src/main/resources/META-INF/resources/soc) | Página (HTML + JavaScript sin dependencias externas) |
| [TareasSocController](src/main/java/us/dit/ueba/soar/gui/TareasSocController.java) | API REST `/soc/api` sobre el `UserTaskService` de Kogito |
| [HistorialTareas](src/main/java/us/dit/ueba/soar/gui/HistorialTareas.java) | Guarda las tareas terminadas, porque Kogito las borra al terminar |

API (`/soc/api`, con la identidad del usuario autenticado):

| Método y ruta | Descripción |
|---------------|-------------|
| `GET /yo` | Usuario y grupos |
| `GET /tareas?estado=pendientes\|terminadas` | Lista de tareas |
| `GET /tareas/{id}` | Detalle: tarea, transiciones permitidas, campos del formulario y variables del proceso |
| `POST /tareas/{id}/{claim\|release\|complete\|skip}` | Transición; en `complete` el cuerpo lleva las salidas (`{"resuelta": true}`) |
| `PUT /tareas/{id}/salidas` | Guarda el resultado sin completar la tarea |

Notas:

- La página es pública, pero la API exige autenticación. La página envía las credenciales por HTTP Basic en cada petición y las guarda en `sessionStorage` hasta que se cierra la pestaña o se pulsa *Salir*. Al cambiar a un proveedor de identidad real habría que adaptar el acceso de [app.js](src/main/resources/META-INF/resources/soc/app.js).
- **El histórico de tareas terminadas está en memoria**: se pierde al reiniciar y guarda como mucho `soar.gui.historial.maximo` tareas (1000 por defecto).
- Para que el analista vea la incidencia al revisar la tarea, `Revisar-incidencia` recibe ahora la variable `incidencia` como dato de entrada en [gestion-incidente.bpmn2](src/main/resources/gestion-incidente.bpmn2).

## Ejecución

Para compilar y arrancar la aplicación:

```sh
mvn clean package spring-boot:run
```

Para tener el bróker de kafka activo se puede usar la imagen de docker https://hub.docker.com/r/apache/kafka

### Esquemas OCSF: no hay que ejecutar nada antes

Los POJO para la gestión de mensajes ocsf se generan a partir de los esquemas, que están disponibles online y se descargan dinámicamente, según la configuración en application.properties (sólo los esquemas que se necesitan)

Los esquemas OCSF se preparan con el script [src/codegen/ocsf-schemas.groovy](src/codegen/ocsf-schemas.groovy), pero **no hay que lanzarlo a mano**. Maven lo ejecuta solo en la fase `generate-sources`, que forma parte de `compile`, `test` y `package`. Cada build hace lo siguiente, en orden:

1. **`generate-sources`:** el script lee `ocsf.classes` de `application.properties` y descarga de https://schema.ocsf.io el esquema de las clases que no estén ya en `src/main/resources/ocsf/schema/classes/`. Después, jsonschema2pojo genera las clases Java (`DetectionFinding`, `IncidentFinding`...) en `target/generated-sources/jsonschema2pojo`. ¡¡OJO, estas clases están en target, no en el código fuente del proyecto, porque se generan dinámicamente!!
2. **`compile`:** se compila el código del proyecto junto con esas clases generadas.
3. **`process-classes`:** Kogito genera el código de los procesos BPMN y las decisiones DMN.
4. **`test` y `package`:** se ejecutan los tests y se empaqueta el jar.

Algunas consecuencias prácticas:

- **`clean` no borra los esquemas.** Los esquemas descargados están en `src/` y se guardan en git. `clean` solo borra `target/`, así que en cada build únicamente se regeneran las clases Java, lo que es rápido y no necesita red.
- **Hace falta conexión a Internet solo al descargar un esquema.** Eso ocurre la primera vez que se añade una clase a `ocsf.classes` o al forzar la actualización. El servidor tarda alrededor de un minuto por clase; las descargas se hacen en paralelo y el build muestra su progreso con mensajes `[OCSF]`.
- **Sin conexión se puede compilar con `-o`** (`mvn -o clean package`) siempre que los esquemas ya estén descargados. Si falta alguno, el build falla e indica cuál.
- **Para actualizar todos los esquemas** a la versión que publica ahora el servidor OCSF:

    ```sh
    mvn clean package -Docsf.refresh=true
    ```

    Revisa los cambios con `git diff src/main/resources/ocsf` antes de subirlos: una versión nueva de OCSF puede renombrar o eliminar atributos.

- **Para generar solo las clases OCSF (POJOS)**, sin compilar el resto ni ejecutar los tests: `mvn generate-sources`.
- **Si el IDE no reconoce las clases generadas** (`package us.dit.ueba.soar.ocsf does not exist`), ejecuta `mvn compile` y recarga el proyecto. En VS Code: *Java: Clean Java Language Server Workspace*.

Más detalles sobre OCSF en el proyecto en [ocsf.md](ocsf.md).

## Cliente Velociraptor

[VelociraptorClient](src/main/java/us/dit/ueba/soar/services/wih/VelociraptorClient.java) será la implementación de tareas de servicio de los procesos que actúan sobre los equipos a través de un servidor [Velociraptor](https://docs.velociraptor.app/). Por ejemplo, para cambiar el nivel de log de un usuario. Velociraptor ofrece una API **gRPC** para automatizar el servidor, con la que se lanzan consultas VQL. El cliente Java de esa API (los *stubs* o clases proxy) se genera a partir de su definición de interfaz.

### Definición de la interfaz

- **En el proyecto:** [src/main/proto/api.proto](src/main/proto/api.proto). Es un subconjunto del fichero oficial que contiene solo los mensajes y RPCs que usa el cliente.
- **Definición oficial:** [api/proto/api.proto en el repositorio de Velociraptor](https://github.com/Velocidex/velociraptor/blob/master/api/proto/api.proto).
- **Documentación de la API de Velociraptor:** [Server API](https://docs.velociraptor.app/docs/server_automation/server_api/).

Al modificar `api.proto` hay que respetar dos cosas:

- **El `package` (`proto`) y el nombre del servicio (`API`) deben ser los del fichero oficial.** Forman parte de la ruta de cada llamada (`/proto.API/Query`). Si no coinciden, el servidor responde `UNIMPLEMENTED`. El paquete Java se elige con `option java_package` (`us.dit.ueba.soar.integrations.velociraptor`), sin tocar el `package`.
- **Los números de campo (`= 1`, `= 2`...) deben coincidir con los oficiales**, porque son lo que viaja por la red. Se pueden quitar mensajes, campos o RPCs que no se usen, pero no renumerarlos.

El servicio expone tres RPCs:

| RPC | Petición → respuesta | Uso |
|---|---|---|
| `Query` | `VQLCollectorArgs` → *stream* de `VQLResponse` | Lanza una o varias consultas VQL. El servidor devuelve las filas por lotes, en JSON, en el campo `Response` de cada `VQLResponse`, y sus mensajes de log en `log` |
| `VFSGetBuffer` | `VFSFileBuffer` → `VFSFileBuffer` | Lee un fragmento de un fichero del VFS de un cliente |
| `PushEvents` | `PushEventRequest` → `Empty` | Envía eventos (JSONL) a un artefacto del servidor |

### Generación de las clases (no hay que ejecutar nada a mano)

Como con los POJOs de OCSF, las clases se generan en cada build durante la fase `generate-sources`. Lo hace el plugin [protobuf-maven-plugin](https://www.xolstice.org/protobuf-maven-plugin/) del [pom.xml](pom.xml), que procesa todos los `.proto` de `src/main/proto/`:

1. Descarga el compilador `protoc` y el plugin `protoc-gen-grpc-java` adecuados para el sistema operativo. La extensión `os-maven-plugin` detecta el sistema operativo.
2. El goal `compile` genera las clases de los mensajes en `target/generated-sources/protobuf/java`.
3. El goal `compile-custom` genera los stubs del servicio en `target/generated-sources/protobuf/grpc-java`.

Comandos útiles:

```sh
# Generar solo las clases (mensajes y stubs), sin compilar el resto
mvn generate-sources

# Generar y compilar
mvn compile
```

¡¡OJO, igual que las de OCSF, estas clases están en `target` y no en el código fuente, porque se generan en cada build!! Si el IDE no las reconoce, ejecuta `mvn compile` y recarga el proyecto. En VS Code: *Java: Clean Java Language Server Workspace*.

### Clases generadas

Todas están en el paquete `us.dit.ueba.soar.integrations.velociraptor`:

| Clase | Qué es |
|---|---|
| `APIGrpc` | Punto de entrada del cliente. Crea los stubs: `newBlockingStub(channel)` (síncrono; `query(...)` devuelve un `Iterator<VQLResponse>`), `newStub(channel)` (asíncrono, con `StreamObserver`) y `newFutureStub(channel)` (no admite RPCs con *stream*, como `Query`). `APIGrpc.SERVICE_NAME` vale `proto.API` |
| `VQLCollectorArgs`, `VQLRequest`, `VQLEnv` | Petición de `Query`: consultas VQL, variables de entorno, límites y *timeout* |
| `VQLResponse`, `VQLTypeMap` | Cada lote de resultados de `Query`: filas en JSON, columnas, tipos y log |
| `VFSFileBuffer` | Petición y respuesta de `VFSGetBuffer` |
| `PushEventRequest` | Petición de `PushEvents` |
| `*OrBuilder` | Interfaces de solo lectura comunes a cada mensaje y su `Builder` |
| `Api` | Descriptor del fichero `api.proto`. Normalmente no se usa directamente |

Los mensajes son inmutables y se crean con su *builder*:

```java
VQLCollectorArgs args = VQLCollectorArgs.newBuilder()
        .addQuery(VQLRequest.newBuilder().setName("soar").setVQL("SELECT * FROM info()"))
        .setTimeout(30)
        .build();
APIGrpc.newBlockingStub(channel).withDeadlineAfter(60, TimeUnit.SECONDS).query(args)
        .forEachRemaining(r -> System.out.println(r.getResponse()));
```

Más información sobre el código Java que genera gRPC en [gRPC Java: Basics tutorial](https://grpc.io/docs/languages/java/basics/).

### Versiones de gRPC y protobuf

El BOM de Kogito ya gestiona las librerías de gRPC (`grpc-netty-shaded`, `grpc-protobuf`, `grpc-stub`) y `protobuf-java`, así que en el pom se declaran sin versión. Las propiedades `grpc.version` y `protobuf.version` del pom solo fijan las versiones de `protoc` y de `protoc-gen-grpc-java`, y **deben coincidir con las del BOM**, porque el código generado tiene que corresponder con las librerías que se usan en ejecución. Al actualizar Kogito hay que comprobarlas:

```sh
mvn help:effective-pom -Doutput=effective-pom.xml
# buscar io.grpc y com.google.protobuf en effective-pom.xml
```

### Conexión con el servidor

La API gRPC de Velociraptor exige TLS mutuo (mTLS), con un certificado de cliente emitido por el propio servidor. Para obtenerlo, en el servidor:

```sh
velociraptor --config server.config.yaml config api_client --name soar --role administrator api.config.yaml
```

El fichero `api.config.yaml` contiene la CA (`ca_certificate`), el certificado y la clave del cliente (`client_cert`, `client_private_key`) y la dirección de la API (`api_connection_string`, puerto 8001 por defecto). Para usarlos desde Java:

- Guarda cada uno en un fichero PEM. **No los subas a git.**
- Netty necesita la clave en formato PKCS#8, y Velociraptor la genera en PKCS#1 (`BEGIN RSA PRIVATE KEY`). Para convertirla: `openssl pkcs8 -topk8 -nocrypt -in client.key -out client.pk8.key`.
- El certificado del servidor está emitido para el nombre `VelociraptorServer`, no para su host. Por eso el canal debe usar `overrideAuthority("VelociraptorServer")`.

**Ojo: por ahora la conexión no usa TLS.** [VelociraptorConfig](src/main/java/us/dit/ueba/soar/integrations/velociraptor/VelociraptorConfig.java) crea el canal con `usePlaintext()` hacia `velociraptor.host`:`velociraptor.port`. Para conectar con un servidor real hay que cambiarlo para que use los PEM anteriores (`TlsChannelCredentials` con `trustManager`, `keyManager` y `overrideAuthority("VelociraptorServer")`).

### Qué hace el cliente

`VelociraptorClient` no habla directamente con la API gRPC. Delega en [VqlService](src/main/java/us/dit/ueba/soar/integrations/velociraptor/vql/VqlService.java), que prepara las consultas VQL y las envía por el canal que crea [VelociraptorConfig](src/main/java/us/dit/ueba/soar/integrations/velociraptor/VelociraptorConfig.java) (`velociraptor.host` y `velociraptor.port`). Las operaciones de `VqlService` se describen en [su README](src/main/java/us/dit/ueba/soar/integrations/velociraptor/vql/README.md).

`VelociraptorClient.changeLogLevel4User(level, user)` cambia el nivel de vigilancia del usuario en **todos los artefactos desplegados**, es decir, en cada tipo de evidencia `<ev>` de `ueba.evidences` (artefacto `UEBA.SOAR.<ev>`):

1. `deleteUser(<ev>, user)`: retira al usuario de la tabla `Server.<ev>`.
2. `addUser(<ev>, user, level)`: lo vuelve a añadir con el nuevo nivel.

Se retira primero porque `add_server_table` añade una fila más, y el usuario quedaría repetido con los dos niveles. El nivel debe ser uno de `ueba.user.vigilancelevels` (`STANDARD`, `SUSPICIOUS`, `CRITICAL`). Si no lo es, `VqlService` usa `STANDARD`.

## Pruebas

La versión inicial, generada a través del arquetipo incluye algunos procesos de test que permiten verificar si la aplicación funciona adecuadamente, por ahora se han manenido

```sh
curl -d '{}' -H "Content-Type: application/json" -X POST http://localhost:8080/greetings
                                                             
```

Se debe ver "Hello World" en el terminal de ejecución de la aplicación.

Se proporcionan ejemplos de activos Kogito; la documentación swagger generada y los test unidad pueden ser útiles para entender el funcionamiento, por eso se mantiene.

## Desarrollo

Los activos (procesos, reglas, decisiones) se deben añadir en el paquete src/main/resources.

El código java (data model, utilities, services) en src/main/java.

A continuación construye y ejecuta
```
mvn clean spring-boot:run
```


## Documentación OpenAPI (Swagger)
[Especificación en swagger.io](https://swagger.io/docs/specification/about/)

Consultar la [definición OpenAPI](http://localhost:8080/v3/api-docs) - que se genera automáticamente y ya está incluida en el servicio. 

Puede usar alguna herramienta para la visualización de OpenAPI de forma más sencilla, como [Swagger UI](https://editor.swagger.io).

Se pueden crear clientes para interaccionar con el servicio usando esta definición OpenAPI

## Estado actual (4/12/2026)
Actualmente el proyecto presenta el adamiaje para desarrollar los procesos de interés y que estos reaccionen a eventos cloud que porten mensajes ocsf, pudiendo luego convertirlos a pojos fácilmente manejables.

Se ha creado un proceso demo, mostrado en la figura, que se instancia al recibir un tipo de mensaje ocsf específico (en este caso un DetectionFinding).

![Proceso demo gestion-incidente con decisión](resources/procesodemo2.png)

* El proceso recibe el mensaje como el POJO Detection Finding.

* Decisiones detection enlaza con un DMN ejemplo que tiene una tabla de decisión que incluye la mayoría de los campos de interés de detection finding, es sólo una demo para ver el potencial.

* Trace llama a ProcessLogger y muestra por pantalla algunas variables del proceso para verificar que la decisión ha funcionado

* Ajustar Logs llama a LogsService y simplemente muestra algunos campos. Aquí en esta tarea es donde habrá que conectar el productor openc2 (o directamente el cliente grpc de velociraptor en las primeras pruebas)

* Se crea una tarea humana de revisión, que se "recreará" mientras que no se elija la opción de inicidencia resuelta

Una sencilla interfaz gráfica permite ejecutar las tareas humanas que se generan durante el proceso.

También está disponible un proceso más sencillo que no incluye tabla de decisión
![Proceso demo gestion-incidente con decisión](resources/procesodemo.png)

Con la variable de configuración ```soar.procesos.activos``` de application properties se puede decidir qué procesos están disponibles, por ejemplo con ```soar.procesos.activos=gestion_incidente_v2``` solamente el proceso gestion_incidente_v2 está disponible

## Pendiente

SOAR debe persistir el estado de cada finding y gestionar su ciclo de vida.
Debe escalar los detection_finding a incident_finding cuando sea necesario, gestionando su ciclo de vida.
Actualmente un evento no válido deja la instancia colgada. No pasa a estado de error: queda activa y detenida en "Ajustar logs" para siempre, sin crear la tarea del SOC. Para que termine de forma ordenada habría que añadir en el BPMN un evento de error de borde en "Ajustar logs" que capture la excepción y lleve a un fin alternativo. 

