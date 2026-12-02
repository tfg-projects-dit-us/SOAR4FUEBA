# Gestión de Eventos
El SOAR está organizado como una EDA que reacciona, o envía, eventos a un bróker de mensajes. Las pruebas se han hecho con kafka y la configuración inicial está realizada para kafka.
## Recepción de eventos en los procesos
Los procesos pueden incluir eventos de inicio o intermedios desde el bróker de mensajes. La configuración de eventos se realiza en application.properties del siguiente modo:
### Para configurar el servidor:

spring.kafka.bootstrap-servers=${KAFKA_BOOTSTRAP_SERVERS:localhost:9092}
### Para configurar el cliente consumidor del motor

```
spring.kafka.consumer.group-id=soar4fueba
spring.kafka.consumer.auto-offset-reset=earliest
```
### Para configurar los topics y los tipos de mensaje que se pueden usar en los procesos
Topics por defecto: kogito_incoming_stream (recepción) y kogito_outgoing_stream (envío).

Para asignar un topic concreto a cada mensaje BPMN (<NombreMensaje> = nombre del mensaje en el proceso):
```
kogito.addon.cloudevents.kafka.kogito_incoming_stream.<NombreMensaje>=<topic>
kogito.addon.cloudevents.kafka.kogito_outgoing_stream.<NombreMensaje>=<topic>
```
Por ejemplo
```
kogito.addon.cloudevents.kafka.kogito_incoming_stream.detectionfinding=soar-alertas
```
La configuración es por tipo de mensaje, de modo que se indica el topic en el que se recibirá ese tipo de mensaje, luego en el proceso los eventos se asocian a un tipo de mensaje.

Los tipos de mensaje se nombran según la clase OCSF que transportan: `detectionfinding` lleva un evento OCSF *Detection Finding* (class_uid 2004). El campo `type` del CloudEvent debe coincidir con el nombre del mensaje BPMN; si no coincide, el proceso ignora el mensaje.

Esto permite que en los procesos podamos hacer configuraciones como la mostrada en la figura
![Suscripción del proceso al mensaje detectionfinding](SuscripcionProceso.png)
Donde se configura como evento de inicio de una instancia del proceso la recepción de un mensaje de tipo "detectionfinding"
## Configuración de kafka
La forma más fácil de arrancar y configurar kafka es usando docker-compose. El yaml proporcionado permite levantar el broker simplemente ejecutando docker compose up -d. La información completa sobre la imagen docker de kafka se encuentra en https://hub.docker.com/r/apache/kafka

Los test usan un kafka embebido y no es necesario levantarlo, pero si se necesita probar sin usar los tests será necesario arrancarlo para verificar el funcionamiento de la solución.

Una vez arrancado será necesario arrancar un terminal en el servidor para crear el topic:
```
docker exec --workdir /opt/kafka/bin/ -it brokerkafka sh
./kafka-topics.sh --bootstrap-server localhost:9092 --create --topic soar-alertas
```
Para enviar al bróker:
```
./kafka-console-producer.sh --bootstrap-server localhost:9092 --topic soar-alertas
```
Conecta un productor que se queda esperando mensajes de consola para enviarlos

También se puede hacer con los clientes en la máquina local windows.
Si se descarga kafka en la carpeta bin/windows se pueden encontrar scripts para crear productores y consumidores
Crear un productor
```
.\kafka-console-producer.bat --bootstrap-server localhost:9092 --topic soar-alertas
```
## Formato de los mensajes
Los mensajes deben tener formato [CloudEvents](https://cloudevents.io/) en JSON, en una sola línea si se envían con el productor de consola, y con `type` igual al nombre del mensaje BPMN (`detectionfinding`).

El evento OCSF va en `data` **como objeto JSON**, no como texto escapado. Así lo establece la especificación de CloudEvents cuando `datacontenttype` es `application/json`:
```
{"specversion":"1.0","id":"prueba-1","source":"/consola","type":"detectionfinding","datacontenttype":"application/json","data":{"class_uid":2004,"class_name":"Detection Finding","finding_info":{"title":"..."}, ...}}
```
En [cloudeventdetectionfindingsample.json](cloudeventdetectionfindingsample.json) hay un mensaje completo, listo para pegar en el productor de consola, con un evento OCSF Detection Finding válido en `data`.

En el proceso, la variable `incidencia` y el mensaje `detectionfinding` son del tipo `us.dit.ueba.soar.ocsf.DetectionFinding`. Kogito convierte el objeto `data` en ese POJO con Jackson. Si `data` llega como texto (`"data":"{\"class_uid\":2004,...}"`), no puede convertirlo: se registra un error de deserialización y no se arranca el proceso. Lo mismo ocurre si el mensaje no es un CloudEvent en JSON.

### Validación OCSF
Al convertir `data` en `DetectionFinding`, Kogito no comprueba el esquema OCSF. Solo exige que los campos encajen con el POJO. Por eso un evento incompleto (por ejemplo, sin `metadata`, que es obligatorio) llega a arrancar una instancia del proceso.

La validación se hace en la primera tarea de servicio, "Ajustar logs" (`LogsService.ajustarLogs`). Usa `OcsfMessageValidator` y, si el evento no cumple el esquema Detection Finding, registra los errores y lanza `OcsfValidationException`. La instancia se queda detenida en "Ajustar logs" y no llega a crear la tarea de revisión del SOC.

Para terminar el proceso de forma ordenada ante un evento no válido, habría que añadir en el BPMN un evento de error de borde en "Ajustar logs" que capture la excepción y lleve a un fin alternativo.

### Mensajes erróneos y reintentos
Por defecto, Spring Kafka reintenta 10 veces un mensaje cuyo procesamiento lanza una excepción. Con Kogito, cada intento arranca una instancia nueva del proceso. `KafkaErrorConfig` evita los reintentos cuando el error está en el propio mensaje, porque fallaría siempre igual: `OcsfValidationException` (no cumple el esquema OCSF) y errores de Jackson (no es JSON o `data` no encaja con el tipo de la variable). En esos casos el mensaje se registra en el log y se descarta a la primera. El resto de errores se siguen reintentando.

El addon de Kogito declara su propia `kafkaListenerContainerFactory`, que no recoge el `CommonErrorHandler` de Spring Boot. Por eso `KafkaErrorConfig` asigna el manejador de errores directamente a esa factoría.


