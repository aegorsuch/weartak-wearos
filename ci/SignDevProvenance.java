import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Key;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.HexFormat;

public class SignDevProvenance {
    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("Expected payload, provenance certificate and APK certificate");
        char[] storePassword = System.getenv("WEARTAK_PROVENANCE_STORE_PASSWORD").toCharArray();
        char[] keyPassword = System.getenv("WEARTAK_PROVENANCE_KEY_PASSWORD").toCharArray();
        try {
            Certificate expected;
            try (var input = Files.newInputStream(Path.of(args[1]))) {
                expected = CertificateFactory.getInstance("X.509").generateCertificate(input);
            }
            Certificate apkCertificate;
            try (var input = Files.newInputStream(Path.of(args[2]))) {
                apkCertificate = CertificateFactory.getInstance("X.509").generateCertificate(input);
            }
            String fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(expected.getEncoded()));
            if (!fingerprint.equals(System.getenv("WEARTAK_PROVENANCE_CERT_SHA256")) ||
                    fingerprint.equals(System.getenv("WEARTAK_DEV_CERT_SHA256")) ||
                    MessageDigest.isEqual(expected.getPublicKey().getEncoded(), apkCertificate.getPublicKey().getEncoded()) ||
                    !(expected.getPublicKey() instanceof RSAPublicKey) ||
                    ((RSAPublicKey) expected.getPublicKey()).getModulus().bitLength() < 3072) {
                throw new IllegalStateException("Independent RSA-3072 provenance certificate required");
            }
            KeyStore store = KeyStore.getInstance(
                new File(System.getenv("WEARTAK_PROVENANCE_KEYSTORE_FILE")), storePassword);
            String alias = System.getenv("WEARTAK_PROVENANCE_KEY_ALIAS");
            Certificate certificate = store.getCertificate(alias);
            if (certificate == null || !MessageDigest.isEqual(certificate.getEncoded(), expected.getEncoded())) {
                throw new IllegalStateException("Provenance certificate mismatch");
            }
            Key key = store.getKey(alias, keyPassword);
            if (!(key instanceof PrivateKey) || !"RSA".equals(key.getAlgorithm())) {
                throw new IllegalStateException("Provenance key must be RSA");
            }
            byte[] domain = "WEARTAK-DEV-PROVENANCE-V3\0".getBytes(StandardCharsets.UTF_8);
            byte[] payload = Files.readAllBytes(Path.of(args[0]));
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign((PrivateKey) key);
            signer.update(domain);
            signer.update(payload);
            byte[] signature = signer.sign();
            Signature verifier = Signature.getInstance("SHA256withRSA");
            verifier.initVerify(expected);
            verifier.update(domain);
            verifier.update(payload);
            if (!verifier.verify(signature)) throw new IllegalStateException("Signature verification failed");
            System.out.write(signature);
        } finally {
            Arrays.fill(storePassword, '\0');
            Arrays.fill(keyPassword, '\0');
        }
    }
}
