package example;

import io.permit.client.Permit;
import io.permit.client.Resource;
import io.permit.client.User;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * Asks a PDP whose certificate comes from the certificate authority of a company. {@code
 * COMPANY_CA} is the path of the certificate of this authority, a PEM file.
 */
public final class PrivateCertificateExample {
    public static void main(String[] args) throws IOException, GeneralSecurityException {
        SSLContext tls = trusting(Path.of(System.getenv("COMPANY_CA")));
        try (Permit permit = Permit.builder().sslContext(tls).build()) {
            boolean allowed = permit.check(User.of("alice"), "read", Resource.of("document"));
            System.out.println(allowed ? "Allowed" : "Denied");
        }
    }

    /** Trusts the certificate, and all that the JDK trusts, which the calls to the API need. */
    private static SSLContext trusting(Path certificate)
            throws IOException, GeneralSecurityException {
        Path ofTheJdk = Path.of(System.getProperty("java.home"), "lib", "security", "cacerts");
        KeyStore trusted = KeyStore.getInstance(ofTheJdk.toFile(), (char[]) null);
        try (InputStream pem = Files.newInputStream(certificate)) {
            CertificateFactory x509 = CertificateFactory.getInstance("X.509");
            trusted.setCertificateEntry("company", x509.generateCertificate(pem));
        }
        TrustManagerFactory factory =
                TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(trusted);
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(null, factory.getTrustManagers(), null);
        return tls;
    }
}
