package ar.edu.debates.common.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccountStatusHeaderFilterTest {
    private final AccountStatusHeaderFilter filter = new AccountStatusHeaderFilter();

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void rejectsAuthenticatedRequestsWithoutGatewayAccountStatus() throws Exception {
        authenticate("ROLE_USER");
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/debates");
        MockHttpServletResponse response = new MockHttpServletResponse();
        var chainInvoked = new boolean[1];

        filter.doFilter(request, response, (req, res) -> chainInvoked[0] = true);

        assertEquals(403, response.getStatus());
        assertFalse(chainInvoked[0]);
    }

    @Test
    void allowsSuspendedUsersToVoteButBlocksDebateCreation() throws Exception {
        authenticate("ROLE_USER");
        MockHttpServletRequest voteRequest = new MockHttpServletRequest("POST", "/api/v1/votes");
        voteRequest.addHeader(AccountStatusHeaderFilter.HEADER_NAME, "SUSPENDED");
        MockHttpServletResponse voteResponse = new MockHttpServletResponse();
        var voteChainInvoked = new boolean[1];
        filter.doFilter(voteRequest, voteResponse, (req, res) -> voteChainInvoked[0] = true);

        MockHttpServletRequest createRequest = new MockHttpServletRequest("POST", "/api/v1/debates");
        createRequest.addHeader(AccountStatusHeaderFilter.HEADER_NAME, "SUSPENDED");
        MockHttpServletResponse createResponse = new MockHttpServletResponse();
        var createChainInvoked = new boolean[1];
        filter.doFilter(createRequest, createResponse, (req, res) -> createChainInvoked[0] = true);

        assertTrue(voteChainInvoked[0]);
        assertEquals(403, createResponse.getStatus());
        assertFalse(createChainInvoked[0]);
    }

    @Test
    void allowsSuspendedUsersToRateMediators() throws Exception {
        authenticate("ROLE_USER");
        MockHttpServletRequest request = new MockHttpServletRequest(
                "POST", "/api/v1/votes/debates/debate-1/mediator-rating");
        request.addHeader(AccountStatusHeaderFilter.HEADER_NAME, "SUSPENDED");
        MockHttpServletResponse response = new MockHttpServletResponse();
        var chainInvoked = new boolean[1];

        filter.doFilter(request, response, (req, res) -> chainInvoked[0] = true);

        assertTrue(chainInvoked[0]);
        assertEquals(200, response.getStatus());
    }

    private static void authenticate(String... authorities) {
        var authentication = new TestingAuthenticationToken("user", "token", authorities);
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
