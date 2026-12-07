# Base de datos

Para una base local nueva, Docker ejecuta `database/init.sql`, `database/migrations/V1__initial.sql` y las definiciones Quartz. El esquema inicial incluye los nombres actuales (`db_user`, `db_debate`, `db_voting`), los puntos iniciales aprobados y las columnas de progreso.

Compose tambien monta `V5__virtual_debates.sql` para agregar formato y enlace a los debates. Los scripts de inicializacion de Postgres solo corren con un volumen nuevo: en una base existente hay que revisar su historial y aplicar V5 una sola vez, mediante el procedimiento de migracion acordado. No borrar el volumen para actualizar.

Las migraciones V6 a V12 agregan el outbox de estados, saldos de penalizaciones pendientes, historial de puntajes, ofensas, conservacion de resultados ante retiros, mediadores habilitados y evidencia historica para reconciliar faltas. V8 toma una fotografia inicial y V10 no reconstruye retiros historicos. Compose las monta para volumenes nuevos. Antes de aplicarlas a una base existente, revisar el historial de la instalacion y ejecutar las que falten una sola vez en orden, sin borrar datos.

## Flyway para una base nueva

Cada servicio tiene una cadena independiente en `src/main/resources/db/migration-v2`, configurada en su `application.yml`. Crea sus tablas y Quartz en `db_user`, `db_debate` o `db_voting`, respectivamente. Los scripts historicos en `db/migration` se conservan para no alterar sus checksums, pero ya no son la ubicacion configurada. No modificar migraciones ya aplicadas: agregar una nueva version en el servicio correspondiente.

Para probar el arranque Flyway con un volumen nuevo y aislado, con Docker Compose 2.24.4 o posterior, desde la raiz:

```bash
docker compose -p debates-flyway -f docker-compose.yml -f docker-compose.flyway.yml up --build
```

Este proyecto Compose usa un volumen distinto del proyecto habitual, pero los mismos puertos: detener otros servicios que los ocupen. La configuracion optativa solo inicializa las bases y los esquemas; Flyway aplica las tablas al arrancar cada servicio. OSRM requiere preparar sus datos y activar el perfil `distance`. El Compose habitual sigue usando scripts manuales y Flyway desactivado para no cambiar la forma de arrancar una instalacion existente.

La prueba `FlywaySchemaMigrationTest` compara columnas, restricciones e indices de los tres esquemas con los del camino manual, comprueba que una segunda ejecucion no aplique migraciones y que Flyway rechace esquemas con tablas sin historial. Se ejecuto con PostgreSQL embebido 14. PostgreSQL 15.20 fue validado con el Compose manual desde un volumen aislado: los tres esquemas y las columnas V10 quedaron presentes sin errores en los logs. Al cambiar una migracion o el esquema manual, mantener ambos caminos equivalentes y ejecutar la prueba.

## Bases existentes

No activar la cadena nueva sobre una base con datos ni usar `baseline`, `repair` o borrar volumenes como solucion automatica. Antes, realizar una copia de seguridad, identificar el esquema y el historial real de cada servicio y comparar tablas, columnas, restricciones e indices con la version esperada. Aplicar solamente las migraciones manuales que falten, en orden y una vez, despues de ensayarlas sobre una copia. Si hay historial Flyway anterior, conservarlo y planificar su transicion por separado: los checksums de la cadena nueva no equivalen a los anteriores. No se ofrece una adopcion automatica para historiales desconocidos.

Los servicios tienen `ddl-auto: validate` y Flyway queda desactivado en Compose. Las cadenas Flyway usan `clean-disabled: true`, `baseline-on-migrate: false` y `validate-on-migrate: true`; no limpian ni crean automáticamente una línea base sobre historiales existentes. Las cadenas nuevas escriben en `db_user`, `db_debate` y `db_voting`; `V5` de Debate solo consulta `debate_service.curated_mediator` cuando existe y no lo requiere para arrancar. No ejecutes `V1__initial.sql` sobre una base existente: crea esquemas y tablas desde cero. Los scripts `V3__vote_type.sql` y `V4__ranked_debate_progress.sql` son cambios incrementales para instalaciones previas que ya usan los esquemas `db_*`; revisa primero el historial y estado de esa base antes de aplicarlos. `V2__google_places.sql` y los scripts manuales de ranking/sudden-death cubren instalaciones antiguas indicadas por su contenido.

Para aplicar manualmente el esquema inicial a una instalacion nueva de PostgreSQL accesible desde el host, ajusta host, usuario y credenciales y ejecuta lo siguiente. El Compose habitual **no publica PostgreSQL en `localhost:5432`**, por lo que estos comandos requieren una instancia accesible por separado; `init.sql` crea tambien la base `keycloak` y necesita los permisos correspondientes.

```bash
psql -v ON_ERROR_STOP=1 -h localhost -U debates -d debates -f database/init.sql
psql -v ON_ERROR_STOP=1 -h localhost -U debates -d debates -f database/migrations/V1__initial.sql
psql -v ON_ERROR_STOP=1 -h localhost -U debates -d debates -f debate-service/src/main/resources/db/manual/quartz_postgres.sql
psql -v ON_ERROR_STOP=1 -h localhost -U debates -d debates -f voting-service/src/main/resources/db/manual/quartz_postgres.sql
psql -v ON_ERROR_STOP=1 -h localhost -U debates -d debates -f user-service/src/main/resources/db/manual/quartz_postgres.sql
psql -v ON_ERROR_STOP=1 -h localhost -U debates -d debates -f database/migrations/V5__virtual_debates.sql
psql -v ON_ERROR_STOP=1 -h localhost -U debates -d debates -f database/migrations/V6__account_status_outbox.sql
psql -v ON_ERROR_STOP=1 -h localhost -U debates -d debates -f database/migrations/V7__pending_score_penalties.sql
psql -v ON_ERROR_STOP=1 -h localhost -U debates -d debates -f database/migrations/V8__score_history.sql
psql -v ON_ERROR_STOP=1 -h localhost -U debates -d debates -f database/migrations/V9__offenses.sql
psql -v ON_ERROR_STOP=1 -h localhost -U debates -d debates -f database/migrations/V10__withdrawal_voting.sql
psql -v ON_ERROR_STOP=1 -h localhost -U debates -d debates -f database/migrations/V11__curated_mediators.sql
psql -v ON_ERROR_STOP=1 -h localhost -U debates -d debates -f database/migrations/V12__reputation_reconciliation.sql
```

V11 crea `db_debate.curated_mediator` y copia las habilitaciones de `debate_service.curated_mediator` si esa tabla antigua existe, sin borrar sus datos ni duplicar usuarios. El viejo script V3 se conserva por compatibilidad historica y no se monta en Compose. La evidencia integral (documento interno no incluido) registra el arranque con Compose.
### Checklist para una aplicación manual única

1. Hacer una copia de seguridad y comprobar que la restauración funciona en una copia aislada.
2. Identificar las tablas, columnas, restricciones e índices presentes y las migraciones aplicadas previamente.
3. Registrar una lista de cambios pendientes con fecha, versión, esquema, operador y resultado de validación.
4. Ensayar primero sobre la copia y aplicar cada versión una sola vez, en orden: `V2` a `V12`, omitiendo únicamente las versiones cuya presencia y contenido ya estén confirmados.
5. No ejecutar `V1` ni `init.sql` sobre la base existente; no modificar ni volver a ejecutar una migración que ya produjo el resultado esperado.
6. Verificar después de cada script: servicio iniciado con `ddl-auto: validate`, datos existentes sin pérdidas, filas importadas esperadas y ausencia de duplicados.
7. Conservar el registro del checklist junto con el respaldo y mantener Flyway desactivado hasta completar la transición por separado.

V10 y V11 tienen pruebas sobre PostgreSQL embebido: V10 crea `result_eligible`, `active` y `cancelled`; V11 crea la tabla de mediadores, conserva registros existentes y evita duplicados al importar el esquema legacy. V11 crea `db_debate.curated_mediator` y copia las habilitaciones de `debate_service.curated_mediator` si esa tabla antigua existe, sin borrar sus datos ni duplicar usuarios. Los scripts históricos `V3__curated_mediators.sql` y `V3__vote_type.sql` no deben aplicarse a ciegas: son alternativas según el estado previo de la instalación y el script correcto debe identificarse por el esquema real. La evidencia integral (documento interno no incluido) registra las pruebas realizadas con PostgreSQL 15 y datos históricos; revisar el historial concreto de cada instalación antes de migrarla.

La base local incluye una categoria y un lugar de demostracion. La integracion con Google Places requiere una clave configurada.

## Reconciliar faltas anteriores a V8

La fotografia de V8 (V5 de User con Flyway) solo registra los puntajes y partidas al momento de migrar. Cuando el outbox devuelve un conflicto con `Falta evidencia histórica`, localiza la falta pendiente y sus participantes.

```sql
SELECT id, status, payload, last_error, next_attempt_at
FROM db_debate.outbox_event
WHERE event_type = 'OFFENSE' AND status <> 'DELIVERED'
ORDER BY created_at, id;
```

Recupera de un respaldo o registro verificable el DQ de cada debatiente afectado en esa categoría y su total global de partidas rankeadas a la fecha de la falta. Para una sanción al mediador basta con el DQ de los debatientes, por lo que se puede dejar el total de partidas en `NULL`. Usa el instante que indica el error. V12 guarda la evidencia para ese instante.

```sql
INSERT INTO db_user.offense_score_evidence
    (user_sub, category_id, occurred_at, dq_points, ranked_debates_completed, source)
VALUES ('sub-verificado', 1, '2026-11-20T12:00:00Z', 140, 7, 'Respaldo de resultados, referencia verificada');
```

Una vez cargados los datos de todos los participantes que los requieran, el outbox reintenta la falta. Los resultados y faltas posteriores que dependan de ella continúan tras su entrega. Si falta una fuente, el conflicto queda pendiente para revisión. Usar el saldo actual o extrapolar la fotografía puede cobrar una sanción incorrecta. La evidencia complementa el historial en un instante exacto y no altera saldos por sí sola.
