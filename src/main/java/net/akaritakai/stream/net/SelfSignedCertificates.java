package net.akaritakai.stream.net;

import io.vertx.core.buffer.Buffer;
import io.vertx.core.net.PemKeyCertOptions;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.util.io.pem.PemObject;
import org.bouncycastle.util.io.pem.PemWriter;

import java.io.IOException;
import java.io.StringWriter;
import java.math.BigInteger;
import java.net.InetAddress;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.function.Function;

/** Generates the throwaway certificate that the https server uses. */
public final class SelfSignedCertificates {
    private static final int KEY_BITS = 2048;
    private static final int SERIAL_BITS = 64;

    /** RFC 5280's value for a certificate with no well-defined expiry date. */
    private static final Instant NO_EXPIRY = Instant.parse("9999-12-31T23:59:59Z");

    private SelfSignedCertificates() {
    }

    /**
     * Returns the hostname to put in the certificate of a server that listens on {@code bind}: the name itself, or the
     * result of a reverse lookup if it is an IP address. An address with no name is returned as it is.
     */
    public static String hostnameFor(String bind) {
        return hostnameFor(bind, InetAddress::getCanonicalHostName);
    }

    static String hostnameFor(String bind, Function<InetAddress, String> reverseLookup) {
        InetAddress address;
        try {
            address = InetAddress.ofLiteral(bind);
        } catch (IllegalArgumentException e) {
            return bind; // already a name
        }
        // 0.0.0.0 and :: mean every address, so there is no single name to look up.
        return address.isAnyLocalAddress() ? "localhost" : reverseLookup.apply(address);
    }

    /** Returns a new key and certificate for {@code hostname}. Both are kept in memory, never written to disk. */
    public static PemKeyCertOptions generate(String hostname) throws GeneralSecurityException, IOException {
        SecureRandom random = new SecureRandom();
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(KEY_BITS, random);
        KeyPair keyPair = generator.generateKeyPair();

        X500Name name = new X500NameBuilder().addRDN(BCStyle.CN, hostname).build();
        // Backdated so that a client whose clock is behind still accepts it.
        Date notBefore = Date.from(Instant.now().minus(365, ChronoUnit.DAYS));
        X509CertificateHolder certificate;
        try {
            certificate = new JcaX509v3CertificateBuilder(name, new BigInteger(SERIAL_BITS, random),
                    notBefore, Date.from(NO_EXPIRY), name, keyPair.getPublic())
                    .build(new JcaContentSignerBuilder("SHA256withRSA").build(keyPair.getPrivate()));
        } catch (OperatorCreationException e) {
            throw new GeneralSecurityException("Could not sign the certificate", e);
        }

        return new PemKeyCertOptions()
                .setKeyValue(pem("PRIVATE KEY", keyPair.getPrivate().getEncoded()))
                .setCertValue(pem("CERTIFICATE", certificate.getEncoded()));
    }

    private static Buffer pem(String type, byte[] content) throws IOException {
        StringWriter text = new StringWriter();
        try (PemWriter writer = new PemWriter(text)) {
            writer.writeObject(new PemObject(type, content));
        }
        return Buffer.buffer(text.toString());
    }
}
