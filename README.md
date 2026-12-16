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

En el estado actual de desarrollo aún no se ha introducido, y los servicios que comandan mandan artefactos velociraptor (lo que deberá cambiar en futuras implementaciones para que soar sea realmente independiente de las tecnologías disponibles en los dispositivos comandados)

### BPMN y DMN
Los procesos se especifican usando la notación formal BPMN
Las reglas se especifican usando la notación formal DMN

### OCSF
Los mensajes de seguridad que se envían y reciben por Kafka siguen el estándar [OCSF](https://ocsf.io) (*Open Cybersecurity Schema Framework*). Las clases Java de los mensajes se generan en el build a partir de los esquemas oficiales, y los mensajes se pueden validar contra esos esquemas al ejecutar.

> 📄 **Documentación completa: [ocsf.md](ocsf.md).** Explica qué es OCSF, cómo se generan los POJOs, cómo se validan los mensajes, cómo se usan desde el código y cómo añadir clases, actualizar la versión o trabajar con perfiles.

#### Configuración en `application.properties`

La configuración OCSF está en [src/main/resources/application.properties](src/main/resources/application.properties), con el prefijo `ocsf`:

```properties
# Clases OCSF de interés (nombres del esquema, separados por comas)
ocsf.classes=vulnerability_finding,compliance_finding,detection_finding,incident_finding,data_security_finding,application_security_posture_finding,iam_analysis_finding
# Servidor del que se descargan los esquemas
ocsf.schema.server-url=https://schema.ocsf.io
# Tiempo máximo de descarga de cada esquema (formato ISO-8601; el servidor público tarda ~1 min por clase)
ocsf.schema.download-timeout=PT10M
```

Estas propiedades se leen en **dos momentos distintos**:

- **En el build**, el script [src/codegen/ocsf-schemas.groovy](src/codegen/ocsf-schemas.groovy) lee el fichero directamente, sin pasar por Spring. Descarga los esquemas que falten y genera los POJOs.
- **Al arrancar**, Spring carga [OcsfProperties](src/main/java/us/dit/ueba/soar/services/ocsf/OcsfProperties.java) y [OcsfSchemaRegistry](src/main/java/us/dit/ueba/soar/services/ocsf/OcsfSchemaRegistry.java) registra los esquemas para validar los mensajes.

| Propiedad | Por defecto | Build | Arranque | Para qué sirve |
|---|---|:-:|:-:|---|
| `ocsf.classes` | *(vacía)* | ✔ | ✔ | Clases OCSF que usa el proyecto, por su nombre en el esquema (`detection_finding`, no `DetectionFinding`). En el build se descarga su esquema y se genera su POJO. Al arrancar se cargan para validar. Si está vacía, no se genera ninguna clase. |
| `ocsf.schema.server-url` | `https://schema.ocsf.io` | ✔ | ✔ | Servidor OCSF del que se descargan los esquemas. Se usa la versión que tenga publicada por defecto. |
| `ocsf.schema.download-timeout` | `PT10M` | ✔ | ✔ | Tiempo máximo de descarga de cada esquema, en formato `Duration` ISO-8601 (`PT10M` = 10 minutos). |
| `ocsf.schema.cache-dir` | `${java.io.tmpdir}/soar4fueba/ocsf-schema` | | ✔ | Carpeta donde se guardan los esquemas que se descargan **al arrancar**. Solo se usa con clases que no se incluyeron en el build (ver abajo). |
| `ocsf.java-package` | `us.dit.ueba.soar.ocsf` | | ✔ | Paquete donde se buscan los POJOs generados. Tiene que coincidir con la propiedad `ocsf.java.package` del [pom.xml](pom.xml), que es la que usa el build. Solo hay que tocarla si se cambia esa del pom. |

Cosas a tener en cuenta:

- **El build necesita valores literales.** Como el script lee el fichero sin Spring, no resuelve placeholders. Un valor como `ocsf.classes=${CLASES_OCSF}` hace fallar el build con un mensaje que lo indica.
- **En el build, cualquier valor se puede sobrescribir con `-D`**, sin tocar el fichero. Por ejemplo, `mvn package -Docsf.schema.download-timeout=PT20M`. Lo mismo vale para `-Docsf.refresh=true`, que no va en `application.properties` y fuerza a descargar de nuevo todos los esquemas (ver [Actualizar la versión de OCSF](ocsf.md#actualizar-la-versión-de-ocsf)).
- **Para añadir una clase**, basta con añadir su nombre a `ocsf.classes` y compilar. El build descarga su esquema a `src/main/resources/ocsf/schema/classes/<clase>.json` (conviene subirlo a git) y genera su POJO en `us.dit.ueba.soar.ocsf`.
- **Una clase añadida sin recompilar** (solo cambiando el `application.properties` del despliegue) no tiene POJO. Al arrancar, su esquema se descarga en segundo plano a `ocsf.schema.cache-dir` y los mensajes de esa clase se pueden **validar**, pero no convertir a un objeto Java.
- **Se omite `security_finding`** (2001) porque OCSF la ha declarado obsoleta. Las clases actuales son las de la categoría 2 (*Findings*) que aparecen en la lista.
- En los tests, [src/test/resources/application.properties](src/test/resources/application.properties) puede tener sus propios valores, pero el build siempre genera los POJOs a partir de `src/main/resources/application.properties`.

## Cómo funciona

> ⚠️ **Arquitectura prevista y versión de prueba inicial.** La arquitectura del sistema está pensada, pero lo que hay ahora es una **versión de prueba inicial más simple**, que no depende de componentes pendientes de integrar.
>
> - **Arquitectura prevista.** El SOAR no conoce las herramientas que actúan sobre los equipos: los procesos emiten **comandos OpenC2**, y otro componente los recibe y los ejecuta en cada herramienta, por ejemplo Velociraptor. En este proyecto habrá que integrar el código de **[openc2producer](https://github.com/tfg-projects-dit-us/openc2producer)**, y todo lo relativo a Velociraptor irá en **[openc2consumer](https://github.com/tfg-projects-dit-us/openc2consumer)**.
> - **Versión de prueba actual.** Para probar el ciclo completo cuanto antes, los procesos manejan **directamente un cliente de Velociraptor** (`VelociraptorClient` y el paquete [vql](src/main/java/us/dit/ueba/soar/integrations/velociraptor/vql/README.md)). **No es la idea del proyecto**: es una solución temporal, y ese código debería ir en openc2consumer.
>
> La separación en componentes **aún está pendiente**, porque en ella participan varios desarrolladores.

```mermaid
flowchart LR
    subgraph Prevista["Arquitectura prevista"]
        P1["SOAR4FUEBA<br/>procesos + openc2producer"] -->|"comandos OpenC2"| C1["openc2consumer"]
        C1 -->|"gRPC / VQL"| V1["Velociraptor<br/>(u otras herramientas)"]
    end
    subgraph Actual["Versión de prueba actual"]
        P2["SOAR4FUEBA<br/>procesos + cliente Velociraptor"] -->|"gRPC / VQL"| V2["Velociraptor"]
    end
```

Lo que se describe a continuación es la **versión de prueba actual**.

Ahora mismo solo hay un proceso desplegado, `gestion_incidente_v2` ([gestion-incidente-v2.bpmn2](src/main/resources/gestion-incidente-v2.bpmn2)):

![Proceso gestion_incidente_v2](resources/procesodemo2.png)

Un hallazgo de seguridad llega como un mensaje ocsf por Kafka y arranca este proceso. El proceso decide con una tabla DMN, actúa sobre un servidor Velociraptor para modificar niveles de log (según el usuario y nivel decidido a partir del mensaje ocsf) y deja una tarea al analista del SOC. Mientras no se resuelva la tarea seguirá generando tareas de analista. Cuando se resuelva devolverá los niveles de log al estado estándard.


```mermaid
flowchart LR
    K[("Kafka<br/>topic soar-alertas")] -->|"CloudEvent con<br/>DetectionFinding (OCSF)"| P

    subgraph SOAR["SOAR4FUEBA (Spring Boot + Kogito)"]
        P["Proceso BPMN<br/>gestion_incidente_v2"]
        D["Tabla DMN<br/>detection-decision"]
        V["VelociraptorClient<br/>+ VqlService"]
        C["Consola SOC<br/>/soc/"]
        P --> D
        P --> V
        P --> C
    end

    V -->|"gRPC + TLS mutuo<br/>consultas VQL"| VS["Servidor<br/>Velociraptor"]
    VS -->|"artefactos"| E["Endpoints"]
    A(["Analista SOC"]) --> C
```

1. **Recepción.** El addon de mensajería de Kogito consume el `DetectionFinding` del topic y arranca el proceso. El mensaje se valida contra el esquema OCSF y llega al proceso como POJO.
2. **Decisión.** La tabla DMN decide, a partir de los campos del hallazgo, qué usuario vigilar, con qué nivel y el ciclo de vida.
3. **Respuesta.** `VelociraptorClient` sube el nivel de vigilancia del usuario. `VqlService` envía por gRPC una consulta VQL que llama al artefacto de servidor `UEBA.SOAR.ManageEntity`. Ese artefacto actualiza la lista de usuarios vigilados y la propaga a los endpoints.
4. **Revisión.** Se crea una tarea humana para el grupo `soc`, que se gestiona desde la consola web. Cuando el analista marca la incidencia como resuelta, el proceso devuelve al usuario al nivel `STANDARD`.

## Estructura del programa

```text
SOAR4FUEBA/
├── pom.xml                         dependencias y generación de código en el build
├── README.md · ocsf.md · versiones.md
├── resources/                      documentación y material de apoyo
│   ├── kafka/                      kafka.md, docker-compose, evento de ejemplo
│   └── GUI/                        consolaSOC.md
└── src/
    ├── codegen/
    │   └── ocsf-schemas.groovy     descarga y prepara los esquemas OCSF
    ├── main/
    │   ├── proto/
    │   │   └── api.proto           API gRPC de Velociraptor
    │   ├── java/us/dit/ueba/soar/
    │   │   ├── KogitoApplication, KafkaErrorConfig, ProcesosActivosConfig, CorsConfig
    │   │   ├── config/             EvidenceTypes, VigilanceLevels
    │   │   ├── gui/                API de la consola SOC
    │   │   ├── security/           usuarios y grupos
    │   │   ├── services/
    │   │   │   ├── ocsf/           registro de esquemas y validación
    │   │   │   ├── wih/            tareas de servicio de los procesos
    │   │   │   └── openc2/         productor y consumidor OpenC2
    │   │   └── integrations/velociraptor/
    │   │       ├── VelociraptorConfig   canal gRPC con TLS
    │   │       └── vql/            VqlService, VqlQueries, ArgsBuilder
    │   └── resources/
    │       ├── gestion-incidente-v2.bpmn2, detection-decision.dmn
    │       ├── application.properties, application-dev.properties
    │       ├── ocsf/schema/        esquemas OCSF descargados
    │       ├── integrations/velociraptor/
    │       │   ├── artifacts/      artefactos de Velociraptor (.artifact)
    │       │   └── certs/          certificado del servidor
    │       └── META-INF/resources/soc/   consola SOC (HTML + JS)
    └── test/                       tests y mensajes de ejemplo
```

Qué hay en cada parte:

| Ubicación | Contenido |
|---|---|
| [pom.xml](pom.xml) | Dependencias (Spring Boot 3.5, Kogito 10.2, gRPC, Kafka) y los plugins que generan código en el build: POJOs OCSF, clases gRPC y código de los procesos. |
| [src/codegen](src/codegen) | Script que descarga los esquemas OCSF y los prepara para generar los POJOs. |
| [src/main/proto](src/main/proto) | Contrato gRPC de la API de Velociraptor. |
| `src/main/java/.../soar` | Arranque de la aplicación y configuración general: tratamiento de errores de Kafka, procesos activos y CORS. |
| `.../config` | Evidencias admitidas (`ueba.evidences`) y niveles de vigilancia (`ueba.user.vigilancelevels`). |
| `.../gui` | API REST `/soc/api` de la consola SOC e histórico de tareas terminadas. |
| `.../security` | Autenticación HTTP Basic y usuarios de prueba. |
| `.../services/ocsf` | Registro de esquemas OCSF y validación de mensajes. |
| `.../services/wih` | Clases que llaman las tareas de servicio de los procesos: `LogsService`, `ProcessLogger` y `VelociraptorClient`. |
| `.../services/openc2` | Productor y consumidor OpenC2 (todavía no se usan en los procesos). |
| `.../integrations/velociraptor` | Canal gRPC con Velociraptor y paquete [vql](src/main/java/us/dit/ueba/soar/integrations/velociraptor/vql/README.md), que prepara y envía las consultas. |
| [src/main/resources](src/main/resources) | Procesos BPMN, decisiones DMN, configuración, esquemas OCSF, artefactos de Velociraptor y la página de la consola SOC. |
| [src/test](src/test) | Tests y mensajes OCSF de ejemplo. |

Las clases generadas (POJOs OCSF, stubs gRPC y código de los procesos) se crean en `target/` en cada build y no forman parte del código fuente.

## Despliegue

### Requisitos

- **Java 21** y **Maven**.
- La librería **OpenC2 (lycan)** instalada en el repositorio Maven local (ver [OpenC2](#openc2)).
- Un **bróker Kafka**. Para pruebas se puede usar el [docker-compose](resources/kafka/docker-compose.yaml) de `resources/kafka`, explicado en [kafka.md](resources/kafka/kafka.md).
- Un **servidor Velociraptor** con los artefactos `UEBA.SOAR.*` desplegados (los de [src/main/resources/integrations/velociraptor/artifacts](src/main/resources/integrations/velociraptor/artifacts)) y un certificado de cliente para el SOAR (ver más abajo).
- **Conexión a Internet en el build** solo si hay que descargar algún esquema OCSF nuevo.

### Compilar y arrancar

```sh
# Desarrollo
mvn clean package spring-boot:run

# Desarrollo con el perfil dev (solo el proceso gestion_incidente_v2)
mvn spring-boot:run -Dspring-boot.run.profiles=dev

# Producción: empaquetar y ejecutar el jar
mvn clean package
java -jar target/soar-1.0-SNAPSHOT.jar
```

La aplicación escucha en el puerto **8080**. La consola SOC está en `http://<host>:8080/soc/`.

### Configuración principal

Todo se configura en [application.properties](src/main/resources/application.properties). Cualquier propiedad se puede sobrescribir al desplegar sin tocar el jar: con una variable de entorno (por ejemplo `VELOCIRAPTOR_HOST`), con `--propiedad=valor` al arrancar o con un `application.properties` junto al jar.

| Propiedades | Qué configuran |
|---|---|
| `spring.kafka.bootstrap-servers` | Bróker Kafka. Se puede fijar con la variable `KAFKA_BOOTSTRAP_SERVERS`. |
| `kogito.addon.cloudevents.kafka.*` | Topic de cada mensaje de los procesos (`detectionfinding` → `soar-alertas`). |
| `soar.security.users.*` | Usuarios, contraseñas y grupos. **Los actuales son de prueba: hay que cambiarlos en producción.** |
| `soar.procesos.activos` | Procesos que se despliegan (en el perfil `dev`, solo `gestion_incidente_v2`). |
| `ocsf.*` | Clases y esquemas OCSF (ver [OCSF](#ocsf)). |
| `ueba.evidences`, `ueba.user.vigilancelevels` | Evidencias monitorizadas en Velociraptor y niveles de vigilancia admitidos. |
| `velociraptor.*` | Conexión con la API de Velociraptor y certificados (ver el apartado siguiente). |

### Seguridad de la conexión con Velociraptor

> Esta conexión solo es necesaria en la versión de prueba actual. En la arquitectura prevista la hará openc2consumer, no el SOAR (ver [Cómo funciona](#cómo-funciona)).

La API gRPC de Velociraptor **solo acepta conexiones con TLS mutuo**: no tiene usuario y contraseña. Por eso, para desplegar el SOAR hace falta:

1. **Un certificado de cliente para el SOAR**, generado en el servidor de Velociraptor con `velociraptor config api_client`. El nombre del certificado es el usuario con el que se ejecutan las consultas, y necesita permisos para ejecutar comandos, escribir ficheros y lanzar colecciones en los clientes.
2. **La clave privada en formato PKCS#8**, que es el que lee Java. Velociraptor la genera en PKCS#1, así que hay que convertirla con `openssl`.
3. **El certificado del servidor o de su CA**, para que el SOAR pueda comprobar que habla con el servidor correcto. Ya va incluido en el proyecto ([certs](src/main/resources/integrations/velociraptor/certs)).
4. **La API accesible desde la máquina del SOAR**: `bind_address: 0.0.0.0` en la sección `API` de `server.config.yaml`, puerto 8001.
5. **Las propiedades `velociraptor.tls.*`** apuntando al certificado y la clave del cliente. La clave se guarda **fuera del jar y del repositorio**, con permisos de lectura solo para el usuario de la aplicación.

Los ficheros con claves (`api.config.yaml`, `server.config.yaml` y las claves del cliente) **nunca deben subirse a git**. Las rutas en `resources/` ya están en el [.gitignore](.gitignore).

> 📄 **Procedimiento completo, paso a paso y con todos los comandos: [Configuración de seguridad](src/main/java/us/dit/ueba/soar/integrations/velociraptor/vql/README.md#6-configuración-de-seguridad)** en el README del paquete `vql`. Incluye también la caducidad de los certificados y una tabla de errores frecuentes.

## Documentación adicional

| Documento | Contenido |
|---|---|
| [ocsf.md](ocsf.md) | Mensajes OCSF: generación de POJOs, validación y uso desde el código. |
| [README del paquete vql](src/main/java/us/dit/ueba/soar/integrations/velociraptor/vql/README.md) | Cliente de Velociraptor: consultas VQL, artefactos, gestión de usuarios vigilados y configuración de seguridad. |
| [kafka.md](resources/kafka/kafka.md) | Eventos Kafka y su relación con los procesos. |
| [consolaSOC.md](resources/GUI/consolaSOC.md) | Uso de la consola SOC para las tareas humanas. |
| [versiones.md](versiones.md) | Histórico de versiones, estado actual y tareas pendientes. |

