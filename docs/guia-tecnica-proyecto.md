# Guía técnica del proyecto — para el equipo y la defensa

Documento de referencia único para entender el sistema de punta a punta: qué hace cada grupo de archivos, qué estados se manejan, cómo se integran los servicios, dónde están los patrones de diseño y qué aportan, y el catálogo de reglas de negocio con lo que está implementado y lo que todavía es una decisión abierta. No reemplaza `docs/estado-implementacion.md` (el detalle vivo de avances/pendientes) ni `docs/acuerdo/` (las fuentes de verdad); es el mapa para orientarse y para exponer.

---

## 1. Visión general

Backend de microservicios para organizar debates (presenciales y virtuales) en Córdoba, con mediación, votación de audiencia y un sistema de reputación tipo Elo.

| Componente | Responsabilidad | Puerto |
|---|---|---|
| **API Gateway** | Única puerta pública. Valida JWT (Keycloak), consulta/propaga estado de cuenta, rate limiting, enruta a los 3 servicios. Nunca enruta `/internal/**`. | 8080 (público) |
| **user-service** | Perfil, DQ/MQ (Elo), ofensas y sanciones, estado de cuenta. Esquema `db_user`. | 8081 (interno) |
| **debate-service** | Ciclo de vida del debate (máquina de estados vía Quartz), participantes, mediadores, lugares, categorías, distancias. Esquema `db_debate`. | 8082 (interno) |
| **voting-service** | Suscripción de audiencia, sesiones de votación, votos, calificación del mediador, snapshot del debate. Esquema `db_voting`. | 8083 (interno) |
| **debate-common-lib** | JAR compartido: contratos DTO entre servicios, seguridad (filtros, conversor de roles), y ahora el Template Method del outbox. No tiene reglas de negocio. | — |
| Keycloak / Redis / PostgreSQL / OSRM | Identidad, caché de estado de cuenta, persistencia, cálculo de rutas. | 8180 / — / — / 5000 |

Cada servicio tiene **su propio esquema**, sin foreign keys entre esquemas: se referencian usuarios por el `sub` de Keycloak y se integran por HTTP (síncrono) o por outbox (asíncrono). Esto es deliberado (ver §4) para que un servicio caído no bloquee a los demás más de lo estrictamente necesario.

---

## 2. Estados que se manejan

El sistema tiene **cinco máquinas de estado independientes**, cada una dueña de su propio ciclo de vida. Ninguna tiene FK hacia otra; se coordinan por HTTP/outbox.

### 2.1 Debate (`DebateStatus`, en `debate-common-lib`, dueño: `debate-service`)

```
SOLICITADO → ACEPTANDO → PROGRAMADO → EN_CURSO → VOTACION → FINALIZADO
      ╰───────────────────────┴──────────┴──────────╯
                         CANCELADO (desde cualquiera de los anteriores)
```

| Transición | Quién la dispara | Condición | Archivo |
|---|---|---|---|
| — → `SOLICITADO` | `POST /api/v1/debates` | Creador elegible, lugar/categoría activos | `DebateParticipationService.createDebate` |
| `SOLICITADO` → `ACEPTANDO` | `DebateLifecycleJob` (Quartz, cada 30s) | Se asigna mediador automáticamente (ver §2.4) | `DebateParticipationService.assignWaitingMediators` |
| `ACEPTANDO` → `PROGRAMADO` | mismo job | T−30 o después, con mediador y ≥2 debatientes `ACCEPTED` | `DebateStateService.programDebate` |
| `PROGRAMADO` → `EN_CURSO` | mismo job | T o después, asistencia verificada (check-in GPS o manual); hasta 5 min de gracia | `DebateStateService.startAtScheduledTime` |
| `EN_CURSO` → `VOTACION` | `POST /debates/{id}/close` (mediador) | Debate en curso | `DebateStateService.closeDiscussion` |
| `VOTACION` → `FINALIZADO` | `DebateResultFinalizationService` (mismo job) | Voting devuelve `FINALIZED` + ventana de calificación del mediador (10 min) vencida + sin outbox `WITHDRAW` pendiente | `DebateResultFinalizationService.enqueueFinalizedResult` |
| cualquiera → `CANCELADO` | varios triggers | sin mediador a T−20, <2 debatientes, retiro del creador, ausencia sin quórum, etc. | `DebateStateService` / `DebateParticipationService` |

**No es una máquina de estados GoF** (no hay objetos `DebateState` polimórficos): las transiciones son procedurales (`if`/`switch` dentro de los servicios), con guardas de estado explícitas antes de actuar.

### 2.2 Sesión de votación (`VotingSessionState`, dueño: `voting-service`)

```
OPEN → CLOSED
```
Se abre con `POST /debates/{id}/voting-sessions` (máx. 15 min, mínimo 1 min), y la cierra `VotingSessionExpiryJob` (Quartz, cada 10s) al vencer la duración, tallando los votos. Puede haber una sesión adicional de **muerte súbita** (bandera `suddenDeath`) si hay empate.

### 2.3 Estado de cuenta (`AccountStatus`, dueño: `user-service`, cacheado en Redis)

```
ACTIVE ⇄ SUSPENDED ⇄ BANNED
```
No es lineal: una suspensión vencida vuelve a `ACTIVE` (`SuspensionExpiryJob`); un ban es permanente (6ª infracción rankeada). El Gateway lo lee de Redis (`AccountStatusGlobalFilter`); si la clave no está, ya **no asume `ACTIVE`** — consulta a user-service en vivo (`AccountStatusFallbackClient`, ver §4.3). Se propaga a debate-service vía outbox (`AccountStatusOutboxDispatcher` → `POST /internal/accounts/{sub}/status-changed`) para remover al usuario de los debates que todavía no empezaron (RN-CTA-04).

### 2.4 Mediador curado y disponibilidad (dueño: `debate-service`)

No es un enum, son dos tablas independientes: `curated_mediator` (lista blanca que administra un admin vía `/api/v1/mediators/curated/{sub}`) y `mediator_availability` (franjas horarias que el propio mediador define). La asignación automática (`DebateParticipationService.assignMediator`) cruza: curado + disponible en la franja del debate + sin solapamiento + elegible por MQ (ver §6, RN-MQ-04/RN-MED-*).

### 2.5 Outbox (`OutboxStatus`, dueño de cada instancia: el servicio que lo usa)

```
PENDING → DELIVERED
   ╰────→ FAILED (no reintentable)
```
Mecanismo transversal, no una regla de negocio: ver §5 (Template Method) y §4.2.

### Otros enums de apoyo (sin máquina propia, solo clasificación)
`ParticipantQueueStatus` (`WAITING`/`ACCEPTED`/`WITHDRAWN`), `CheckInMethod` (`GPS`/`MANUAL`), `ResultOutcome` (`WIN`/`DRAW`), `SubscriptionRole` (`LISTENER`/`VOTER`), `VoteType`/`SnapshotRole`/`CreatorRole` (`DEBATTER`/`MEDIATOR`), `DebateFormat` (`PRESENCIAL`/`VIRTUAL`).

---

## 3. Qué hace cada grupo de archivos

### user-service
| Paquete | Qué hace |
|---|---|
| `feature/profile/` | Perfil (`UserProfile`), JIT provisioning al primer touch, cambio de estado de cuenta (`UserProfileService.changeAccountStatus`, dispara el outbox de §2.3), endpoints `/api/v1/users/**`. |
| `feature/scoring/` | DQ/MQ por categoría (`UserCategoryScore`), historial (`UserScoreHistory`), `applied_result` para idempotencia, y **`EloCalculator` + `scoring/service/elo/`** (cálculo Elo, Strategy de redistribución — ver §5). |
| `feature/offenses/` | Una sola ofensa por `(debate, usuario, rol)`. `OffenseService.apply` recalcula **toda la cadena de etapas** del usuario (no solo suma una), con decaimiento temporal y ban/suspensión automáticos. Usa `EloCalculator.hypotheticalWin` para la "ganancia hipotética" de las sanciones de debatiente. |
| `feature/accountoutbox/` | Outbox de cambios de estado de cuenta hacia debate-service (`AccountStatusOutboxDispatcher`, extiende el Template Method compartido). |
| `job/` | `AccountStatusOutboxJob`, `SuspensionExpiryJob` (Quartz). |
| `config/` | Seguridad, Quartz, OpenAPI, cliente OAuth2 hacia debate-service. |

### debate-service
| Paquete | Qué hace |
|---|---|
| `feature/debates/` | El núcleo: `Debate`/`DebateParticipant` (dominio), `DebateParticipationService` (crear/unirse/retirarse/asignar mediador), `DebateStateService` (transiciones de estado), `DebateResultFinalizationService` (consolidar resultado), `DebateReadService` (consultas, usa `Specification` de Spring Data), `DebateCommandFacade` (solo envuelve `createDebate`). |
| `feature/mediators/` | Mediadores curados y disponibilidad (§2.4), `MediatorMqEligibilityPolicy` (piso de MQ exigido según el DQ promedio del debate). |
| `feature/checkin/` | Asistencia por GPS (Haversine ≤100m) o manual del mediador. |
| `feature/places/` | Lugares (Google Places vía Adapter, §5), solo admin puede autorizar lugares nuevos. |
| `feature/categories/`, `feature/distance/` | Categorías (admin) y cálculo de rutas (OSRM, Adapter). |
| `feature/account/` | Recibe el outbox de estado de cuenta de user-service y remueve al usuario de sus debates pendientes (RN-CTA-04, ver código en §2.3). |
| `feature/outbox/` | `DebateOutboxEvent`/`OutboxStatus` (dominio), `DebateOutboxDispatchService` (Template Method), `OffenseOutboxPublisher` (encola ofensas), `VotingWithdrawalOutbox` (encola retiros/cancelaciones hacia Voting). |
| `feature/lifecycle/job/` | `DebateLifecycleJob`: el corazón temporal — asigna mediadores, procesa transiciones, encola resultados finalizados, todo en un mismo tick de 30s. |
| `integration/` | `GooglePlacesAdapter`, `OsrmRouteAdapter`, `UserServiceEligibilityClient`, `VotingServiceClient` — los clientes HTTP hacia afuera. |

### voting-service
| Paquete | Qué hace |
|---|---|
| `feature/snapshot/` | Copia inmutable de participantes/mediador al pasar a `PROGRAMADO` (`DebateSnapshotService`), para no depender de debate-service durante la votación. |
| `feature/session/` | `VotingSession`/`VotingSubscription`, apertura/cierre, `VotingSessionExpiryJob`. |
| `feature/vote/` | `Vote` (unicidad `(session_id, voter_sub, vote_type)`), `VoteResult`/`VoteResultEntry` (tally consolidado). |
| `feature/rating/` | Calificación del mediador (0–5), una por `(debate, votante)`. |

### api-gateway
| Archivo | Qué hace |
|---|---|
| `SecurityConfig` | JWT, denyAll a `/internal/**`, permitAll a lecturas públicas. |
| `RateLimitConfiguration` | `RequestRateLimiter` basado en Redis (burst/replenish configurables por `.env`). |
| `AccountStatusGlobalFilter` + `AccountStatusFallbackClient`/`UserServiceAccountStatusClient` | Lee Redis; si no hay clave, consulta a user-service en vivo (ya no asume `ACTIVE`); si Redis está caído, lee como `SUSPENDED` y rechaza escrituras con 503. |
| `CorrelationIdGlobalFilter` | Propaga `X-Correlation-Id`. |

### debate-common-lib
`common/api/*` = contratos DTO (ninguno es un enum de dominio completo: los campos "tipo"/"rol"/"kind" viajan como `String` a propósito, para no acoplar los enums internos de cada servicio). `common/security/*` = filtros y conversor de rol compartidos. `common/outbox/AbstractOutboxDispatcher` = el Template Method (§5).

---

## 4. Cómo funcionan las integraciones

Tres mecanismos, elegidos a propósito según qué tan tolerante a fallos puede ser cada operación:

### 4.1 Síncronas (HTTP interno, `/internal/**`, rol `service`)
Para decisiones que **no pueden posponerse**: elegibilidad de debatiente/mediador (debate-service → user-service), snapshot/tally de votación (debate-service ⇄ voting-service), estado de cuenta en vivo como fallback (Gateway → user-service). Si la dependencia no responde, la operación **falla cerrado** (503, no se oculta el problema). Protegidas por el rol técnico `service` de Keycloak — ver `docs/roles-servicio.md`: un token con `service` no identifica qué cliente llama ni limita por endpoint, es una limitación conocida y documentada.

### 4.2 Asíncronas (outbox transaccional)
Para consecuencias que **deben aplicarse sí o sí, pero pueden esperar**: resultado final del debate, ofensas, retiro/cancelación hacia Voting, cambio de estado de cuenta hacia Debate. El cambio de negocio y la fila del outbox se graban en la **misma transacción**; un job aparte reintenta con backoff exponencial (tope 1h) hasta entregar. Esto es lo que le da a la plataforma su principal garantía de consistencia eventual sin transacciones distribuidas — ver §5 para el patrón.

### 4.3 El Gateway como integrador transversal
No reenvía internamente nada: agrega `X-Account-Status` y `X-Correlation-Id` a cada request autenticado antes de pasarlo al servicio correspondiente. Desde la fusión reciente, el camino "Redis sin la clave" ya no asume `ACTIVE`: consulta a user-service con un timeout corto (2s) como *fallback* real. El camino "Redis caído de verdad" sigue degradando a `SUSPENDED` en lecturas y 503 en escrituras, y ahora tiene un timeout de conexión/respuesta explícito (1500ms) en vez de depender del default de Lettuce (60s) — esto acota el tiempo de degradación que se había documentado como hallazgo de Pendientes 1. El *rate limiter* de Redis específicamente sigue sin manejo de error ni timeout propio en la configuración: si falla, puede devolver 500 en vez de degradar con control; no hay todavía un test que aísle ese caso.

---

## 5. Patrones de diseño: dónde están y qué aportan

| Patrón | Dónde | Qué aporta en este proyecto |
|---|---|---|
| **Adapter** | `GooglePlacesAdapter`/`GooglePlacesPort`, `OsrmRouteAdapter`/`RouteCalculationPort` | Si mañana cambia el proveedor de mapas o de ruteo, se reemplaza el adapter sin tocar `PlaceService`/`DistanceService`. Los tests de esos servicios ya mockean el puerto, no el proveedor externo. |
| **Chain of Responsibility** | `AccountStatusGlobalFilter`/`CorrelationIdGlobalFilter` (Gateway) + `AccountStatusHeaderFilter`/`CorrelationIdFilter` (common-lib, en user/debate-service) | El mismo cross-cutting concern (propagar correlación, bloquear por estado de cuenta) se resuelve una sola vez con orden explícito, no copiado en cada controller de cada servicio. |
| **Strategy** | `EloDistributionStrategy` (user-service) | `EloCalculator` seleccionaba la regla de reparto de puntos con un `if` embebido. Ahora es un `Map<Integer, EloDistributionStrategy>` por cantidad de debatientes: agregar la regla de 4 participantes (hoy pendiente de acuerdo, RN-ELO-09) es una línea nueva, no reabrir el método de cálculo. |
| **Template Method** | `AbstractOutboxDispatcher` (debate-common-lib) | `DebateOutboxDispatchService` y `AccountStatusOutboxDispatcher` tenían el mismo esqueleto copiado dos veces (buscar lote pendiente, intentar entregar, no dejar que un fallo frene al resto, la misma fórmula de backoff literal). Ahora el esqueleto vive una sola vez; cada uno define solo qué significa "entregar" su propio evento. |

Los dos primeros ya estaban aplicados antes de esta fusión; los dos últimos se agregaron ahora sobre código real que ya existía, sin cambiar ningún comportamiento observable (verificado con los tests existentes). Detalle completo, con ejemplos de código antes/después, en [`docs/patrones-de-diseno.md`](patrones-de-diseno.md).

**Para la defensa:** si piden "patrones de diseño", estos 4 son los defendibles como GoF genuino. El Outbox transaccional (§4.2) y Ports & Adapters (la separación en paquetes `port/out`) son patrones **arquitectónicos**, no GoF — mencionarlos aparte si la rúbrica los acepta, pero no contarlos como los mismos 2-4 que piden.

---

## 6. Reglas de negocio: catálogo y qué queda abierto

Fuente: `docs/acuerdo/Contexto.txt` (RN01–RN04, nivel alto) y `docs/acuerdo/vista-funcional-v3.md` (`RN-XXX-nn`, detalle). Donde hay una decisión local sin acuerdo formal de cátedra, está en `docs/decisiones-pendiente5.md` y se marca abajo como **(decisión local)**.

### Implementadas y verificadas
| Regla | Qué dice | Dónde |
|---|---|---|
| RN01 / RN-CTA-02/03 | Cuenta `BANNED` → 403; `SUSPENDED` → solo oyente/votante | `AccountStatusGlobalFilter`, `AccountStatusHeaderFilter` |
| RN-CTA-04 | Suspender/banear remueve de los debates no iniciados | `DebateAccountStatusService` (§2.3) |
| RN02 / RN-VOT-05 | Un voto por `(sesión, votante, tipo)` | constraint `uk_vote_session_voter_type` + 409 |
| RN03 / RN-EST-01..08 | Transiciones temporales del debate | `DebateStateService`, `DebateParticipationService` (§2.1) |
| RN04 | Resultado idempotente vía `applied_result` + outbox | `DebateResultFinalizationService`, `UserScoringService` |
| RN-ELO-01..08 | Elo con K variable, piso 0, +5 a K en diferencia 190–200 | `EloCalculator` |
| RN-ELO-09 (3 participantes) | 80%/balance/65% | `ThreeParticipantEloDistributionStrategy` |
| RN-MQ-01/02 | Calificación 0–5 → puntos MQ, promedio + delta DQ | `VotingService`, `UserScoringService` |
| RN-MQ-04 | Piso de MQ para mediar un rankeado según DQ promedio | `MediatorMqEligibilityPolicy` |
| RN-MED-01..07 | Asignación automática, renuncia, sin solapamiento | `DebateParticipationService.assignMediator` |
| RN-PEN-01..08 | Penalizaciones por cancelación/ausencia, escalado, decaimiento | `OffenseService` |
| RN-CAS-01..08 | Casuales no tocan DQ/MQ, reporte asíncrono, requisito de progreso por categoría | `OffenseService`, outbox casual |
| RN-GEO-01..05 | Lugares por admin, Haversine ≤100m, check-in manual auditado | `PlaceService`, `DebateCheckInService` |
| RN-MS-01..03 | Muerte súbita 5 min ante empate | `VotingService` **(decisión local: alcance exacto en `decisiones-pendiente5.md`)** |
| RN-CTA-05 | Categorías administradas por `admin` | `CategoryController` (alta/edición ya expuestas) |

### Abiertas — con las opciones que existen hoy

| Punto `[A DEFINIR]`/`[PROPUESTA]` | Opciones sobre la mesa | Estado actual del código |
|---|---|---|
| **RN-ELO-09, 4 debatientes sin empate** | (a) la banda 80/balance/65 extendida a 4 puestos, (b) Elo pairwise estándar sin redistribuir | Hoy usa **(b)**: `DefaultEloDistributionStrategy` (sin redistribuir). La opción (a) quedó descartada por decisión local (`decisiones-pendiente5.md`), pero sigue sin acuerdo formal de cátedra. |
| **Empates parciales** (p. ej. 2º y 3º empatan) | (a) pairwise con 0,5 en el par empatado, (b) alguna redistribución especial | **(a)**, ya implementado y testeado (`aPartialTieOnlyDrawsThePairThatSharesAPlacement`). |
| **Condición `ACEPTANDO` → `PROGRAMADO`** | la propuesta del documento es "≥2 debatientes + mediador asignado" | Implementado así; falta la confirmación formal de cátedra sobre si corresponde a T−30 exacto. |
| **+5 a K por diferencia 190–200 (RN-ELO-08)** | (a) a ambos debatientes, (b) solo al de menor DQ | Implementado como **(a)**, a ambos (ver `EloCalculator.isNearMaximumAllowedDelta`, se aplica dentro del loop por participante sin distinguir). |
| **Mediador no cierra ni extiende al vencer el tiempo** | (a) cierre automático por job, (b) queda abierto indefinidamente | **(a)** por decisión local; el job puede forzar el cierre. |
| **Registro de asistencia con pub/sub** | (a) sí, solo para distribuir eventos de debatientes/mediador (no como mecanismo de registro), (b) no implementarlo | No implementado todavía; sigue como extensión fuera del MVP actual. |
| **Correo verificado para toda la cuenta vs. solo para votar/calificar** | el compromiso con cátedra pide verificación para *todo* `user`; la decisión local permite usar la cuenta sin verificar y solo exige verificación para votar/calificar | Implementado como la decisión local; es un desvío documentado a comunicar. |
| **Rol técnico `service`** | Contexto.txt no lo menciona como rol global | Implementado (necesario para `/internal/**`); desvío documentado en `docs/roles-servicio.md`. |
| **Virtuales: control de acceso al enlace** | (a) público en la respuesta del debate, (b) restringido a usuarios autorizados | Ya migrado a **(b)** (restringido en el detalle); falta validar ese control con infraestructura real. |

**Para la defensa:** cuando pregunten por una regla marcada `[A DEFINIR]`/`[PROPUESTA]`, la respuesta correcta es "elegimos X como decisión local del equipo, documentada en `decisiones-pendiente5.md`, pendiente de que la cátedra la confirme" — nunca presentarla como un acuerdo cerrado.

---

## 7. Probar el recorrido completo rápido (sin esperar los tiempos reales)

El recorrido de `postman/README.md` tal como está escrito tarda **~90 minutos reales** (creación con más de 1h de anticipación, T−30, T, sesión de hasta 15 min, ventana de calificación de 10 min). Para desarrollo y pruebas del equipo no hace falta esperar eso: se puede usar la misma técnica que ya usa `PlatformPostgresIT` contra Postgres real — escribir directo en la base los campos de tiempo para que el **próximo tick real de Quartz** encuentre la condición ya cumplida, en vez de esperar el reloj de pared. Ningún paso HTTP se simula: siguen siendo requests reales contra Gateway/Keycloak/los servicios; solo se acelera la espera.

**Importante:** esto es una herramienta de desarrollo/QA, no el recorrido que hay que mostrarle a la cátedra. Para la demostración final hay que correr el recorrido real sin ningún atajo, tal como pide `postman/README.md`.

### Por qué tarda tanto (y qué se adelanta en cada punto)

| Espera real | Cuánto | Qué se adelanta |
|---|---|---|
| Anticipación mínima para crear el debate | >1h (validación de negocio, no se puede evitar) | Nada: crear con `scheduledStart` a ~65 min, igual que siempre |
| Asignación automática de mediador (`SOLICITADO`→`ACEPTANDO`) | hasta 30s (tick de `debate-lifecycle-trigger`) | Nada, ya es rápido — solo hay que esperar el tick |
| T−30 (`ACEPTANDO`→`PROGRAMADO`) | ~35 min | `UPDATE db_debate.debate SET scheduled_start = now() + interval '10 minutes' WHERE id = '<id>';` y esperar el próximo tick (≤30s) |
| T (`PROGRAMADO`→`EN_CURSO`) | ~30 min más | `UPDATE db_debate.debate SET scheduled_start = now() - interval '1 second' WHERE id = '<id>';` y esperar el próximo tick (≤30s) |
| Cierre de la sesión de votación | hasta 15 min (configurable) | Abrir la sesión con `"durationMinutes": 1` (el mínimo permitido) en vez de 15; el cierre real tarda ese 1 minuto + hasta 10s de `voting-session-expiry-trigger` |
| Ventana de calificación del mediador | 10 min fijos (`MEDIATOR_RATING_WINDOW`) | `UPDATE db_voting.vote_result SET calculated_at = now() - interval '11 minutes' WHERE debate_id = '<id>';` y esperar el próximo tick (≤30s de `debate-lifecycle-trigger` + ≤10s de `debate-outbox-trigger`) |

Con esto, un recorrido completo (creación → `FINALIZADO`) sale en **3-4 minutos reales** en vez de 90.

### Paso a paso

1. **Tokens + provisioning JIT** de cada actor que se vaya a usar (admin, mediador, 2 debatientes, 1 votante): un `GET /api/v1/users/me` con cada token antes de usarlo, igual que la carpeta 2 de Postman. Si se salta este paso, el `join`/la asignación de mediador falla con 403 porque el perfil no existe todavía en user-service.
2. Admin habilita al mediador: `PUT /api/v1/mediators/curated/{sub}`. El mediador configura disponibilidad amplia (varias horas): `PUT /api/v1/mediators/me/availability` con un intervalo que cubra bien el `scheduledStart`/`scheduledEnd` del debate.
3. Crear el debate con `scheduledStart` a +65 min (pasa la validación de "más de 1h"). Para simplificar, usar formato `VIRTUAL` (evita depender del geofence GPS del check-in presencial — el mediador registra la asistencia manual igual).
4. `join` del segundo debatiente + `PUT .../stance` de ambos.
5. Esperar `ACEPTANDO` (poll a `GET /api/v1/debates/{id}`, cada 5s, hasta 1 min).
6. **Adelantar a T−30** (tabla de arriba) y esperar `PROGRAMADO`.
7. Suscribir al votante (`PUT /api/v1/votes/debates/{id}/subscription`) y hacer el check-in manual del mediador y los 2 debatientes (`POST /api/v1/debates/{id}/check-in/manual`) — esto tiene que pasar **mientras está `PROGRAMADO`**, antes de adelantar a T.
8. **Adelantar a T** (tabla de arriba) y esperar `EN_CURSO`.
9. Abrir la sesión de votación con `"durationMinutes": 1`. Votar.
10. Cerrar la discusión (`POST /api/v1/debates/{id}/close`) — se puede hacer en cualquier momento mientras está `EN_CURSO`, no hace falta esperar a que cierre la sesión.
11. Esperar a que la sesión cierre y tallee sola (real, ~70-90s: 1 min de duración + hasta 10s del job). Se puede chequear con `select count(*) from db_voting.vote_result where debate_id='<id>';` hasta que de 1.
12. **Recién ahí** calificar al mediador (`POST /api/v1/votes/debates/{id}/mediator-rating`) — calificar antes de que exista `vote_result` da **409** ("la calificación se habilita cuando termina la última votación"), no es un bug, es la regla.
13. **Saltar la ventana de calificación de 10 min** (tabla de arriba) y esperar `FINALIZADO`.

### Herramientas

- Los `UPDATE` se corren directo contra el contenedor de Compose: `docker exec tp-back-postgres-1 psql -U debates -d debates -c "UPDATE ..."` (o con cualquier cliente SQL apuntando al mismo Postgres).
- Para automatizar todo el flujo con `curl` (sin Postman ni navegador), hay un script de referencia documentado en `docs/evidencia-integral-2026-11-25.md` §2 — mismo enfoque, ya probado de punta a punta.
- Para la carga de votos a escala en el paso 9, reusar `load-tests/k6/vote-concurrency.js` (ver `docs/patrones-de-diseno.md` y la evidencia integral) en vez de votar a mano.

---

## 8. Qué mirar antes de exponer

1. **No afirmar que algo "ya está" sin revisar `docs/estado-implementacion.md`**: tiene fecha de corte y distingue lo comprobado de lo asumido.
2. **Evidencia de ejecución real** (no solo tests con dobles) está en `docs/evidencia-integral-2026-11-25.md`: Compose desde volumen limpio, migraciones sobre base existente, Gateway contra Keycloak/Redis/Postgres reales, concurrencia de voto a escala con k6, y el hallazgo pendiente (rate limiter de Redis sin manejo de error propio — trasladarlo a Pendientes 2 si preguntan).
3. **Las diferencias con los documentos de cátedra** (no inventos, desvíos reales y conscientes) están en `docs/auditoria-contexto.md` — tenerlas a mano si preguntan por qué el código no coincide 1:1 con `Contexto.txt` en algún punto.
4. **No prometer la rúbrica completa**: la propia rúbrica dice que sus ponderaciones requieren aprobación de la cátedra; no presentarla como puntaje garantizado.
