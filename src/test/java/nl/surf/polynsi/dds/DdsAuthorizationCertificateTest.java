package nl.surf.polynsi.dds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.security.cert.X509Certificate;
import java.util.List;
import javax.security.auth.x500.X500Principal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.ogf.nsi.grpc.discovery.DiscoveryProviderGrpc;
import org.ogf.nsi.grpc.discovery.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/*
 * With TLS terminated on PolyNSI the DN is the one of the client certificate that Jetty verified, which the servlet
 * container passes on as a request attribute.
 */
@SpringBootTest(
        properties = {
            "nl.surf.polynsi.client.certificate.authorize-dn-type=jakarta-servlet-tls-client-cert",
            "polynsi.dds.distinguished-names[0]=CN=nsi-dds,O=SURF,C=NL",
            "spring.grpc.server.port=0",
        })
@AutoConfigureMockMvc
class DdsAuthorizationCertificateTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private DiscoveryProviderGrpc.DiscoveryProviderBlockingStub discoveryProvider;

    @BeforeEach
    void stubSuPA() {
        when(discoveryProvider.withDeadlineAfter(anyLong(), any())).thenReturn(discoveryProvider);
        when(discoveryProvider.getDocument(any())).thenReturn(Document.getDefaultInstance());
    }

    private static MockHttpServletRequestBuilder topologyAs(String distinguishedName) {
        X509Certificate certificate = mock(X509Certificate.class);
        when(certificate.getSubjectX500Principal()).thenReturn(new X500Principal(distinguishedName));
        return get("/topology")
                .requestAttr("jakarta.servlet.request.X509Certificate", new X509Certificate[] {certificate});
    }

    @Test
    void theListedCertificateIsServed() throws Exception {
        mvc.perform(topologyAs("CN=nsi-dds,O=SURF,C=NL")).andExpect(status().isOk());
    }

    @Test
    void aCertificateThatIsNotListedIsRefused() throws Exception {
        mvc.perform(topologyAs("CN=evil,O=Evil,C=XX")).andExpect(status().isForbidden());
    }

    @Test
    void noCertificateIsRefused() throws Exception {
        mvc.perform(get("/topology")).andExpect(status().isForbidden());
    }

    @Test
    void aPathWithNoControllerIsRefusedToo() throws Exception {
        mvc.perform(get("/dds/unknown")).andExpect(status().isForbidden());
        mvc.perform(get("/topology;x=y")).andExpect(status().isForbidden());
    }

    // The DN of the certificate that Jetty verified is in the log line of the call.
    @Test
    void theLogShowsTheDnOfTheCertificate() throws Exception {
        List<String> messages;
        try (LogCapture log = new LogCapture(DdsRequestLogFilter.class)) {
            mvc.perform(topologyAs("CN=nsi-dds,O=SURF,C=NL"));
            messages = log.messages();
        }

        assertEquals(1, messages.size(), messages.toString());
        assertTrue(messages.getFirst().contains("status 200, client CN=nsi-dds,O=SURF,C=NL"), messages.getFirst());
    }
}
