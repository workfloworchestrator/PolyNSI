package nl.surf.polynsi.dds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import javax.security.auth.x500.X500Principal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class DdsRequestLogFilterTest {

    private final DdsRequestLogFilter filter = new DdsRequestLogFilter(new DdsPaths(new DdsProperties()));

    private List<String> logged(MockHttpServletRequest request, MockFilterChain chain) throws Exception {
        try (LogCapture log = new LogCapture(DdsRequestLogFilter.class)) {
            filter.doFilter(request, new MockHttpServletResponse(), chain);
            return log.messages();
        }
    }

    @Test
    void theClientDnThatDdsAuthorizationFoundIsLogged() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/topology");
        request.setAttribute(DdsAuthorization.CLIENT_ATTRIBUTE, new X500Principal("CN=nsi-dds,O=SURF,C=NL"));

        List<String> messages = logged(request, new MockFilterChain());

        assertEquals(1, messages.size());
        assertTrue(
                messages.getFirst().contains("DDS GET /topology: status 200, client CN=nsi-dds,O=SURF,C=NL"),
                messages.getFirst());
    }

    @Test
    void noClientIsLoggedWhenNoneIsKnown() throws Exception {
        List<String> messages = logged(new MockHttpServletRequest("GET", "/topology"), new MockFilterChain());

        assertEquals(1, messages.size());
        assertFalse(messages.getFirst().contains("client"), messages.getFirst());
    }

    // A path parameter does not hide a DDS call from the log.
    @ParameterizedTest
    @ValueSource(strings = {"/topology;x=y", "/dds;x=y/subscriptions"})
    void aCallWithAPathParameterIsLogged(String uri) throws Exception {
        assertEquals(
                1,
                logged(new MockHttpServletRequest("GET", uri), new MockFilterChain())
                        .size());
    }

    @Test
    void otherPathsAreNotLogged() throws Exception {
        assertEquals(
                0,
                logged(new MockHttpServletRequest("GET", "/soap"), new MockFilterChain())
                        .size());
    }

    @Test
    void anExceptionThatLeavesTheFilterIsLoggedAsStatus500() throws Exception {
        MockFilterChain failing = new MockFilterChain(new HttpServlet() {
            @Override
            protected void service(HttpServletRequest request, HttpServletResponse response) throws ServletException {
                throw new ServletException("broken");
            }
        });
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/topology");
        List<String> messages;
        try (LogCapture log = new LogCapture(DdsRequestLogFilter.class)) {
            assertThrows(
                    ServletException.class, () -> filter.doFilter(request, new MockHttpServletResponse(), failing));
            messages = log.messages();
        }

        assertEquals(1, messages.size());
        assertTrue(messages.getFirst().contains("status 500"), messages.getFirst());
    }
}
