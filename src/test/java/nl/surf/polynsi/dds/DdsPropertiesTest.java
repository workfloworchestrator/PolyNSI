package nl.surf.polynsi.dds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class DdsPropertiesTest {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    void aBlankExternalBaseUrlCountsAsUnset(String value) {
        DdsProperties properties = new DdsProperties();
        properties.setExternalBaseUrl(value);

        assertNull(properties.getExternalBaseUrl());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "nsi.example.org/dds",
                "/dds",
                // not blank, so not "unset": the subscription API is either on with a valid URL or PolyNSI stops
                "/",
                "///",
                "ftp://nsi.example.org/dds",
                "https://nsi example.org/dds"
            })
    void anExternalBaseUrlThatIsNoAbsoluteHttpUrlFailsAtStartup(String value) {
        assertThrows(IllegalArgumentException.class, () -> new DdsProperties().setExternalBaseUrl(value));
    }

    @Test
    void theHrefIsTheBaseUrlWithoutTrailingSlashAndTheId() {
        DdsProperties properties = new DdsProperties();
        properties.setExternalBaseUrl(" https://nsi.example.org/dds// ");

        assertEquals("https://nsi.example.org/dds/subscriptions/abc", properties.subscriptionHref("abc"));
    }

    @Test
    void noHrefWithoutABaseUrl() {
        assertThrows(IllegalStateException.class, () -> new DdsProperties().subscriptionHref("abc"));
    }

    // At bind time, so that the error names the property, as for the base URL.
    @ParameterizedTest
    @ValueSource(strings = {"dds.example.org", "/dds/", "ftp://dds.example.org/"})
    void aCallbackPrefixThatIsNoHttpUrlFailsAtStartup(String prefix) {
        assertThrows(
                IllegalArgumentException.class, () -> new DdsProperties().setAllowedCallbackPrefixes(List.of(prefix)));
    }

    @Test
    void suPAGetsTenSecondsToAnswerByDefault() {
        assertEquals(Duration.ofSeconds(10), new DdsProperties().getGrpcDeadline());
    }
}
