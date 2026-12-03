package nl.surf.polynsi.grpc.discovery.requester;

import io.grpc.stub.StreamObserver;
import nl.surf.polynsi.dds.NotificationSender;
import org.ogf.nsi.grpc.discovery.DiscoveryRequesterGrpc;
import org.ogf.nsi.grpc.discovery.NotifyRequest;
import org.ogf.nsi.grpc.discovery.NotifyResponse;
import org.springframework.stereotype.Service;

/*
 * Called by SuPA to deliver a DDS notification to a subscriber (gRPC -> HTTP).
 */
@Service
public class DiscoveryRequesterService extends DiscoveryRequesterGrpc.DiscoveryRequesterImplBase {

    private final NotificationSender sender;

    public DiscoveryRequesterService(NotificationSender sender) {
        this.sender = sender;
    }

    @Override
    public void notify(NotifyRequest request, StreamObserver<NotifyResponse> responseObserver) {
        responseObserver.onNext(sender.send(request));
        responseObserver.onCompleted();
    }
}
