# Consola SOC: gestión de tareas humanas

La consola SOC es la interfaz web con la que los analistas atienden las **tareas humanas** de los procesos de SOAR4FUEBA. Un ejemplo es la tarea *Revisar-incidencia* de `gestion-incidente-v1` y `gestion-incidente-v2`, que se crea cuando llega una incidencia OCSF por Kafka.

![Consola SOC](consolaSOC.png)

## Acceso

| | |
|---|---|
| **URL** | http://localhost:8080/soc/ (redirige a `/soc/index.html`) |
| **Requisito** | La aplicación arrancada (`mvn spring-boot:run`) |

Credenciales de prueba, definidas en [application.properties](../../src/main/resources/application.properties):

| Usuario | Contraseña | Grupos | Qué puede hacer |
|---------|------------|--------|-----------------|
| `analista` | `analista` | `soc` | Ver y gestionar las tareas del grupo `soc` |
| `admin` | `admin` | `soc`, `admin` | Lo mismo y, además, actuar en nombre de otro usuario en la API de Kogito (`?user=&group=`) |

Son usuarios **de demostración**, con la contraseña en texto plano (`{noop}`). Se añaden o cambian con estas propiedades:

```properties
soar.security.users.<usuario>.password={noop}<contraseña>
soar.security.users.<usuario>.groups=soc
```

Para que un usuario vea una tarea, uno de sus grupos tiene que coincidir con el `GroupId` de la tarea en el BPMN. En *Revisar-incidencia* es `soc`.

## La interfaz

La pantalla tiene tres partes, que son las de la captura.

### Cabecera

Muestra el usuario conectado y sus grupos (en la captura, `analista`, grupo `soc`). El botón **Salir** cierra la sesión.

### Lista de tareas (izquierda)

- **Dos pestañas:**
  - **Pendientes:** las tareas de tus grupos, libres o reclamadas.
  - **Terminadas:** las completadas u omitidas.

  Cada pestaña muestra cuántas tareas tiene.
- **Filtro:**
  - *Todas*.
  - *Sin asignar*: tareas que nadie ha reclamado.
  - *Mías*: las que has reclamado o cerrado tú.
- **Buscar:** filtra por cualquier texto de la tarea: identificador, nombre, propietario o el contenido de la incidencia.
- **↻:** recarga la lista. La lista también se recarga sola cada 15 segundos.

Cada tarea muestra:
- Su nombre.
- Su estado: *Pendiente*, *Reclamada*, *Completada* u *Omitida*.
- Un resumen de la incidencia, por ejemplo "Detection Finding: \<título\>".
- Quién la ha reclamado.
- Sus grupos.

### Detalle de la tarea (derecha)

Al seleccionar una tarea aparecen estos bloques:

- **Incidencia:** el evento OCSF (`DetectionFinding`) completo, como JSON formateado.
- **Datos de la tarea:** nombre, proceso, instancia, grupos, quién la ha reclamado, prioridad y, si ya está cerrada, quién la cerró y cuándo.
- **Contexto del proceso:** las variables de la instancia del proceso mientras sigue en curso, por ejemplo `User` o `Life Cycle`.
- **Resultado:** el formulario con las variables de salida de la tarea. En *Revisar-incidencia* es **Resuelta** (Sí/No).

## Cómo se atiende una tarea

1. **Reclamar.** Mientras una tarea no está reclamada, el formulario aparece bloqueado y solo se ofrecen **Reclamar** y **Omitir**, como en la captura. Al reclamarla pasa a ser tuya y deja de estar libre para el resto del grupo.
2. **Rellenar el resultado.** Indica, por ejemplo, si la incidencia está resuelta. Con **Guardar borrador** guardas el resultado sin cerrar la tarea, para seguir más tarde.
3. **Completar y cerrar.** Envía el resultado al proceso, que continúa con él, y la tarea pasa a *Terminadas*.

Otras acciones:
- **Liberar:** devuelve una tarea reclamada al grupo para que la coja otro analista.
- **Omitir:** cierra la tarea sin resultado.

La consola solo ofrece las acciones que Kogito permite en cada momento al usuario conectado.

El formulario se construye a partir de las variables de salida de la tarea en el BPMN. Por eso cualquier tarea humana nueva aparece en la consola sin tocar la página.

## Cómo está hecha

| Pieza | Función |
|-------|---------|
| [soc/index.html, app.js, styles.css](../../src/main/resources/META-INF/resources/soc) | Página: HTML y JavaScript, sin dependencias externas |
| [TareasSocController](../../src/main/java/us/dit/ueba/soar/gui/TareasSocController.java) | API REST `/soc/api` sobre el `UserTaskService` de Kogito |
| [HistorialTareas](../../src/main/java/us/dit/ueba/soar/gui/HistorialTareas.java) | Guarda las tareas terminadas, porque Kogito las borra al terminar |
| [ConsolaSocConfig](../../src/main/java/us/dit/ueba/soar/gui/ConsolaSocConfig.java) | Redirige `/soc` y `/soc/` a la página |
| [SeguridadConfig](../../src/main/java/us/dit/ueba/soar/security/SeguridadConfig.java) | Usuarios y permisos: la página es pública y la API exige autenticación |

### API (`/soc/api`)

Todas las llamadas usan la identidad del usuario autenticado. No se puede actuar en nombre de otro usuario.

| Método y ruta | Descripción |
|---------------|-------------|
| `GET /yo` | Usuario y grupos |
| `GET /tareas?estado=pendientes\|terminadas` | Lista de tareas |
| `GET /tareas/{id}` | Detalle: tarea, transiciones permitidas, campos del formulario y variables del proceso |
| `POST /tareas/{id}/{claim\|release\|complete\|skip}` | Transición. En `complete`, el cuerpo lleva las salidas, por ejemplo `{"resuelta": true}` |
| `PUT /tareas/{id}/salidas` | Guarda el resultado sin completar la tarea |

Ejemplo con `curl`:

```sh
curl -u analista:analista http://localhost:8080/soc/api/tareas
```

## Limitaciones

- **Autenticación:** se usa HTTP Basic. La página guarda las credenciales en el `sessionStorage` del navegador hasta que cierras la pestaña o pulsas *Salir*. Si se conecta un proveedor de identidad real (Keycloak/OIDC, LDAP…), habrá que adaptar `app.js`.
- **Histórico en memoria:** las tareas terminadas se pierden al reiniciar la aplicación. Se guardan como mucho `soar.gui.historial.maximo` tareas (1000 por defecto).
- **Contexto del proceso:** solo se muestra mientras la instancia sigue en curso.
