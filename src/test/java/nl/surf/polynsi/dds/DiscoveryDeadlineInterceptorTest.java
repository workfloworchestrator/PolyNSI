package nl.surf.polynsi.dds;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.Deadline;
import io.grpc.MethodDescriptor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.ogf.nsi.grpc.connection.provider.ConnectionProviderGrpc;
import org.ogf.nsi.grpc.discovery.DiscoveryProviderGrpc;

/*
 * Only the calls to the DiscoveryProvider get a deadline, because the channel is shared with the SOAP-to-gRPC calls.
 * The channel really applies the interceptor: see DdsGrpcTest.
 */
class DiscoveryDeadlineInterceptorTest {

    private final DiscoveryDeadlineInterceptor interceptor = new DiscoveryDeadlineInterceptor(new DdsProperties());
    private final AtomicReference<CallOptions> sent = new AtomicReference<>();
    private final Channel channel = new Channel() {
        @Override
        public <ReqT, RespT> ClientCall<ReqT, RespT> newCall(
                MethodDescriptor<ReqT, RespT> method, CallOptions options) {
            sent.set(options);
            return null;
        }

        @Override
        public String authority() {
            return "test";
        }
    };

    @Test
    void aDiscoveryCallGetsTheConfiguredDeadline() {
        interceptor.interceptCall(DiscoveryProviderGrpc.getGetDocumentMethod(), CallOptions.DEFAULT, channel);

        assertNotNull(sent.get().getDeadline());
        assertTrue(sent.get().getDeadline().timeRemaining(TimeUnit.SECONDS) >= 9);
    }

    @Test
    void aDeadlineThatIsAlreadySetIsKept() {
        CallOptions own = CallOptions.DEFAULT.withDeadline(Deadline.after(1, TimeUnit.HOURS));

        interceptor.interceptCall(DiscoveryProviderGrpc.getGetDocumentMethod(), own, channel);

        assertSame(own.getDeadline(), sent.get().getDeadline());
    }

    @Test
    void aConnectionCallIsLeftAlone() {
        interceptor.interceptCall(ConnectionProviderGrpc.getReserveMethod(), CallOptions.DEFAULT, channel);

        assertSame(CallOptions.DEFAULT, sent.get());
    }
}
