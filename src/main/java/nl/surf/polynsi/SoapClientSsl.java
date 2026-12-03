package nl.surf.polynsi;

import java.util.Optional;
import java.util.logging.Logger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ssl.NoSuchSslBundleException;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.stereotype.Component;

/*
 * The outbound TLS settings of PolyNSI: the `nsi-soap-client` bundle and `polynsi.soap.client.ssl.required`.
 */
@Component
public class SoapClientSsl {

    private static final Logger LOG = Logger.getLogger(SoapClientSsl.class.getName());
    private static final String BUNDLE = "nsi-soap-client";

    private final SslBundles sslBundles;
    private final boolean required;

    public SoapClientSsl(SslBundles sslBundles, @Value("${polynsi.soap.client.ssl.required:false}") boolean required) {
        this.sslBundles = sslBundles;
        this.required = required;
    }

    // Whether outbound connections must be https with the bundle.
    public boolean required() {
        return required;
    }

    // Looked up on every call, to follow a reloaded certificate. Without a bundle: empty, or an exception when
    // required.
    public Optional<SslBundle> bundle() {
        try {
            return Optional.of(sslBundles.getBundle(BUNDLE));
        } catch (NoSuchSslBundleException e) {
            if (required) throw e;
            LOG.warning("SSL bundle '%s' not found, using the default configuration".formatted(BUNDLE));
            return Optional.empty();
        }
    }
}
