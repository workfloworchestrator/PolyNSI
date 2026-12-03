package nl.surf.polynsi.dds;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;

class DdsPathsTest {

    private final DdsPaths paths = new DdsPaths(new DdsProperties());

    @ParameterizedTest(name = "{0} is a DDS path: {1}")
    @CsvSource({
        // the endpoints, and anything below them
        "/dds, true",
        "/dds/subscriptions, true",
        "/dds/subscriptions/0c3f7a52, true",
        "/dds/unknown, true",
        "/dds/subscriptions/, true",
        "/discovery, true",
        "/discovery/, true",
        "/topology, true",
        "/topology/x, true",
        // what a prefix check on the raw URI would miss, and that Spring MVC still routes to the controller
        "/topology;x=y, true",
        "/discovery;jsessionid=1, true",
        "/dds;x=y/subscriptions, true",
        "/dds/subscriptions;x=y, true",
        "/%64ds/subscriptions, true",
        "/dds/%2e%2e/x, true",
        // other paths
        "/soap, false",
        "/soap/connection/provider, false",
        "/ddsx, false",
        "/dds-x/subscriptions, false",
        "/topology2, false",
        "/discoveryx, false",
        "/, false",
    })
    void followsTheRulesOfTheMvcMapping(String uri, boolean ddsPath) {
        assertEquals(ddsPath, paths.matches(new MockHttpServletRequest("GET", uri)));
    }
}
