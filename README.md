# TySWeb

## Configuración local

Los proyectos Java se arrancan desde sus respectivos directorios con `./mvnw spring-boot:run` o `.\mvnw.cmd spring-boot:run` en Windows.

| Proyecto | Puerto | Base de datos por defecto | Variables de conexión |
| --- | --- | --- | --- |
| `beusu` | 8080 | `tysweb2627usuarios` | `USERS_DB_URL`, `USERS_DB_USERNAME`, `USERS_DB_PASSWORD` |
| `bealquileres` | 8081 | `tysweb2627alquileres` | `RENTALS_DB_URL`, `RENTALS_DB_USERNAME`, `RENTALS_DB_PASSWORD` |
| `simulador` | 8082 | `tysweb2627alquileres` | Las mismas que `bealquileres` |

Define las contraseñas de MySQL en el entorno del proceso o en la configuración
local del IDE. Para usar correo en `beusu`, configura `MAIL_USERNAME`,
`MAIL_PASSWORD` y, si el remitente es distinto del usuario, `MAIL_FROM`. El pago
requiere `STRIPE_SECRET_KEY`.

Los tres backends también admiten `.tysweb-local.properties` en la raíz
del repositorio al ejecutarlos desde la raíz o desde el directorio del módulo.
El archivo local está excluido de Git. Cada entrada usa el nombre de la variable
de entorno correspondiente, como `USERS_DB_PASSWORD=<valor>`.

## Errores HTTP y auditoría

`beusu` y `bealquileres` devuelven los errores de la API como
`{"status":401,"message":"Inicia sesión para continuar."}`. El estado HTTP
coincide con `status`. Un 400 indica que hay que corregir la petición, un 401
requiere una sesión válida y un 403 indica que la operación está prohibida.
Un 404 indica que falta el recurso, un 409 indica un conflicto con su estado
y un 410 cubre un recurso temporal que ha caducado. Spring conserva el 405
para los métodos no admitidos y el 415 para tipos de contenido no compatibles.
Un 500 se reserva para fallos internos y devuelve un mensaje genérico.

El filtro `LogInterceptor` de cada backend recoge los datos de las peticiones
HTTP al finalizar, incluidas las rechazadas y las asíncronas. `LogService`
escribe el log de auditoría y guarda la entidad `RegistroOperacion` a través
de `RegistroOperacionDao`. Hibernate crea la tabla `registro_operaciones` en
la base de datos de cada servicio. Cada fila guarda su `id`, la fecha de
recepción en UTC, el método, la plantilla de ruta (`recurso`, o `sin-ruta`
si falta), el cuerpo de la petición (`body`) y el código HTTP final
(`estado`). Los scripts de inicio de MySQL eliminan las columnas antiguas
de auditoría cuando existen.

`body` conserva solo los campos operativos reconocidos del JSON que lee la
aplicación. Las credenciales, las firmas, los datos personales, las coordenadas
y el texto libre reconocido se redactan. Se omiten las claves desconocidas.
Los cuerpos JSON no válidos o superiores a 8 KiB se indican
con un marcador. El campo queda en `NULL` cuando no se lee un cuerpo JSON.
Los archivos de auditoría contienen los metadatos de la petición y el
identificador que el cliente HTTP de `bealquileres` transmite a `beusu`
en `X-Correlation-Id`.

Los archivos `logs/beusu-audit.log` y `logs/bealquileres-audit.log` se siguen
escribiendo desde el directorio de trabajo de cada proceso, también si falla
la escritura en la base de datos. Rotan a diario. En cada proceso puedes
ajustar `APP_AUDIT_LOG_FILE` y `APP_AUDIT_HISTORY_DAYS` (30 días por defecto).

## Servicios externos

| Llamadas | Conexión | Lectura |
| --- | --- | --- |
| API de direcciones de IDEE | `EXTERNAL_HTTP_CONNECT_TIMEOUT` (2 s) | `IDEE_READ_TIMEOUT` (15 s) |
| API del simulador y rutas de CartoCiudad | `EXTERNAL_HTTP_CONNECT_TIMEOUT` (2 s) | `EXTERNAL_HTTP_READ_TIMEOUT` (5 s) |
| `bealquileres` a `beusu` | `EXTERNAL_HTTP_CONNECT_TIMEOUT` (2 s) | `USERS_SERVICE_READ_TIMEOUT` (20 s) |
| Stripe | `STRIPE_CONNECT_TIMEOUT_MS` (2000 ms) | `STRIPE_READ_TIMEOUT_MS` (5000 ms) |
| SMTP | `MAIL_SMTP_CONNECTION_TIMEOUT` (5000 ms) | `MAIL_SMTP_READ_TIMEOUT` (5000 ms) |

SMTP también dispone de `MAIL_SMTP_WRITE_TIMEOUT` (5000 ms). El mayor
tiempo de lectura de `beusu` permite que complete sus propias llamadas a
Stripe. Las duraciones HTTP aceptan valores como `2s` o `500ms`.

En los backends principales, los fallos de conexión o lectura detectados por
`RestClient` se comunican como 503. Una respuesta externa inválida se comunica
como 502. Si `beusu` no puede validar una sesión, `bealquileres` devuelve 503.
Los errores del proveedor Stripe se comunican como 502.

Una respuesta válida de IDEE con cero coincidencias conserva el 404 del
registro municipal. Si falla el envío del correo de confirmación, la
transacción de registro se revierte para que se pueda reintentar el alta.

## Identidad de empleados y ciudadanos

Cada correo identifica una cuenta. Las altas de `feayto2` validan el municipio
mediante IDEE. Las altas de `feus` guardan una cuenta ciudadana sin municipio
ni coordenadas. El acceso protegido usa el rol que devuelve `beusu` al
validar el token. El login conserva el intervalo de verificación 2FA
configurado en `app.2fa.intervalo-dias`.

Los enlaces de correo requieren que el navegador pueda acceder a
`USERS_PUBLIC_URL` (por defecto `http://localhost:8080`). Después de comprobar
el token, `beusu` redirige al portal de la cuenta, configurado con
`FRONTEND_PUBLIC_URL` y `CITIZEN_FRONTEND_PUBLIC_URL`. Si se omiten, se usan las
direcciones de frontend ya configuradas, normalmente los puertos 4200 y 4201.
`ACCOUNT_CONFIRMATION_MINUTES` fija la caducidad del enlace de alta (30 minutos).
`PASSWORD_RESET_MINUTES` fija la de recuperación (15 minutos). Una nueva
solicitud de recuperación invalida el enlace anterior. Cambiar la contraseña
revoca la sesión y exige volver a verificar el 2FA.

Al arrancar con MySQL, `beusu` ejecuta `identity-mysql.sql` después de que Hibernate
actualice el esquema. El script permite valores nulos en los campos de ubicación
y confirmación de las instalaciones anteriores. Las filas antiguas con
`account_role` nulo conservan el rol municipal que tenían en el sistema. Como
el registro antiguo guardaba un municipio en ambos portales, un administrador
debe verificar cuáles eran ciudadanas antes de reclasificarlas. Para una cuenta
verificada, establece `account_role` a `CITIZEN` y pon a nulo `municipio`,
`latitud`, `longitud`, `session_token` y `hora_session_token`. Aplica el cambio
solo a la fila correspondiente.

El mismo script amplía la columna de firmas a `MEDIUMBLOB` si la instalación
anterior usaba un tipo más pequeño. La migración conserva las firmas guardadas
y se aplica al reiniciar `beusu` con la inicialización SQL activada.

## Municipios y estaciones

En `feayto2`, abre **Cargar municipio** en el menú.
`bealquileres` usa el municipio de la sesión, descarga las páginas de direcciones
de IDEE y guarda la carga completa en una transacción. Si el municipio ya está
cargado, otra solicitud devuelve 409.

En **Ubicar estación** puedes buscar por calle y seleccionar un punto de la lista o del
mapa. Indica la capacidad para convertir ese punto en una estación. El servidor
comprueba el identificador, el municipio y la capacidad. **Ver estaciones
existentes** muestra las estaciones del municipio desde el mismo panel.

Una instalación que tuviera una carga anterior puede cargar el municipio una
vez con el flujo nuevo. Cuando una dirección coincide por su identificador
de IDEE, se actualizan sus coordenadas y se conservan su identificador interno
y la capacidad de su estación. Los puntos antiguos sin una coincidencia
quedan en la base de datos fuera del catálogo verificado. Si un nombre de
municipio identifica varias provincias, la carga devuelve un conflicto para
evitar mezclar las direcciones.

## Compra de bicicletas

Configura el mismo valor secreto de `PURCHASE_SERVICE_KEY` en `bealquileres`
y `beusu`. En local, ambos pueden leer `.tysweb-local.properties` en la raíz
del repositorio con una línea `PURCHASE_SERVICE_KEY=<valor>`. Git ignora ese
archivo. Para Stripe, configura
`STRIPE_SECRET_KEY` en `beusu` y la clave pública correspondiente en el entorno
de `feayto2`. En local, utiliza claves de prueba de la misma cuenta de Stripe.

En **Comprar bicicletas**, el precio por defecto es de **1.200 €** por unidad
(`PURCHASE_PRICE_PER_VEHICLE_CENTS` en `bealquileres`, 120000 céntimos). La compra requiere
haber cargado el municipio. El servidor reserva las unidades bajo bloqueo de
base de datos y guarda el precio de esa reserva. Su duración se configura con
`PURCHASE_RESERVATION_DURATION` (30 minutos).

El formulario de Stripe autoriza el importe. El backend contrasta el
identificador, el importe y los datos de la reserva con Stripe antes de
capturar el pago. Tras confirmar la captura, asigna las mismas bicicletas.
La operación usa claves de idempotencia para preparar, capturar y cancelar.

El proceso de conciliación se ejecuta cada 30 segundos por defecto
(`PURCHASE_RECONCILIATION_DELAY`). Libera el inventario de las reservas
vencidas y anula sus autorizaciones de Stripe. Si una confirmación válida
ya está en curso, conserva las bicicletas hasta comprobar el resultado.
La pantalla de compra recupera la última reserva del empleado.

## Ubicación y gestión de bicicletas

En **Gestionar vehículos**, selecciona bicicletas asignadas a tu municipio
y elige una estación de destino. El servidor guarda la estación y sus
coordenadas en cada bicicleta. Comprueba la capacidad dentro de la misma
transacción con las estaciones de origen y destino bloqueadas. Trasladar una
bicicleta libera su plaza anterior y repetir la misma ubicación conserva
la ocupación.

**Editar estado** permite activar o desactivar una bicicleta y guardar una
observación de hasta 500 caracteres. Una bicicleta inactiva sigue ocupando
plaza si está en una estación. La disponibilidad para alquiler exige una
bicicleta activa y ubicada. Las bicicletas asignadas antes de incorporar
esta función aparecen sin estación hasta que se ubiquen.

## Alquiler ciudadano

En `feus`, el registro ciudadano solicita el nombre, apellidos, correo,
contraseña y la firma dibujada con el dedo o el ratón. `beusu` valida el PNG
y lo guarda en MySQL. La firma aparece al iniciar sesión y solo puede
consultarla su titular. Las cuentas anteriores pueden añadirla desde el
portal. El enlace de correo abre el pago de la cuota única de alta de
**100 €**. `beusu` activa la cuenta tras comprobar el pago en Stripe.
Las cuentas ciudadanas que ya estaban activas pueden completar la cuota
desde el menú. Configura `STRIPE_SECRET_KEY` en `beusu`
y la clave pública correspondiente en `feus/src/environments/environment.ts`.
Para pruebas, ambas deben pertenecer al mismo entorno de prueba de Stripe.
La cuota se guarda en la cuenta tras verificar el pago y habilita el alquiler
en todos los municipios.

**Buscar estación cercana** obtiene la ubicación del dispositivo y busca la
estación de recarga más próxima. En esa estación se muestran las bicicletas
disponibles y su batería. Con **Usar coordenadas de prueba** puedes sustituir
las coordenadas después de obtener la ubicación. Para retirar una bicicleta,
debes estar a un máximo de 75 metros de la estación
(`RENTAL_STATION_RADIUS_METRES`). Retirar la bicicleta abre un alquiler
para esa cuenta.

En **Estaciones del municipio** puedes consultar todas las estaciones del
término municipal en el que se encuentra la posición, incluidas las vacías.
`bealquileres` consulta los límites municipales del IGN mediante
`MUNICIPAL_BOUNDARIES_URL`. Selecciona una
para ver la ruta a pie. `bealquileres` obtiene el trazado y la distancia
de CartoCiudad con `vehicle=WALK`. En modo de prueba, el mapa y la ruta usan
las mismas coordenadas de prueba que la búsqueda.

Configura el mismo valor secreto de `SIMULATION_SERVICE_KEY` en `bealquileres`
y `simulador`. El simulador previsto en local usa el puerto 8082
(`SIMULATOR_SERVICE_URL` en `bealquileres`). Configura también
`RENTALS_SERVICE_URL` en el simulador si `bealquileres` usa una dirección
distinta de `http://localhost:8081`.

En MySQL, `rental-mysql.sql` adapta los campos obligatorios del alquiler
por horas para conservar el historial y registrar alquileres sin hora
prevista de fin. Los alquileres anteriores siguen usando la hora de fin
que ya tenían. Los alquileres nuevos permanecen abiertos hasta la devolución.

## Simulación, devolución y mapa en tiempo real

`bealquileres` reserva una plaza en la estación de destino al abrir el
alquiler. Busca la estación más cercana con plaza disponible en el mismo
municipio. Si hay una tercera estación con coordenadas distintas, selecciona
una al azar y la guarda con el alquiler. El simulador pide a CartoCiudad un
tramo hasta la estación intermedia y otro hasta el destino. Si el viaje
regresa al origen y no hay otra estación, pasa por un punto de interés del
municipio. Las plazas reservadas cuentan para el aforo de las operaciones
municipales. El inicio de la simulación admite hasta 15 segundos de espera
por defecto (`SIMULATOR_START_READ_TIMEOUT` en `bealquileres`).

La bicicleta consume el equivalente al 100 % cada **50 km** recorridos,
con un mínimo del 0 %. A 0 % el trayecto continúa sin asistencia. En la
estación la batería se recupera con el tiempo real transcurrido y tarda
**4 horas** en pasar del 0 % al 100 %. MySQL comienza a contabilizar la
recarga de las bicicletas que ya estaban en una estación al aplicar el
script de migración.

El simulador comunica el avance y reintenta las llegadas hasta recibir
confirmación (`SIMULATION_REPORT_DELAY`, 2 segundos por defecto). Una llegada
guarda la bicicleta en su estación, inicia la recarga y cierra el alquiler
en una transacción. Repetirla conserva el resultado. Si se pierde el proceso
del simulador, `bealquileres` reenvía los viajes abiertos cada 30 segundos
(`RENTAL_SIMULATION_RETRY`) con la última distancia y batería guardadas.
Al recuperarse, el simulador vuelve a solicitar el trazado a CartoCiudad.

Durante la preparación del viaje, también se reserva la plaza de origen.
Si el simulador rechaza de forma definitiva el inicio con un 422,
`bealquileres` deja la bicicleta en origen y cierra el intento como
cancelado. Los fallos de conexión conservan el alquiler pendiente para
reintentar con el mismo identificador.

En **Gestionar tráfico**, `feayto2` abre `/ws` en `bealquileres` usando la
cookie de sesión. `bealquileres` obtiene el municipio de esa sesión y publica
la flota y las estaciones cada 5 segundos (`MAP_REFRESH_DELAY`). El mapa de
OpenStreetMap muestra los desplazamientos, la batería y las bicicletas
devueltas. Al desplegar el servicio detrás de un proxy, la ruta `/ws` debe
admitir la actualización de conexión WebSocket y conservar el origen
permitido de `feayto2` (`FRONTEND_URL`).
