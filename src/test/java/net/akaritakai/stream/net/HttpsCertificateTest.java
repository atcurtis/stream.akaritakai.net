package net.akaritakai.stream.net;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import net.akaritakai.stream.config.ConfigData;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

@Category(UnitTests.class)
public class HttpsCertificateTest {
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Path certFile;
    private Path keyFile;
    private PemTrustOptions trust;

    @Before
    public void writeCertificate() throws Exception {
        PemKeyCertOptions configured = SelfSignedCertificates.generate("localhost");
        certFile = Files.write(folder.getRoot().toPath().resolve("cert.pem"), configured.getCertValue().getBytes());
        keyFile = Files.write(folder.getRoot().toPath().resolve("key.pem"), configured.getKeyValue().getBytes());
        trust = new PemTrustOptions().addCertValue(configured.getCertValue());
    }

    /** The client trusts only the certificate in the files, so the server must be using it. */
    @Test
    public void serverUsesTheCertificateNamedInTheConfigFile() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ConfigData config = mapper.readValue(mapper.writeValueAsString(
                Map.of("sslCertFile", certFile.toString(), "sslKeyFile", keyFile.toString())), ConfigData.class);
        Vertx vertx = Vertx.vertx();
        try {
            HttpServer server = vertx.createHttpServer(new HttpServerOptions().setSsl(true)
                            .setKeyCertOptions(HttpsCertificate.of(config, "0.0.0.0")))
                    .requestHandler(request -> request.response().end("hello"))
                    .listen(0, "localhost")
                    .toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);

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
    public void generatesACertificateForTheBindAddressWhenNoneIsConfigured() throws Exception {
        for (String unset : new String[] {null, " "}) {
            ConfigData config = ConfigData.builder().sslCertFile(unset).sslKeyFile(unset).build();
            X509Certificate certificate = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(
                            HttpsCertificate.of(config, "stream.example.com").getCertValue().getBytes()));

            assertEquals("CN=stream.example.com", certificate.getSubjectX500Principal().getName());
        }
    }

    @Test
    public void refusesACertificateWithoutItsKeyAndAKeyWithoutItsCertificate() {
        assertRefused("sslKeyFile", ConfigData.builder().sslCertFile(certFile.toString()).build());
        assertRefused("sslCertFile", ConfigData.builder().sslKeyFile(keyFile.toString()).build());
    }

    @Test
    public void refusesAFileThatCannotBeRead() {
        String missing = folder.getRoot().toPath().resolve("missing.pem").toString();

        assertRefused("sslCertFile", ConfigData.builder().sslCertFile(missing).sslKeyFile(keyFile.toString()).build());
        assertRefused("sslKeyFile", ConfigData.builder().sslCertFile(certFile.toString()).sslKeyFile(missing).build());
    }

    /** Otherwise the server starts, and then every connection fails. */
    @Test
    public void refusesAKeyThatBelongsToAnotherCertificate() throws Exception {
        Files.write(keyFile, SelfSignedCertificates.generate("localhost").getKeyValue().getBytes());

        assertRefused("sslKeyFile",
                ConfigData.builder().sslCertFile(certFile.toString()).sslKeyFile(keyFile.toString()).build());
    }

    private static void assertRefused(String setting, ConfigData config) {
        Exception e = assertThrows(IllegalArgumentException.class, () -> HttpsCertificate.of(config, "0.0.0.0"));
        assertTrue(e.getMessage(), e.getMessage().startsWith(setting + " "));
    }
}
