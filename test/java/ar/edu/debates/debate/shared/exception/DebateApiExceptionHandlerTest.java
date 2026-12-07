package ar.edu.debates.debate.shared.exception;

import ar.edu.debates.debate.service.DebateRuleViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.*;

class DebateApiExceptionHandlerTest {
    @Test
    void dependencyErrorUsesProblemDetailAndRetryAfter() {
        var request = new MockHttpServletRequest("POST", "/api/debates");
        request.addHeader("X-Correlation-Id", "test-123");
        var response = new DebateApiExceptionHandler().dependencyFailure(
                new DebateDependencyException("Dependency unavailable", null), request);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertEquals("30", response.getHeaders().getFirst("Retry-After"));
        assertEquals("test-123", response.getBody().getProperties().get("correlationId"));
        assertEquals("SERVICE_UNAVAILABLE", response.getBody().getProperties().get("code"));
        assertEquals("/api/debates", response.getBody().getInstance().toString());
    }

    @Test
    void dqRuleViolationReturns422WithCorrelationId() {
        var response = new DebateApiExceptionHandler().ruleViolation(
                new DebateRuleViolationException("DQ"), new MockHttpServletRequest("POST", "/api/debates"));
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, response.getStatusCode());
        assertNotNull(response.getBody().getProperties().get("correlationId"));
    }
}
