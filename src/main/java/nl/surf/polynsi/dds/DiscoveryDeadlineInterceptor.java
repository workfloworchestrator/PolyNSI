package nl.surf.polynsi.dds;

import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.MethodDescriptor;
import java.util.concurrent.TimeUnit;
import org.ogf.nsi.grpc.discovery.DiscoveryProviderGrpc;
import org.springframework.grpc.client.GlobalClientInterceptor;
import org.springframework.stereotype.Component;

/*
 * Gives every call to SuPA's DiscoveryProvider a deadline, so that no DDS call can leave a Jetty thread waiting for a
 * stalled SuPA. The channel is shared with the SOAP-to-gRPC calls, which are left as they are.
 */
@Component
@GlobalClientInterceptor
public class DiscoveryDeadlineInterceptor implements ClientInterceptor {

    private final DdsProperties properties;

    public DiscoveryDeadlineInterceptor(DdsProperties properties) {
        this.properties = properties;
    }

    @Override
    public <ReqT, RespT> ClientCall<ReqT, RespT> interceptCall(
            MethodDescriptor<ReqT, RespT> method, CallOptions callOptions, Channel next) {
        boolean discovery = DiscoveryProviderGrpc.SERVICE_NAME.equals(method.getServiceName());
        return next.newCall(
                method,
                discovery && callOptions.getDeadline() == null
                        ? callOptions.withDeadlineAfter(
                                properties.getGrpcDeadline().toMillis(), TimeUnit.MILLISECONDS)
                        : callOptions);
    }
}
