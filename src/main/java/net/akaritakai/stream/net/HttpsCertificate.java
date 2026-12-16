package net.akaritakai.stream.net;

import io.vertx.core.net.PemKeyCertOptions;
import net.akaritakai.stream.config.ConfigData;
import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.openssl.PEMKeyPair;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.InvalidKeyException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.SignatureException;
import java.security.cert.CertificateFactory;

/** Chooses the certificate that the https server uses. */
public final class HttpsCertificate {
    private HttpsCertificate() {
    }

    /**
     * Returns the certificate and key from the config's {@code sslCertFile} and {@code sslKeyFile}, or a self-signed
     * certificate for {@code bind} if neither is set.
     *
     * @throws IllegalArgumentException if only one is set, a file can't be read or the key belongs to another
     * certificate. A self-signed certificate in its place would hide the mistake.
     */
    public static PemKeyCertOptions of(ConfigData config, String bind) throws GeneralSecurityException, IOException {
        String certFile = config.getSslCertFile();
        String keyFile = config.getSslKeyFile();
        if (isUnset(certFile) && isUnset(keyFile)) {
            return SelfSignedCertificates.generate(SelfSignedCertificates.hostnameFor(bind));
        }
        requireReadable("sslCertFile", certFile);
        requireReadable("sslKeyFile", keyFile);
        requireMatch(Path.of(certFile), Path.of(keyFile));
        return new PemKeyCertOptions().setCertPath(certFile).setKeyPath(keyFile);
    }

    private static boolean isUnset(String file) {
        return file == null || file.isBlank();
    }

    private static void requireReadable(String setting, String file) {
        if (isUnset(file)) {
            throw new IllegalArgumentException(setting + " is missing: set both sslCertFile and sslKeyFile, or neither");
        }
        Path path = Path.of(file);
        if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
            throw new IllegalArgumentException(setting + " is not a readable file: " + path.toAbsolutePath());
        }
    }

    /** Vert.x doesn't notice another certificate's key: the server starts, and then every connection fails. */
    private static void requireMatch(Path certFile, Path keyFile) throws GeneralSecurityException, IOException {
        PublicKey publicKey;
        try (InputStream in = Files.newInputStream(certFile)) {
            // The server's own certificate comes first, before any intermediate ones.
            publicKey = CertificateFactory.getInstance("X.509").generateCertificate(in).getPublicKey();
        }
        PrivateKey privateKey = readPrivateKey(keyFile);
        String algorithm = switch (publicKey.getAlgorithm()) {
            case "RSA" -> "SHA256withRSA";
            case "EC" -> "SHA256withECDSA";
            default -> null;
        };
        if (privateKey == null || algorithm == null) {
            return; // leave any other kind for Vert.x to accept or reject
        }

        boolean matches;
        try {
            byte[] message = {1, 2, 3};
            Signature signature = Signature.getInstance(algorithm);
            signature.initSign(privateKey);
            signature.update(message);
            byte[] signed = signature.sign();
            signature.initVerify(publicKey);
            signature.update(message);
            matches = signature.verify(signed);
        } catch (InvalidKeyException | SignatureException e) {
            matches = false; // a different kind or size of key
        }
        if (!matches) {
            throw new IllegalArgumentException("sslKeyFile is not the private key of the certificate in sslCertFile");
        }
    }

    private static PrivateKey readPrivateKey(Path keyFile) throws IOException {
        try (PEMParser parser = new PEMParser(Files.newBufferedReader(keyFile))) {
            for (Object item = parser.readObject(); item != null; item = parser.readObject()) {
                if (item instanceof PEMKeyPair pair) {
                    return new JcaPEMKeyConverter().getPrivateKey(pair.getPrivateKeyInfo());
                }
                if (item instanceof PrivateKeyInfo info) {
                    return new JcaPEMKeyConverter().getPrivateKey(info);
                }
            }
            return null;
        }
    }
}
