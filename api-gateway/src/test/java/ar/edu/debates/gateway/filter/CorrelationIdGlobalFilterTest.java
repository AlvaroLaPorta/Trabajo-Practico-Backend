package ar.edu.debates.gateway.filter;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class CorrelationIdGlobalFilterTest {
    private final CorrelationIdGlobalFilter filter = new CorrelationIdGlobalFilter();

    @Test
    void forwardsAValidIdAndReturnsItInTheResponse() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.method(HttpMethod.GET, "/api/v1/debates")
                .header(CorrelationIdGlobalFilter.HEADER_NAME, "trace-123").build());
        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();

        filter.filter(exchange, correlated -> {
            downstream.set(correlated);
            return correlated.getResponse().setComplete();
        }).block();

        assertEquals("trace-123", downstream.get().getRequest().getHeaders()
                .getFirst(CorrelationIdGlobalFilter.HEADER_NAME));
        assertEquals("trace-123", exchange.getResponse().getHeaders()
                .getFirst(CorrelationIdGlobalFilter.HEADER_NAME));
    }

    @Test
    void replacesAnInvalidIdAndPropagatesTheSafeValue() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/debates")
                .header(CorrelationIdGlobalFilter.HEADER_NAME, "bad\r\nid").build());
        AtomicReference<String> forwardedId = new AtomicReference<>();

        filter.filter(exchange, correlated -> {
            forwardedId.set(correlated.getRequest().getHeaders()
                    .getFirst(CorrelationIdGlobalFilter.HEADER_NAME));
            return correlated.getResponse().setComplete();
        }).block();

        assertNotNull(forwardedId.get());
        assertEquals(forwardedId.get(), exchange.getResponse().getHeaders()
                .getFirst(CorrelationIdGlobalFilter.HEADER_NAME));
    }
}
