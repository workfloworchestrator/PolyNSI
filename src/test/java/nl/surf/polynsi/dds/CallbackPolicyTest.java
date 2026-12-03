package nl.surf.polynsi.dds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import nl.surf.polynsi.SoapClientSsl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CallbackPolicyTest {

    private static CallbackPolicy policy(boolean sslRequired, String... prefixes) {
        DdsProperties properties = new DdsProperties();
        properties.setAllowedCallbackPrefixes(List.of(prefixes));
        return new CallbackPolicy(properties, new SoapClientSsl(null, sslRequired));
    }

    @ParameterizedTest
    @CsvSource({
        // at and below the prefix path
        "https://dds.example.org/dds/, https://dds.example.org/dds/notifications, true",
        "https://dds.example.org/dds, https://dds.example.org/dds, true",
        "https://dds.example.org/dds, https://dds.example.org/dds/notifications, true",
        "https://dds.example.org, https://dds.example.org/anything, true",
        "https://dds.example.org, https://dds.example.org, true",
        // scheme and host are compared case-insensitively, the default port is the https port
        "https://DDS.example.org:443/dds, HTTPS://dds.example.org/dds/n, true",
        // a plain string prefix would let these through
        "https://dds.example.org, https://dds.example.org.evil.example/n, false",
        "https://dds.example.org, https://dds.example.org@evil.example/n, false",
        "https://dds.example.org/dds, https://dds.example.org/dds-evil/n, false",
        "https://dds.example.org/dds/, https://dds.example.org/dds/../admin, false",
        "https://dds.example.org/dds/, https://dds.example.org/dds/%2e%2e/admin, false",
        // another port, another scheme, another path, no URL at all
        "https://dds.example.org/dds, https://dds.example.org:8443/dds/n, false",
        "https://dds.example.org/dds, http://dds.example.org/dds/n, false",
        "https://dds.example.org/dds, https://dds.example.org/other, false",
        "https://dds.example.org/dds, 'not a url', false",
        "https://dds.example.org/dds, file:///etc/passwd, false",
    })
    void coversOnlyWhatThePrefixNames(String prefix, String callback, boolean allowed) {
        assertEquals(allowed, policy(false, prefix).allows(callback));
    }

    @Test
    void noPrefixesAllowNothing() {
        assertFalse(policy(false).allows("https://dds.example.org/dds/notifications"));
    }

    @Test
    void httpIsRefusedWhenOutboundTlsIsRequired() {
        assertTrue(policy(false, "http://localhost:8080/").allows("http://localhost:8080/n"));
        assertFalse(policy(true, "http://localhost:8080/").allows("http://localhost:8080/n"));
    }

    @Test
    void aPrefixThatIsNoUrlFailsAtStartup() {
        assertThrows(IllegalArgumentException.class, () -> policy(false, "dds.example.org"));
    }
}
