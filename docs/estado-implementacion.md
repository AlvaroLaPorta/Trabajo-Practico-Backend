# Estado de implementacion

Este resumen distingue lo que el codigo ya refleja de los acuerdos y lo que sigue pendiente. Las marcas `[PROPUESTA]` y `[A DEFINIR]` de los documentos de catedra son decisiones abiertas; no se convierten aqui en requisitos cerrados.

Actualización: 2026-11-25. Este documento conserva el detalle de la revisión del 24; los pendientes principales están reunidos en el [README](../README.md). La revisión de reglas no es una auditoría exhaustiva ni demuestra que los cambios estén publicados en GitLab.

## Alineado en el codigo

- Entrada por API Gateway en el puerto 8080 y contratos `/api/v1`.
- Documentación OpenAPI generada para User, Debate y Voting y Swagger UI agregada en el Gateway (`/swagger-ui.html`); los endpoints de especificación son públicos y describen autenticación Bearer JWT para las operaciones.
- El Gateway crea o valida `X-Correlation-Id`, lo devuelve al cliente y lo propaga; los servicios MVC lo conservan en MDC/logs y en llamadas HTTP internas.
- Esquemas PostgreSQL `db_user`, `db_debate` y `db_voting`.
- Voto tipado `DEBATTER` o `MEDIATOR`, con unicidad independiente por tipo y sesion.
- Se permite usar la cuenta sin correo verificado; se exige verificacion para votar y calificar al mediador, segun la decision del 2026-11-24.
- Un debate solo pasa a `PROGRAMADO` desde `ACEPTANDO`, en T-30 o despues y con mediador y al menos dos debatientes aceptados. Para pasar a `EN_CURSO` debe estar programado y tener la asistencia verificada; existe una gracia de hasta cinco minutos para resolver ausencias.
- Al llegar el inicio, se remueve sin sanción a quien no declaró postura; si quedan menos de dos debatientes, el debate se cancela.
- El mediador puede extender la duración de un debate en curso una vez vencido el horario; se rechaza la extensión si se superpone con compromisos posteriores del mediador o los debatientes aceptados.
- Voting abre la suscripcion al recibir el snapshot de `PROGRAMADO`; el alta como votante cierra en el primero de estos hitos: T+10 o apertura de la primera sesion. Las sesiones siguen limitadas a 15 minutos. Al cerrarse el conteo final se abre una ventana de 10 minutos para calificar al mediador, y Debate espera su vencimiento antes de consolidar reputacion. El plazo de 10 minutos adopta el valor propuesto en arquitectura v3.
- Los debates virtuales casuales tienen enlace y asistencia manual registrada por el mediador. Los debates rankeados siguen siendo presenciales; las solicitudes presenciales existentes pueden omitir el formato.
- Redis para cachear estado de cuenta y rechazar usuarios baneados en el gateway; las cuentas suspendidas pueden consultar, suscribirse, votar y calificar al mediador.
- El estado `BANNED` no expira de Redis; `SUSPENDED` permanece cacheado más allá de su vencimiento para que el job de reactivación publique `ACTIVE` antes de que la clave desaparezca.
- El API Gateway aplica rate limiting con Redis: 20 solicitudes por segundo y ráfaga de 40 por usuario autenticado o IP en solicitudes públicas; ambos límites se configuran desde `.env`.
- Categorías: cualquier cliente puede listarlas; crear y editar requiere rol `ADMIN`.
- `SuspensionExpiryJob` y `SuspensionExpiryService` implementan la reactivacion de suspensiones vencidas y la actualizacion de Redis; falta validar el circuito completo con infraestructura real.
- Perfil de usuario con contador de debates rankeados y puntaje DQ inicial en cero.
- Seleccion automatica de mediador desde disponibilidad y elegibilidad, y admision automatica de debatientes con cola cuando se alcanza el cupo.
- DQ inicial, restriccion de delta rankeado, limite de 4 debatientes, plazo de creacion, T-30/T, check-in GPS/manual y plazo maximo de 15 minutos por sesion.
- Aplicacion idempotente del resultado mediante `applied_result` y reintentos del outbox del Debate Service.
- El retiro voluntario y la ausencia generan ofensas mediante el outbox de Debate; User aplica sanciones de forma idempotente, con decaimiento de una etapa cada dos meses completos desde la ultima falta. Las faltas rankeadas pueden generar deuda DQ/MQ que se descuenta de ganancias posteriores.
- Para sanciones se usan T−20 y T+5; la base del mediador es la mayor diferencia de DQ de los debatientes y, si no hay rival, no se descuentan puntos. La restriccion del creador cancela el debate sin sancionar a los demas.
- Si un debatiente se retira durante el debate y quedan al menos dos activos, se conservan sus votos ya emitidos en el resultado y se impiden votos nuevos para ese participante.
- Calificaciones de mediador de 0 a 5 y calculo de MQ acorde con RN-MQ-01/02; los debates casuales no modifican DQ/MQ.
- Imagenes de ejecucion en Java 17 y PostgreSQL 15, alineadas con la version requerida.
- Coleccion Postman con tokens por actor, provision de perfiles y solicitudes del flujo principal.
- Calculo de rutas integrado con OSRM local y documentacion de preparacion de datos de Argentina; Google Places se mantiene solo para autorizar lugares externos.
- `debate-common-lib` centraliza los estados, formato, roles existentes y contratos de resultado, snapshot y cambio de estado de cuenta usados por los servicios; los valores que viajan por JSON y se guardan como texto se conservaron. También centraliza el esqueleto compartido de despacho del outbox (`AbstractOutboxDispatcher`), usado por `debate-service` y `user-service`; ver [patrones de diseño](patrones-de-diseno.md).
- El rol tecnico `service` protege los endpoints internos de los tres servicios; se documenta su diferencia frente a Contexto y sus limites en [roles de servicio](roles-servicio.md). El gateway no enruta endpoints internos.

## Pendiente o parcialmente implementado (revisión histórica)

Las notas de esta sección corresponden a revisiones anteriores y algunas quedaron superadas por los cambios de integración, seguridad, datos y reputación. Consultar también la evidencia integral (documento interno no incluido) y las [decisiones funcionales](decisiones-pendiente5.md). En bases existentes, una falta anterior a V8 sin evidencia histórica verificable requiere revisión antes de aplicarse.

- **Arranque y esquema:** `V11__curated_mediators.sql` crea `db_debate.curated_mediator` y Compose lo aplica al inicializar un volumen nuevo; para bases existentes está documentado cómo aplicar solo V11, sin borrar datos. La estrategia vigente es bootstrap SQL más migraciones incrementales manuales. Flyway permanece desactivado porque las cadenas por servicio todavía incluyen esquemas legacy (`debate_service`/`voting_service`) y no están alineadas con los esquemas actuales `db_*`. Falta comprobar el arranque completo con Docker Compose desde un volumen limpio y validar una actualización sobre una base existente.
- **Reputacion:** el calculador aplica K variable y suma 5 a K en duelos de dos participantes cuando la diferencia DQ esta entre 190 y 200 inclusive (RN-ELO-08). Para tres participantes con puestos distintos, conserva RN-ELO-09. Los cuatro puestos y empates parciales usan Elo por pares; existe una propuesta alternativa de distribución por bandas pendiente de acuerdo; ver [decisiones de Pendiente 5](decisiones-pendiente5.md). La seleccion de regla de reparto por cantidad de debatientes se extrajo a estrategias intercambiables (`EloDistributionStrategy`); ver [patrones de diseño](patrones-de-diseno.md).
- Los debates virtuales casuales admiten enlace y asistencia manual del mediador; la migracion V5 se probo con PostgreSQL embebido, pero falta validar el flujo completo con Compose y el resto de los servicios. El enlace se restringe en el detalle a usuarios autorizados; falta validar el control con infraestructura real.
- La gracia de cinco minutos, el correo verificado para votar/calificar y el rol tecnico `service` se adoptan como decisiones locales de este TP por indicacion del usuario; no se presentan como acuerdos formales de la catedra. El realm simulado y los endpoints internos se cubren con pruebas.
- Las ventanas de alta hasta T+10 o primera sesion, y de calificacion durante diez minutos, se probaron en Voting y en el flujo integrado de Debate, Voting y User.
- Al pasar Debate a `VOTACION`, Debate cierra en Voting las sesiones normales aun abiertas. La muerte subita permanece diferenciada; solamente los participantes empatados reciben votos en esa sesion y su recuento se suma al total previo.
- La administracion de categorias esta expuesta con permisos `ADMIN` para alta/edicion, listado publico y unicidad de nombre en base. Pruebas de controlador, seguridad y concurrencia con PostgreSQL embebido cubren el contrato y la restriccion.
- **Sanciones y cuentas (validacion pendiente):** User envia cambios restrictivos mediante un outbox con reintentos; Debate ignora eventos anteriores a nuevas inscripciones. El historial de puntajes empieza con una fotografia al aplicar V8: no reconstruye valores anteriores; una falta anterior a esa fotografia queda pendiente de reconciliacion. Revisar tambien el orden de eventos fuera de secuencia y la exactitud temporal bajo transacciones concurrentes.
- La sancion DQ en debates rankeados de 3/4 participantes aplica la distribucion hipotetica documentada en el registro de decisiones; se cubren sus casos en User. Las sanciones anteriores pendientes siguen bloqueando las posteriores para preservar el orden.
- El retiro o cancelacion durante un debate actualiza Voting sin una transaccion distribuida con Debate. Si Voting confirma y despues falla la transaccion de Debate, puede ser necesaria una reconciliacion; falta una solucion durable y la prueba integral de esa falla.
- Las migraciones V5 a V11 están preparadas para volúmenes nuevos de Compose; V10 inicializa la elegibilidad de participantes aceptados, pero no reconstruye retiros históricos anteriores. Revisar cada historial antes de aplicar cambios a bases existentes. No habilitar Flyway hasta alinear y verificar sus cadenas por servicio.
- Si Redis no tiene la clave, el Gateway consulta el estado a User; si Redis no está disponible, permite lecturas como `SUSPENDED` y rechaza escrituras con 503. Las claves de cuentas suspendidas o baneadas ya no caducan antes de tiempo.
- Debate propaga identidad autenticada al aprovisionamiento JIT de perfil y score de categoria al crear/inscribirse. MQ consulta el puntaje de la categoria y usa el promedio truncado de DQ para determinar el umbral; la politica está cubierta por pruebas de limites.
- Quedan controles de operacion recomendados pendientes, como reintentos/outbox para todos los eventos.
- `debate-common-lib` centraliza ahora los contratos de ofensa y recuento. Sus campos de estado, outcome, rol y tipo son cadenas de transporte; cada servicio conserva sus enums de dominio y los convierte en sus limites, sin compartir enums incompatibles.
- Postman cubre el flujo principal, pero requiere horarios y servicios levantados; las pruebas Maven actuales no sustituyen una validacion integral con Docker/Keycloak/PostgreSQL/Redis.
- `PlatformPostgresIT` fue actualizado con el contrato vigente de debates, asignacion automatica de mediador, Redis RESP de prueba y el campo `vote_type`; sus cinco pruebas pasan con PostgreSQL embebido y servicios reales del reactor.

## Verificaciones recientes

- Tras integrar `main` en `feature/pendiente-4-resuelto` el 25-11-2026, `mvn verify` ejecutó 141 pruebas Surefire sin fallos. `PlatformPostgresIT` no llegó a ejecutar sus casos: agotó el tiempo de espera para el arranque de `user-service`; el equipo tenía alta carga y la memoria de intercambio casi llena. No se considera una verificación integral exitosa de esa ejecución.
- La revisión de seguridad incorporó consulta a User ante ausencia del estado en Redis, límites de tiempo para Redis, reintentos de lectura en el Gateway y validación del cliente técnico mediante el claim `azp`. Los enlaces virtuales se ocultan en el listado y se muestran en el detalle solo a las personas autorizadas. La lista de seguridad registró además una validación de Compose con Redis disponible y caído; la evidencia integral (documento interno no incluido) describe una ejecución anterior y sus hallazgos.

- Estado vigente al 25-11-2026: `mvn -o verify` pasó con 128 pruebas Surefire y 5 Failsafe, incluida la concurrencia de categorías y el flujo de sistema `PlatformPostgresIT`. `mvn -f api-gateway/pom.xml test` pasó con 26 pruebas. Para la verificación de Pendiente 5, prevalece este resumen; las notas históricas anteriores que digan que esas pruebas estaban pendientes quedaron superadas.

- El 2026-11-25 `mvn -o -pl user-service,debate-service,voting-service -am test` pasó (113 pruebas en los módulos del reactor). El intento de incluir `integration-tests` quedó bloqueado al resolver dependencias ausentes de PostgreSQL embebido en el repositorio Maven local; por eso la prueba de concurrencia de categorías está escrita, pero aún no ejecutada. `mvn -o -f api-gateway/pom.xml test` también quedó bloqueado por faltar el parent de Spring Boot en ese repositorio. Estos bloqueos son de resolución offline, no fallos de pruebas.
- Se corrigió el recuento de Voting para que el resultado posterior a muerte súbita sume los votos de las sesiones normales y de la sesión extra, conforme RN-MS-02. El caso de regresión comprueba la suma conjunta.
- La administración de categorías ya está expuesta: listado público y creación/edición solo para `ADMIN`; la base impone unicidad del nombre y el manejador convierte conflictos de integridad en 409. Hay pruebas de controlador y permisos. La comprobación concurrente requiere PostgreSQL real y no se considera demostrada por mocks.
- El ER de `docs/acuerdo/diagramas-c4-er.md` se corrigió parcialmente: `Category` pertenece a Debate y `UserCategoryScore.category_id` es una referencia lógica entre servicios. El resto del ER continúa sujeto a contraste con el esquema.
- En `pendiente5`, `mvn clean test` pasó con 117 pruebas en el reactor raíz y `mvn -f api-gateway/pom.xml clean test` pasó con 26 pruebas del Gateway. Incluyen PostgreSQL embebido y dobles; no ejecutan Compose con Keycloak, PostgreSQL y Redis reales.

- La propagación de `X-Correlation-Id` se validó con filtros MVC/Gateway e interceptor HTTP; `mvn clean test` pasó en la raíz (102 pruebas) y `mvn test` en Gateway (21 pruebas).
- La caché de cuentas baneadas ahora es persistente y la de suspensiones dura hasta después del vencimiento; `mvn -pl user-service -am test` pasó con 31 pruebas, incluidas tres de expiración de caché.
- Se recupero `GrantMqRequest` y se adaptaron imports en dos pruebas de `user-service`: `mvn -pl user-service -am test` paso con 6 pruebas del servicio y 9 de common-lib.
- Se adaptaron clases e imports de `debate-service` tras la integracion: `mvn -pl debate-service -am clean test` paso con 32 pruebas del servicio y 9 de common-lib.
- Se impidio iniciar desde estados previos a `PROGRAMADO`, se agrego formato virtual casual y se cubrieron los limites de programacion y check-in; tambien se cubrieron las decisiones de verificacion de correo y unicidad de voto por tipo.
- `VirtualDebateMigrationTest` probo V5 con PostgreSQL embebido: preserva un debate presencial existente, acepta un virtual casual y rechaza uno rankeado.
- `mvn test` en la raiz paso con 86 pruebas: incluye sanciones, historial, reintentos, conservacion de votos, seguridad de mediadores y migraciones con PostgreSQL embebido. No incluye el Gateway, que no forma parte del reactor raiz, ni ejecuta `PlatformPostgresIT` de Failsafe.
- Tras migrar los contratos compartidos, `mvn clean test` paso con 92 pruebas en el reactor raiz; incluye compatibilidad de JSON y validaciones de resultado, snapshot y estado de cuenta, sin ejecutar el Gateway ni `PlatformPostgresIT`.
- Tras revisar el rol de servicio, `mvn test` paso con 97 pruebas en el reactor raiz; las pruebas nuevas usan el realm local versionado y JWT simulados, no Keycloak real.
- No se verifico el arranque de Compose ni el flujo integral actual. La cadena Flyway nueva se valido con PostgreSQL embebido 14, no con Compose; V5 a V11 no se aplicaron a una base existente.
- Se actualizaron las rutas y propiedades JWT de las pruebas del Gateway: `mvn -f api-gateway/pom.xml test` paso con 20 pruebas. Los tests usan JWKS y un servicio HTTP simulados, y Redis simulado; no prueban la infraestructura real. Ver `auditoria-contexto.md` (documento interno no incluido).
- Se extrajeron dos patrones de diseño (Strategy en `EloCalculator`, Template Method en los despachadores de outbox) sin cambiar el comportamiento observable; `mvn verify` en la raiz paso con 117 pruebas unitarias y las 5 de `PlatformPostgresIT` contra Postgres real. Ver [patrones de diseño](patrones-de-diseno.md).

No se afirma cumplimiento total de la rubrica hasta resolver los puntos pendientes y validar los comportamientos con la catedra.
