package net.akaritakai.stream.net;

import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.core.net.PemKeyCertOptions;
import io.vertx.core.net.PemTrustOptions;
import net.akaritakai.stream.UnitTests;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.io.ByteArrayInputStream;
import java.net.InetAddress;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

@Category(UnitTests.class)
public class SelfSignedCertificatesTest {

    @Test
    public void certificateIsSelfSignedForTheHostname() throws Exception {
        X509Certificate certificate = parse(SelfSignedCertificates.generate("localhost"));

        assertEquals("CN=localhost", certificate.getSubjectX500Principal().getName());
        assertEquals(certificate.getSubjectX500Principal(), certificate.getIssuerX500Principal());
        certificate.verify(certificate.getPublicKey());
        assertTrue(((RSAPublicKey) certificate.getPublicKey()).getModulus().bitLength() >= 2048);
    }

    @Test
    public void certificateOutlivesTheServerAndToleratesClockSkew() throws Exception {
        X509Certificate certificate = parse(SelfSignedCertificates.generate("localhost"));

        certificate.checkValidity(Date.from(Instant.now().minus(30, ChronoUnit.DAYS)));
        certificate.checkValidity(Date.from(Instant.now().plus(36500, ChronoUnit.DAYS)));
    }

    @Test
    public void eachCertificateHasItsOwnKeyAndSerialNumber() throws Exception {
        X509Certificate first = parse(SelfSignedCertificates.generate("localhost"));
        X509Certificate second = parse(SelfSignedCertificates.generate("localhost"));

        assertNotEquals(first.getPublicKey(), second.getPublicKey());
        assertNotEquals(first.getSerialNumber(), second.getSerialNumber());
    }

    /** The client trusts only this certificate and checks the hostname, so the key and certificate must both be right. */
    @Test
    public void serverUsesTheCertificateForHttps() throws Exception {
        PemKeyCertOptions keyCert = SelfSignedCertificates.generate("localhost");
        Vertx vertx = Vertx.vertx();
        try {
            HttpServer server = vertx.createHttpServer(new HttpServerOptions().setSsl(true).setKeyCertOptions(keyCert))
                    .requestHandler(request -> request.response().end("hello"))
                    .listen(0, "localhost")
                    .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);

            PemTrustOptions trust = new PemTrustOptions();
            keyCert.getCertValues().forEach(trust::addCertValue);
            var client = vertx.createHttpClient(new HttpClientOptions().setSsl(true).setTrustOptions(trust));
            Buffer body = client.request(HttpMethod.GET, server.actualPort(), "localhost", "/")
                    .compose(request -> request.send())
                    .compose(HttpClientResponse::body)
                    .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);

            assertEquals("hello", body.toString());
        } finally {
            vertx.close().toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    public void hostnameIsTheBindAddressWhenThatIsAName() {
        assertEquals("stream.example.com", SelfSignedCertificates.hostnameFor("stream.example.com", address -> {
            throw new AssertionError("looked up " + address);
        }, () -> "machine"));
    }

    @Test
    public void hostnameComesFromAReverseLookupWhenBoundToAnIpAddress() {
        assertEquals("name-of-192.0.2.7",
                SelfSignedCertificates.hostnameFor("192.0.2.7", address -> "name-of-" + address.getHostAddress(),
                        () -> "machine"));
        assertEquals("v6.example.com",
                SelfSignedCertificates.hostnameFor("2001:db8::7", address -> "v6.example.com", () -> "machine"));
    }

    @Test
    public void hostnameIsTheMachinesOwnWhenBoundToEveryAddress() {
        assertEquals("machine", SelfSignedCertificates.hostnameFor("0.0.0.0", address -> "wrong", () -> "machine"));
        assertEquals("machine", SelfSignedCertificates.hostnameFor("::", address -> "wrong", () -> "machine"));
    }

    /** A lookup that finds no name returns the address, as InetAddress.getCanonicalHostName does. */
    @Test
    public void hostnameIsLocalhostWhenBoundToALoopbackAddressWithNoName() {
        assertEquals("localhost",
                SelfSignedCertificates.hostnameFor("127.0.0.9", InetAddress::getHostAddress, () -> "machine"));
        assertEquals("localhost",
                SelfSignedCertificates.hostnameFor("127.1.2.3", InetAddress::getHostAddress, () -> "machine"));
        assertEquals("mapped", SelfSignedCertificates.hostnameFor("127.0.0.9", address -> "mapped", () -> "machine"));
        assertEquals("192.0.2.7",
                SelfSignedCertificates.hostnameFor("192.0.2.7", InetAddress::getHostAddress, () -> "machine"));
    }

    private static X509Certificate parse(PemKeyCertOptions options) throws Exception {
        assertEquals("certificates", 1, options.getCertValues().size());
        return (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(options.getCertValues().getFirst().getBytes()));
    }
}
