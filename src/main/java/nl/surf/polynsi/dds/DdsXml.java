package nl.surf.polynsi.dds;

import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBElement;
import jakarta.xml.bind.JAXBException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import javax.xml.datatype.DatatypeConfigurationException;
import javax.xml.datatype.DatatypeFactory;
import javax.xml.datatype.XMLGregorianCalendar;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import nl.surf.polynsi.dds.types.ErrorType;
import nl.surf.polynsi.dds.types.NotificationListType;
import nl.surf.polynsi.dds.types.ObjectFactory;
import nl.surf.polynsi.dds.types.SubscriptionListType;
import nl.surf.polynsi.dds.types.SubscriptionRequestType;
import nl.surf.polynsi.dds.types.SubscriptionType;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/*
 * Reads and writes the messages of the NSI DDS protocol (ogf_nsi_discovery_protocol_v1_0.xsd).
 */
@Component
public class DdsXml {

    // Stateless and shared by the classes that build DDS messages.
    static final ObjectFactory FACTORY = new ObjectFactory();

    private final JAXBContext context;
    private final DatatypeFactory datatypes;
    private final XMLInputFactory inputFactory = XMLInputFactory.newFactory();

    public DdsXml() throws JAXBException, DatatypeConfigurationException {
        this.context = JAXBContext.newInstance(ObjectFactory.class);
        this.datatypes = DatatypeFactory.newInstance();
        // The request comes from outside: no DTD and no external entities.
        inputFactory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        inputFactory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    }

    public XMLGregorianCalendar timestamp(Instant instant) {
        return datatypes.newXMLGregorianCalendar(instant.toString());
    }

    public SubscriptionRequestType parseSubscriptionRequest(byte[] xml) {
        try {
            return context.createUnmarshaller()
                    .unmarshal(
                            inputFactory.createXMLStreamReader(new ByteArrayInputStream(xml)),
                            SubscriptionRequestType.class)
                    .getValue();
        } catch (JAXBException | XMLStreamException | RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid subscriptionRequest: " + e.getMessage());
        }
    }

    public byte[] subscription(SubscriptionType subscription) {
        return write(FACTORY.createSubscription(subscription));
    }

    public byte[] subscriptions(List<SubscriptionType> subscriptions) {
        SubscriptionListType list = FACTORY.createSubscriptionListType();
        list.getSubscription().addAll(subscriptions);
        return write(FACTORY.createSubscriptions(list));
    }

    public byte[] notifications(NotificationListType notifications) {
        return write(FACTORY.createNotifications(notifications));
    }

    public byte[] error(HttpStatus status, String description, String resource) {
        ErrorType error = FACTORY.createErrorType();
        error.setId(UUID.randomUUID().toString());
        error.setDate(timestamp(Instant.now()));
        error.setCode(status.value());
        error.setLabel(status.getReasonPhrase());
        error.setDescription(description);
        error.setResource(resource);
        return write(FACTORY.createError(error));
    }

    private byte[] write(JAXBElement<?> element) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            context.createMarshaller().marshal(element, out);
            return out.toByteArray();
        } catch (JAXBException e) {
            throw new IllegalStateException("cannot write DDS message", e);
        }
    }
}
