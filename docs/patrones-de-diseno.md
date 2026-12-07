# Patrones de diseño aplicados

Inventario de los patrones de diseño (GoF) aplicados deliberadamente en el código, con dónde están y qué problema resuelven. No incluye lo que da "gratis" el framework por usarlo de forma estándar (un `@Service` o un `@Repository` de Spring Data JPA básico no cuenta como patrón propio).

## Ya existentes antes de este relevamiento

### Adapter

Traduce la API de un proveedor externo al contrato de dominio del servicio, aislando el resto del código de ese proveedor concreto.

- [`GooglePlacesAdapter`](../debate-service/src/main/java/ar/edu/debates/debate/integration/googlemaps/GooglePlacesAdapter.java) implementa [`GooglePlacesPort`](../debate-service/src/main/java/ar/edu/debates/debate/feature/places/port/out/GooglePlacesPort.java): adapta la respuesta de Google Places a `PlaceDetails`.
- [`OsrmRouteAdapter`](../debate-service/src/main/java/ar/edu/debates/debate/integration/osrm/OsrmRouteAdapter.java) implementa [`RouteCalculationPort`](../debate-service/src/main/java/ar/edu/debates/debate/feature/distance/port/out/RouteCalculationPort.java): adapta la respuesta de OSRM a `Route`.

Ambos viven en `integration/<proveedor>/` (capa externa), implementan un puerto definido en `feature/<dominio>/port/out/` (capa de dominio), y traducen errores del proveedor a excepciones propias (`DebateDependencyException`, `DebateDomainException`). No es un patrón aplicado a todas las integraciones del repo: `UserResultClient` y `VotingServiceClient` no pasan por ningún puerto propio.

### Chain of Responsibility

Cada filtro decide, en un orden explícito, si corta la cadena con una respuesta propia o delega en el siguiente.

- Gateway: [`AccountStatusGlobalFilter`](../api-gateway/src/main/java/ar/edu/debates/gateway/filter/AccountStatusGlobalFilter.java) (corta con 403 si la cuenta está `BANNED`, o con 503 si Redis falla en una escritura) y el filtro de correlation-id, ambos con orden fijado vía `Ordered`.
- `debate-common-lib`, usado por `user-service` y `debate-service`: `AccountStatusHeaderFilter` y `CorrelationIdFilter` (`OncePerRequestFilter`), con el mismo rol.

La infraestructura de "cadena de filtros" la da el framework (`GatewayFilterChain`, `FilterChain` de servlet); lo propio es decidir qué filtros existen, en qué orden y cuándo cada uno corta la cadena, aplicado de forma consistente en los 3 servicios.

## Agregados en esta revisión

### Strategy — distribución de puntos Elo según cantidad de debatientes

**Problema:** `EloCalculator.calculateDeltas` calcula primero un delta "uno contra todos" por cada debatiente, y después algunos casos redistribuyen ese total según la cantidad de participantes (RN-ELO-09: para 3 debatientes con puestos distintos, 80% de las ganancias al primero, 65% de las pérdidas al tercero). Antes de este cambio esa redistribución era un `if (participants.size() == 3 && ...)` en el medio del método; el caso de 4 debatientes sigue sin regla acordada con la cátedra (`[A DEFINIR]` en [`estado-implementacion.md`](estado-implementacion.md)), y no había ningún lugar obvio donde agregarla el día que se defina.

**Solución:** interfaz [`EloDistributionStrategy`](../user-service/src/main/java/ar/edu/debates/user/feature/scoring/service/elo/EloDistributionStrategy.java) con el método `redistribute(participants, rawDeltas, draw)`, y dos implementaciones:

- [`DefaultEloDistributionStrategy`](../user-service/src/main/java/ar/edu/debates/user/feature/scoring/service/elo/DefaultEloDistributionStrategy.java): sin redistribución (devuelve los deltas tal cual). Se usa para 2 debatientes y, por ahora, también para 4 — hasta que se defina su regla propia.
- [`ThreeParticipantEloDistributionStrategy`](../user-service/src/main/java/ar/edu/debates/user/feature/scoring/service/elo/ThreeParticipantEloDistributionStrategy.java): la regla RN-ELO-09 ya existente, movida sin cambios de comportamiento.

`EloCalculator` selecciona la estrategia con un `Map<Integer, EloDistributionStrategy>` indexado por cantidad de debatientes, con `DefaultEloDistributionStrategy` como valor por defecto:

```java
private static final Map<Integer, EloDistributionStrategy> DISTRIBUTION_STRATEGIES =
        Map.of(3, new ThreeParticipantEloDistributionStrategy());
...
EloDistributionStrategy strategy = DISTRIBUTION_STRATEGIES.getOrDefault(participants.size(), DEFAULT_DISTRIBUTION_STRATEGY);
return strategy.redistribute(participants, deltas, draw);
```

El día que la cátedra acuerde la regla para 4 debatientes, agregar la estrategia nueva es una línea (`4, new FourParticipantEloDistributionStrategy()`); no hace falta tocar `EloCalculator` de nuevo. El comportamiento actual no cambió: `EloCalculatorTest` sigue pasando sin modificar sus aserciones.

### Template Method — despacho de eventos del Outbox

**Problema:** `debate-service` ([`DebateOutboxDispatchService`](../debate-service/src/main/java/ar/edu/debates/debate/feature/outbox/service/DebateOutboxDispatchService.java)) y `user-service` ([`AccountStatusOutboxDispatcher`](../user-service/src/main/java/ar/edu/debates/user/feature/accountoutbox/service/AccountStatusOutboxDispatcher.java)) implementan el mismo patrón de integración (Outbox transaccional) con el mismo esqueleto copiado dos veces: leer un lote de eventos con el próximo intento vencido, intentar entregar cada uno sin que el fallo de uno frene a los demás, y la misma fórmula de backoff exponencial (`Math.min(3600, 1L << min(attempt,12))`, literal en ambos archivos).

**Solución:** [`AbstractOutboxDispatcher<E>`](../debate-common-lib/src/main/java/ar/edu/debates/common/outbox/AbstractOutboxDispatcher.java) en `debate-common-lib` (la única dependencia común a ambos servicios), con el método final `dispatch(Instant now)` como *template*:

```java
public final int dispatch(Instant now) {
    List<E> pending = fetchPending(now);
    for (E event : pending) {
        try {
            attempt(event);
        } catch (RuntimeException exception) {
            log.error("No se pudo procesar el evento outbox {}", event, exception);
        }
    }
    return pending.size();
}

protected abstract List<E> fetchPending(Instant now);
protected abstract void attempt(E event);
protected static long backoffSeconds(int attempt) { ... } // fórmula compartida
```

Cada despachador concreto define `fetchPending` (su propia consulta paginada) y `attempt` (qué significa entregar su evento y cómo clasifica un fallo como reintentable o definitivo sobre su propia entidad JPA — `DebateOutboxEvent` tiene además un estado `FAILED` definitivo y una postergación propia para preservar el orden de las ofensas, que `AccountStatusEvent` no necesita). Lo que antes eran dos implementaciones completas del mismo esqueleto ahora es una base compartida más dos implementaciones que solo tienen la parte que de verdad es distinta.

Se corrigieron en el mismo cambio los dos puntos que antes llamaban al método público con nombres distintos (`dispatchDueEvents` en el job de debate-service, `dispatch` en el de user-service): ambos quedaron unificados en `dispatch(Instant)`, heredado de la clase base. No se agregó ningún método puente para no exponerse a la limitación conocida de Spring AOP con la auto-invocación (un método sin `@Transactional` que llama a `this.otroMétodoAnotado(...)` no dispara el aspecto transaccional de ese segundo método).

Comportamiento preservado: las 5 pruebas de `DebateOutboxDispatchServiceTest` y las 2 de `AccountStatusOutboxTest` pasan sin modificar sus aserciones, igual que `PlatformPostgresIT` contra Postgres real. Un efecto secundario deliberado: antes, una falla de base de datos *durante el registro del resultado* en `AccountStatusOutboxDispatcher` no tenía ninguna red de contención y podía interrumpir el resto del lote; con la clase base compartida, ambos despachadores quedan parejos en ese punto (la falla queda en el log y el lote sigue).

## Dónde seguir

- [`estado-implementacion.md`](estado-implementacion.md) referencia este documento en la sección de reputación y de contratos compartidos.
- Si se agrega la regla de 4 debatientes (RN-ELO-09 completo), implementarla como una `EloDistributionStrategy` nueva y sumarla al mapa de `EloCalculator`; no reabrir el método de cálculo de deltas.
