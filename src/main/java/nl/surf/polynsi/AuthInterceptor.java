package nl.surf.polynsi;

import jakarta.servlet.http.HttpServletRequest;
import java.util.logging.Logger;
import javax.security.auth.x500.X500Principal;
import javax.xml.namespace.QName;
import org.apache.cxf.binding.soap.SoapFault;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.message.Message;
import org.apache.cxf.phase.AbstractPhaseInterceptor;
import org.apache.cxf.phase.Phase;
import org.apache.cxf.transport.http.AbstractHTTPDestination;
import org.springframework.stereotype.Component;

@Component
public class AuthInterceptor extends AbstractPhaseInterceptor<Message> {

    private static final Logger LOG = Logger.getLogger(AuthInterceptor.class.getName());
    private final ClientDnResolver clientDnResolver;
    private final ClientPrincipals clientPrincipals;
    private final QName faultCode = new QName("http://schemas.xmlsoap.org/soap/envelope/", "AuthInterceptor");

    public AuthInterceptor(ClientCertificateProperties clientCertificateProperties) {
        super(Phase.RECEIVE);
        this.clientDnResolver = new ClientDnResolver(clientCertificateProperties);
        this.clientPrincipals = new ClientPrincipals(clientCertificateProperties.getDistinguishedNames());
    }

    @Override
    public void handleMessage(Message message) throws Fault {
        HttpServletRequest request = (HttpServletRequest) message.get(AbstractHTTPDestination.HTTP_REQUEST);
        if (request == null) throw new SoapFault("HttpServletRequest not found on incoming request", faultCode);

        X500Principal tlsClientSubjectPrincipal;
        try {
            tlsClientSubjectPrincipal = clientDnResolver.resolve(request);
        } catch (ClientDnResolver.Failure e) {
            throw new SoapFault(e.getMessage(), faultCode);
        }

        String rfc2253Dn = tlsClientSubjectPrincipal.getName(X500Principal.RFC2253);
        if (!isAllowed(tlsClientSubjectPrincipal))
            throw new SoapFault(rfc2253Dn + " not in list of allowed DNs", faultCode);
        else LOG.fine(rfc2253Dn + " in list of allowed DNs");
    }

    private boolean isAllowed(X500Principal tlsClientSubjectPrincipal) {

        if (this.clientPrincipals.numberOfAllowedPrincipals() == 0) {
            throw new SoapFault("list of allowed Principals is empty", faultCode);
        }

        // MAIN AUTH CHECK
        return this.clientPrincipals.isAllowedPrincipal(tlsClientSubjectPrincipal);
    }
}
