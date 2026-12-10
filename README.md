# PolyNSI

A bidirectional SOAP tot gRPC translating proxy server for the NSI protocol.

# Introduction and Rationale

NSI is a SOAP based protocol. [SOAP's specifications are unfortunately really
vague and leave a lot of things open for
interpretation](https://python-zeep.readthedocs.io/en/master/index.html#quick-introduction)
(see last paragraph of referenced section). Apart from being under specified,
SOAP is rather complex. The result is that not many programming language
ecosystems have full support for SOAP. In fact, full implementations (both
server and client) can only be found for:

* Java
* .NET (not even .NET Core)
* C/C++

SOAP client implementations can be found for many more programming language
ecosystems. NSA implementations however, are both SOAP servers and clients.

Services that implement the NSI protocol, are called Network Service Agents
(NSAs). To allow convenient development of NSAs in other programming languages
ecosystems than the above three, we have developed a proxy server in Java, that
does nothing more than accepting SOAP requests, that it subsequently translates
to requests using a more modern and widely used protocol and vice versa.

An obvious choice for the 'more modern protocol' would be REST/JSON.  Obvious,
because that is all the hype these days and many people have considerable
experience with it. Downside is that endpoint and message specification using
the OpenAPI Specification is enormously verbose and a pain to read.

Another option would be to use gRPC with Protocol Buffers v3. Writing a
specification using Protocol Buffers is much more succinct and easy to read
than a verbose OpenAPI specification YAML file. Should we want to seek adoption
among other National Research and Education Networks (NRENs) for an alternative
NSI interface, readability will be an important factor. 

Another benefit of gRPC is that it is a 
[Cloud Native Computing Foundation (CNCF)](https://www.cncf.io/) 
project just like Kubernetes is. There is some overlap between the 
[Open Grid Forum](https://www.ogf.org/ogf/doku.php), where NSI originated, and
CNCF. Sticking to similar technologies might invite contributions from people 
already familiar in that space (easy transfer of skill sets)

Hence the choice for gRPC to translate NSI's native SOAP requests and responses
to and from. With the ability to develop NSAs more conveniently in a wider
array of programming languages we hope to improve the uptake of the NSI
protocol. And possibly direct gRPC to gRPC NSA interaction without PolyNSI's
intervention.

## A note on gRPC and its relation to Protocol Buffers

gRPC is an extension of Protocol Buffers. Messages are still defined using
Protocol Buffers v3. The service definitions (=remote procedures) though,
extend the Protocol Buffers syntax. This means that the Protocol Buffers
compiler `protoc` cannot compile all the `.proto` files used for gRPC. The
compiler needs a plugin to do so. 

# Quick Start

* [install (Open)JDK 21](https://openjdk.java.net/)
* [install Apache Maven](http://maven.apache.org/install.html)

```shell
mvn clean generate-sources
mvn test
mvn spring-boot:run
```

And point your browser to `http://localhost:8080/soap`.

# Installation

Normally the Quick Start instructions should be all that's required to get
PolyNSI installed and running with a default configuration. Maven will find
everything it needs and installs it into its local repository. Thus making it
available to PolyNSI. This includes binary dependencies such as the Protocol
Buffers compiler with its gRPC plugin. However, when deploying PolyNSI in
production, a more hardened approach is advised.

## Create and run a JAR

To generate the Java code from the proto files, and compile and package
everything info a JAR, use the following command:

```shell
mvn clean package
```

The resulting JAR is stored in the `target` folder, and can be started with:

```shell
java -jar target/polynsi-x.y.z.jar
```

When the default configuration does not suffice, change the properties as can
be found in `src/main/resources/application.properties` and supply it on the
command line:

```shell
java -Dspring.config.additional-location=file:path/to/updated/application.properties -jar target/polynsi-x.y.z.jar
```

## Containers

Pre-build containers based on [Google Distroless Java](https://github.com/GoogleContainerTools/distroless/tree/main/java) can be found at the [GitHub container registry for PolyNSI](https://github.com/workfloworchestrator/PolyNSI/pkgs/container/polynsi), and can be used to deploy to Kubernetes, or run directly with Docker:

```shell
docker run \
	--publish 8080:8080 \
	--publish 9090:9090 \
	--volume `pwd`/config/application.properties:/config/application.properties \
	--interactive \
	--tty \
	ghcr.io/workfloworchestrator/polynsi:latest \
	java -Dspring.config.additional-location=/config/application.properties -jar polynsi.jar
```

# Versioning

The release git tag is the only place a version is written by hand. The `pom.xml` version is the
placeholder `0.0.0-SNAPSHOT`; `.github/workflows/build-push-container.yml` checks out with
`fetch-depth: 0`, resolves the version with `git describe --tags --always`, and passes it as
`--build-arg VERSION=...`. The `Dockerfile` then runs `mvn versions:set` before packaging, so a tag
builds `0.6.1` and any other commit builds `0.6.1-3-g1a2b3c4`. Spring Boot reports that version at
startup, read from the JAR manifest.

A build without the argument fails rather than producing a mislabelled image:

```shell
docker build --build-arg VERSION="$(git describe --tags --always)" -t polynsi .
```

# Configuration

All PolyNSI configuration is done through properties. As PolyNSI is a Spring Boot
application it follows Springs Boot's conventions for obtaining 
[those properties from files](https://docs.spring.io/spring-boot/reference/features/external-config.html).  

PolyNSI's default configuration resides in
`src/main/resources/application.properties` where the properties are documented
as well. Things that you almost certainly will have to configure are the SOAP
server side of PolyNSI including the SSL configuration, and the gRPC side of
PolyNSI that faces the gRPC based NSA:

~~~
        spring.ssl.bundle.*
        cxf.path
        soap.server.*
        server.*             +---------+  spring.grp.client.*         +-------+
        -------------------->|         |----------------------------->| gRPC  |
                             | PolyNSI |                              | based |
        <--------------------|         |<-----------------------------| NSA   |
        spring.ssl.bundle.*  +---------+  spring.grpc.server.*        +-------+
~~~

> [!IMPORTANT]
> In PolyNSI version 0.4.0, the `grpc.*` properties are renamed to
> `spring.grpc.*`.

## PolyNSI without SSL

The `application.properties` for PolyNSI without SSL, where also the outgoing
SOAP messages do not require SSL, looks as follows:

```properties
#
# SOAP server configuration
#
cxf.path=/soap
soap.server.connection_provider.path=/connection/provider
soap.server.connection_requester.path=/connection/requester
server.port=8080
server.ssl.enabled=false
server.ssl.client-auth=none
nl.surf.polynsi.client.certificate.authorize-dn-type=no
#
# gRPC server and client configuration
#
spring.grpc.server.port=9090
spring.grpc.client.channel.connection-provider.target=static://localhost:50051
spring.grpc.client.channel.connection-provider.ssl.enabled=false
```

## PolyNSI with SSL

When PolyNSI is used in an production environment where SSL is enabled, and
mTLS is used to authorize the clients, two separate SSL bundles are used. The
SOAP server uses a SSL bundle with name `nsi-soap-server`, the keystore part of
the bundle contains the the server certificate and key, and the truststore part
contains the Certificate Authorities to verify that the presented client
certificate is valid. Access is authorized when the client certificate DN is
found in the list of allowed client `distinguished-names`. A second bundle with
name `nsi-soap-client` is used for the SOAP client, the keystore part contains
the certificate and key used by this server to identify itself, through mTLS,
to other Network Server Agents, and the truststore contains CA certificates to
verify the other NSA certificate.  In the example below, the certificate and key of
the SOAP server and client are the same, this is the most common case. 

The list of allowed client certificate DN can be configured in the
`application.properties` using the indexed property
`nl.surf.polynsi.client.certificate.distinguished-names`. Note that whitespace
is preserved automatically, so surrounding quotes are not needed, as a matter
of fact, the quotes will become part of the distinguished name and will
therefor never match any client certificate DN past by the proxy.

The `application.properties` for PolyNSI with SSL looks as follows:

```properties
#
# SOAP server configuration
#
cxf.path=/soap
soap.server.connection_provider.path=/connection/provider
soap.server.connection_requester.path=/connection/requester
server.port=8443
server.ssl.enabled=true
server.ssl.client-auth=need
nl.surf.polynsi.client.certificate.authorize-dn-type=jakarta-servlet-tls-client-cert
nl.surf.polynsi.client.certificate.distinguished-names[0]=CN=CertA,OU=Dept X,O=Company 1,C=NL
nl.surf.polynsi.client.certificate.distinguished-names[1]=CN=CertB,OU=Dept Y,O=Company 2,C=NL
nl.surf.polynsi.client.certificate.distinguished-names[2]=CN=CertC,OU=Dept Z,O=Company 3,C=NL
spring.ssl.bundle.pem.nsi-soap-server.keystore.certificate=file:server-certificate.pem
spring.ssl.bundle.pem.nsi-soap-server.keystore.private-key=file:server-private-key.pem
spring.ssl.bundle.pem.nsi-soap-server.truststore.certificate=file:client-nsa-trusted-bundle.pem
spring.ssl.bundle.pem.nsi-soap-client.keystore.certificate=file:server-certificate.pem
spring.ssl.bundle.pem.nsi-soap-client.keystore.private-key=file:server-private-key.pem
spring.ssl.bundle.pem.nsi-soap-client.truststore.certificate=file:other-nsa-trusted-bundle.pem
#
# gRPC server and client configuration
#
spring.grpc.server.port=9090
spring.grpc.client.channel.connection-provider.target=static://localhost:50051
spring.grpc.client.channel.connection-provider.ssl.enabled=false
```

Both the SOAP server and client bundle can be configured with Java key- and truststores as well, with
support for both JKS and PKCS12, as is shown below for the `nsi-soap-server` bundle:

```properties
spring.ssl.bundle.jks.nsi-soap-server.keystore.location=file:keystore.jks
spring.ssl.bundle.jks.nsi-soap-server.keystore.password=secret
spring.ssl.bundle.jks.nsi-soap-server.keystore.type=JKS
spring.ssl.bundle.jks.nsi-soap-server.key.password=secret
spring.ssl.bundle.jks.nsi-soap-server.key.alias=my-server
spring.ssl.bundle.jks.nsi-soap-server.truststore.location=file:truststore.jks
spring.ssl.bundle.jks.nsi-soap-server.truststore.password=secret
spring.ssl.bundle.jks.nsi-soap-server.truststore.type=PKCS12
```

SSL hot reloading, both for JKS and PEM bundles, is supported via `reload-on-update=true`:

```properties
spring.ssl.bundle.jks.nsi-soap-server.reload-on-update=true
spring.ssl.bundle.pem.nsi-soap-client.reload-on-update=true
```

> [!NOTE]
> PolyNSI runs on embedded Jetty, and Spring Boot's SSL bundle reload currently only takes effect for
> embedded Tomcat and Netty. `reload-on-update` on `nsi-soap-server` therefore refreshes the bundle
> registry but not Jetty's active listener -- a rotated server certificate still requires a pod
> restart. `nsi-soap-client` is unaffected by this: `ConnectionRequesterService` looks up the bundle
> fresh on every outbound call, so its rotation is picked up immediately.

> [!IMPORTANT]
> Support for the `javax.net.ssl.` properties is removed in PolyNSI version 0.4.0

> [!NOTE]
> The use of `server.ssl.*` is deprecated in favour of `spring.ssl.bundle.*`,
> but can still be used to configure the SOAP server.

## Deploying the direct-PEM Helm configuration

The Helm chart can mount PEM material directly; it no longer needs JKS or PKCS12 conversion.
Spring Boot 4.1 loads these files through `spring.ssl.bundle.pem.*`. TLS is disabled by default,
so existing deployments continue to use HTTP on port 8080.

Enable inbound SOAP mTLS with an explicit identity Secret and a separate CA bundle Secret:

```yaml
config:
  tls:
    server:
      enabled: true
      identitySecretName: polynsi-server-tls  # tls.crt and tls.key
      caSecretName: nsi-client-ca              # ca.crt
```

Enable outbound SOAP client mTLS independently:

```yaml
config:
  tls:
    client:
      enabled: true
      identitySecretName: polynsi-client-tls  # tls.crt and tls.key
      caSecretName: nsi-peer-ca               # ca.crt
```

`certificate.enabled: true` can create the identity Secret with cert-manager. Reusing that Secret
requires the explicit `identity.useCertificateSecret: true` setting for each TLS mode; the chart's
placeholder `certificate.secretName` is never selected while cert-manager is disabled. Server and
client CA Secrets remain independent because ACME Certificate Secrets do not reliably contain a
`ca.crt` trust anchor. Secret-mounted files are read-only and private keys never enter a ConfigMap.
The chart emits TLS properties in its own ConfigMap, so the settings apply even when the main
application configuration comes from `config.configMapName` or `config.filesGlob`.

Enabling server TLS switches the container and probes to HTTPS on `config.tls.server.port`; ingress
or Gateway API routing must be configured to use that backend protocol. A rotated server certificate
requires a pod restart because embedded Jetty does not hot-reload its active listener. Outbound SOAP
TLS requires HTTPS `replyTo` addresses. gRPC remains plaintext and is outside this configuration.

## PolyNSI behind an SSL proxy

Sometimes PolyNSI is deployed behind an SSL proxy that terminates the SSL
session, like a Kubernetes Ingress. If it is not possible to implement per
client access control on the proxy, access can still be controlled by PolyNSI
based on the client certificate distinguished name.  In this case the proxy
will ask the client for a certificate and verifies the issuer against a list of
configured certificate authorities. When the client certificate is valid, the
proxy will add a header with the client distinguished name (DN) to the upstream
HTTP request.  PolyNSI can be configured to look at a certain header and
compare the value against a list of allowed client certificate DN.

~~~
                       +---------+     header: client DN     +---------+              +-------+
            HTTPS      |   SSL   |           HTTP            |         |     HTTP     |       |
        -------------->|  proxy  |-------------------------->| PolyNSI |------------->| gRPC  |
                       +---------+                           |         |              | based |
                                            HTTPS            |         |     HTTP     | NSA   |
        <----------------------------------------------------|         |<-------------|       |
                                                             +---------+              +-------+
~~~

This requires a couple of configuration changes. On PolyNSI, disable SSL for
incoming traffic, specify the name of the header that contains the client DN or certificate chain (Traefik),
and enable the authorization of that DN.  Last but not least, a list of allowed
client DN is configured. Note that, to allow PolyNSI to directly connect back
to the requesting NSA, the trust- and keystore are still needed.

The `application.properties` for PolyNSI behind an SSL SSL looks as follows:

```properties
#
# SOAP server configuration
#
cxf.path=/soap
soap.server.connection_provider.path=/connection/provider
soap.server.connection_requester.path=/connection/requester
server.port=8080
server.ssl.enabled=false
server.ssl.client-auth=none
nl.surf.polynsi.client.certificate.authorize-dn-type=nginx-tls-client-subject-dn
nl.surf.polynsi.client.certificate.tls-client-auth-n-header=ssl-client-subject-dn
nl.surf.polynsi.client.certificate.distinguished-names[0]=CN=CertA,OU=Dept X,O=Company 1,C=NL
nl.surf.polynsi.client.certificate.distinguished-names[1]=CN=CertB,OU=Dept Y,O=Company 2,C=NL
nl.surf.polynsi.client.certificate.distinguished-names[2]=CN=CertC,OU=Dept Z,O=Company 3,C=NL
spring.ssl.bundle.pem.nsi-soap-client.keystore.certificate=file:server-certificate.pem
spring.ssl.bundle.pem.nsi-soap-client.keystore.private-key=file:server-private-key.pem
spring.ssl.bundle.pem.nsi-soap-client.key.password=secret
spring.ssl.bundle.pem.nsi-soap-client.truststore.certificate=file:other-nsa-trusted-bundle.pem
#
# gRPC server and client configuration
#
spring.grpc.server.port=9090
spring.grpc.client.channel.connection-provider.target=static://localhost:50051
spring.grpc.client.channel.connection-provider.ssl.enabled=false
```
Possible values for `authorize-dn-type`, in addition to the Jakarta certificate-based
authentication (`jakarta-servlet-tls-client-cert`) described above, are:
* `nginx-tls-client-subject-dn`   = k8s + NGINX `ssl-client-subject-dn` header containing verified Subject DN.
* `traefik-tls-client-cert`       = Traefik `X-Forwarded-Tls-Client-Cert` header containing verified client certificate chain, client cert first.
* `traefik-tls-client-subject-dn` = Traefik `X-Forwarded-Tls-Client-Cert-Info` header containing verified Subject DN.

See
* https://github.com/kubernetes/ingress-nginx/blob/main/docs/user-guide/nginx-configuration/annotations.md
* https://doc.traefik.io/traefik/reference/routing-configuration/http/middlewares/passtlsclientcert/
* This project's ClientCertificateProperties.java

> [!WARNING]
> With `traefik-tls-client-cert` (and `traefik-tls-client-subject-dn`) PolyNSI
> trusts the subject DN of the certificate in the header as-is; it does not
> re-verify the certificate against a CA. This is only safe when the proxy in
> front of PolyNSI is configured to:
> 1. enforce mutual TLS so the client certificate is actually verified
>    (Traefik `RequireAndVerifyClientCert`), and
> 2. strip the `X-Forwarded-Tls-Client-Cert` / `X-Forwarded-Tls-Client-Cert-Info`
>    header from inbound external requests, so a client cannot spoof it.
> The same applies to `nginx-tls-client-subject-dn` and the `ssl-client-subject-dn`
> header.

## NSI DDS provider function

PolyNSI can serve the discovery and topology documents of the gRPC based NSA (SuPA) and act as a provider-only peer of
the NSI Document Distribution Service (nsi-dds). nsi-dds then subscribes to the NSA and gets a notification when a
document changes, instead of polling it. PolyNSI keeps no state: SuPA holds the documents and the subscriptions, and
PolyNSI translates between HTTP and gRPC (`src/main/proto/discovery.proto`, a copy of SuPA's).

| HTTP (nsi-dds, polling peers) | gRPC to SuPA (`DiscoveryProvider`) |
|---|---|
| `GET /discovery`, `GET /topology` | `GetDocument` |
| `POST /dds/subscriptions` | `AddSubscription` |
| `GET /dds/subscriptions?requesterId=` | `ListSubscriptions` |
| `GET /dds/subscriptions/{id}` | `GetSubscription` |
| `DELETE /dds/subscriptions/{id}` | `DeleteSubscription` |

| gRPC from SuPA (`DiscoveryRequester`) | HTTP |
|---|---|
| `Notify` | `POST` of the notification to the callback of the subscription |

The documents carry `Last-Modified` (the version) and answer `304` to `If-Modified-Since`. `Notify` returns the HTTP
status of the callback, or status 0 and the error when there was no HTTP answer; SuPA decides what to do with it. A SuPA
that does not provide discovery (an older one, or with the function off) makes every call answer `503`: keep routing
`/discovery` and `/topology` to SuPA until SuPA is upgraded. SuPA gets `polynsi.dds.grpc-deadline` to answer a call.

`GET /dds/subscriptions` needs the `requesterId` query parameter. The `filter` of a subscription request is ignored: a
subscriber gets a notification for every document.

| Property | Default | |
|---|---|---|
| `polynsi.dds.external-base-url` | none | The URL of `polynsi.dds.path` as nsi-dds reaches it, never a pod address. The subscription `href` is `<external-base-url>/subscriptions/{id}`, the same string in every answer and notification, because nsi-dds compares them. The subscription API is off while this is unset or blank; anything else must be an absolute http(s) URL, or PolyNSI does not start. |
| `polynsi.dds.distinguished-names` | none | Subject DNs of the clients of the DDS endpoints, checked when `authorize-dn-type` is not `no`. See below. |
| `polynsi.dds.allowed-callback-prefixes` | none | Callback URLs that may be subscribed. A subscription with another callback gets `403`, and `Notify` sends nothing to it. With no prefixes nothing is allowed. |
| `polynsi.dds.path` | `/dds` | Base path of the subscription API. |
| `polynsi.dds.discovery-path` | `/discovery` | Path of the discovery document. |
| `polynsi.dds.topology-path` | `/topology` | Path of the topology document. |
| `polynsi.dds.grpc-deadline` | `10s` | How long SuPA gets to answer a DDS call, so that a stalled SuPA does not hold the threads that also serve `/soap`. The SOAP-to-gRPC calls on the same channel have no deadline. |

A prefix covers a callback with the same scheme, host and port and a path at or below the prefix path. Notifications are
sent with the client certificate of the `nsi-soap-client` SSL bundle, which is looked up on every call like the SOAP
replies, and `polynsi.soap.client.ssl.required=true` allows https callbacks only. Without the allow-list any client
could make PolyNSI POST with its client certificate to a URL of its choice.

nsi-dds sends its requests gzip-compressed; PolyNSI inflates them (at most 64 KiB). The gRPC ports are plaintext: limit
them with a NetworkPolicy.

### Who may use the DDS endpoints

In a typical deployment the SOAP service has one client, the aggregator, and the DDS endpoints have another, the nsi-dds
in front of PolyNSI. So the DDS endpoints have a list of their own. When `nl.surf.polynsi.client.certificate.authorize-dn-type`
is not `no`, only the clients in `polynsi.dds.distinguished-names` can use `/dds`, `/discovery` and `/topology`. Any other
client gets `403` with an `error` element, for every request on those paths and below them: also for an unknown path,
`OPTIONS` and a method that is not supported. A path parameter (`/topology;x=y`) or an encoded character does not get a
client past the check. The DN is found where `authorize-dn-type` says, as for SOAP, and is written the same way as in
the SOAP list, most significant part last:

```properties
nl.surf.polynsi.client.certificate.authorize-dn-type=jakarta-servlet-tls-client-cert
nl.surf.polynsi.client.certificate.distinguished-names[0]=CN=safnari,O=Company 1,C=NL
polynsi.dds.distinguished-names[0]=CN=nsi-dds,O=Company 1,C=NL
```

Set the list with indexed properties, one DN per index, as above. A plain comma-separated value is split at every comma,
so `polynsi.dds.distinguished-names=CN=nsi-dds,O=Company 1,C=NL` becomes the three entries `CN=nsi-dds`, `O=Company 1`
and `C=NL`, none of which matches a client.

With the subscription API on and an empty list PolyNSI does not start. With the API off, an empty list makes the
documents refuse every client, and PolyNSI says so at startup. With `authorize-dn-type=no` nothing is checked, and
whoever reaches the endpoints can use them.

* **TLS terminated on PolyNSI** (`jakarta-servlet-tls-client-cert`): with `server.ssl.client-auth=need` Jetty requires a
  certificate from a trusted CA for every path, and the list narrows that down to the nsi-dds. With `want` a client
  without a certificate gets `403` instead of a failed TLS handshake.
* **Behind a proxy** (`nginx-…` and `traefik-…` types): the proxy has to verify the client certificate and set or
  overwrite the DN header on `/dds`, `/discovery` and `/topology` too, because PolyNSI trusts that header (see the
  warning above). On a route where the proxy does not, the header is missing, or a client can forge it.

A topology document is about 1.5-1.9 KB per STP, and a notification carries whole documents. The gRPC message limit is
4 MiB by default, roughly 2,200 STPs, and the shipped `application.properties` raises it for both directions:

```properties
spring.grpc.server.inbound.message.max-size=16MB
spring.grpc.client.channel.connection-provider.inbound.message.max-size=16MB
```

Every DDS call and every notification is logged at INFO, with the version of the document as SuPA, nsi-dds and nsi-pce
log it, so one change can be followed through all of them. A call line shows the client DN when `authorize-dn-type`
finds one. A refused call also gets a WARNING with the reason and, for the header types, what the proxy sent, cut off at
120 characters. The finer detail of the DN lookup, shared with SOAP, is logged at FINE by
`nl.surf.polynsi.ClientDnResolver`.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). Contributions made with AI tools are welcome, but a human
must review, test and stand behind them.
