package ar.edu.debates.common.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;

/**
 * Template Method del patrón Outbox transaccional, compartido por los despachadores
 * de debate-service ({@code DebateOutboxDispatchService}) y de user-service
 * ({@code AccountStatusOutboxDispatcher}). Ambos repiten exactamente el mismo
 * esqueleto: leer un lote de eventos con el próximo intento vencido, intentar
 * entregar cada uno, y no dejar que el fallo de un evento interrumpa el resto del
 * lote. Esta clase fija ese esqueleto en {@link #dispatch}; cada subclase decide
 * cómo busca sus pendientes y qué significa "intentar entregar" un evento propio
 * (incluye clasificar si corresponde reintentar con backoff o marcar el fallo como
 * definitivo, sobre su propia entidad JPA).
 *
 * <p>Las excepciones que no previó la subclase durante el registro del resultado
 * (por ejemplo, una falla de base de datos justo al marcar el evento como
 * entregado) se tratan como imprevistas: quedan en el log y no se interpretan como
 * un fallo de entrega del evento, para no reintentar con una base de datos que en
 * ese momento no responde.
 *
 * @param <E> el tipo (normalmente un record inmutable) con los datos de un evento
 *            pendiente, tal como lo expone la subclase.
 */
public abstract class AbstractOutboxDispatcher<E> {
    private static final Logger log = LoggerFactory.getLogger(AbstractOutboxDispatcher.class);
    private static final long MAX_BACKOFF_SECONDS = 3600;

    protected final TransactionTemplate transactions;

    protected AbstractOutboxDispatcher(PlatformTransactionManager transactionManager) {
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public final int dispatch(Instant now) {
        List<E> pending = fetchPending(now);
        for (E event : pending) {
            try {
                attempt(event, now);
            } catch (RuntimeException exception) {
                log.error("No se pudo procesar el evento outbox {}", event, exception);
            }
        }
        return pending.size();
    }

    /** Busca, en su propia transacción corta, hasta un lote de eventos pendientes vencidos. */
    protected abstract List<E> fetchPending(Instant now);

    /**
     * Intenta entregar un evento y registra el resultado sobre su propia entidad:
     * entregado, reintento con backoff, fallo definitivo, o una postergación propia
     * del dominio (p. ej. para preservar el orden de entrega). La entrega en sí debe
     * ocurrir fuera de cualquier transacción abierta por esta clase. {@code now} es
     * el instante único del lote completo (el mismo que recibió {@link #fetchPending}),
     * para no resamplear el reloj por cada evento dentro de la misma corrida.
     */
    protected abstract void attempt(E event, Instant now);

    /** Backoff exponencial compartido por ambos despachadores, con tope de una hora. */
    protected static long backoffSeconds(int attempt) {
        return Math.min(MAX_BACKOFF_SECONDS, 1L << Math.min(attempt, 12));
    }
}
