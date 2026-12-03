package nl.surf.polynsi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ssl.NoSuchSslBundleException;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundles;

class SoapClientSslTest {

    private final SslBundles bundles = mock(SslBundles.class);

    @Test
    void theBundleIsTheOneNamedNsiSoapClient() {
        SslBundle bundle = mock(SslBundle.class);
        when(bundles.getBundle("nsi-soap-client")).thenReturn(bundle);

        assertSame(bundle, new SoapClientSsl(bundles, false).bundle().orElseThrow());
    }

    @Test
    void withoutABundleThereIsNoneUnlessTlsIsRequired() {
        when(bundles.getBundle("nsi-soap-client")).thenThrow(new NoSuchSslBundleException("nsi-soap-client", "none"));

        assertEquals(Optional.empty(), new SoapClientSsl(bundles, false).bundle());
        assertThrows(NoSuchSslBundleException.class, () -> new SoapClientSsl(bundles, true).bundle());
    }
}
