package ar.edu.debates.common.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CorrelationIdClientHttpRequestInterceptorTest {
    @AfterEach
    void clearMdc() {
        MDC.remove(CorrelationId.MDC_KEY);
    }

    @Test
    void propagatesTheCurrentCorrelationIdToInternalHttpCalls() throws Exception {
        var request = mock(ClientHttpRequest.class);
        var execution = mock(ClientHttpRequestExecution.class);
        var response = mock(ClientHttpResponse.class);
        when(request.getHeaders()).thenReturn(new org.springframework.http.HttpHeaders());
        when(execution.execute(eq(request), any(byte[].class))).thenReturn(response);
        MDC.put(CorrelationId.MDC_KEY, "request-123");

        new CorrelationIdConfiguration().correlationIdClientHttpRequestInterceptor()
                .intercept(request, new byte[0], execution);

        assertEquals("request-123", request.getHeaders().getFirst(CorrelationId.HEADER_NAME));
        verify(execution).execute(eq(request), any(byte[].class));
    }
}
