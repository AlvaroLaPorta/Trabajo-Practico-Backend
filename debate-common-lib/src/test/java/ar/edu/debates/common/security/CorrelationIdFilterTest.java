package ar.edu.debates.common.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CorrelationIdFilterTest {
    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @AfterEach
    void clearMdc() {
        MDC.remove(CorrelationId.MDC_KEY);
    }

    @Test
    void preservesAValidIdInResponseAndMdcThenClearsIt() throws Exception {
        MockHttpServletRequest request = request("client.request-42");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) ->
                assertEquals("client.request-42", MDC.get(CorrelationId.MDC_KEY)));

        assertEquals("client.request-42", response.getHeader(CorrelationId.HEADER_NAME));
        assertNull(MDC.get(CorrelationId.MDC_KEY));
    }

    @Test
    void replacesAnInvalidIdWithASafeGeneratedId() throws Exception {
        MockHttpServletRequest request = request("bad\r\nid");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            String id = MDC.get(CorrelationId.MDC_KEY);
            assertNotNull(id);
            assertTrue(id.matches("[A-Za-z0-9._-]{1,128}"));
        });

        assertNotNull(response.getHeader(CorrelationId.HEADER_NAME));
        assertNull(MDC.get(CorrelationId.MDC_KEY));
    }

    private static MockHttpServletRequest request(String id) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(CorrelationId.HEADER_NAME, id);
        return request;
    }
}
