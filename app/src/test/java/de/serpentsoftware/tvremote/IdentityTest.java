package de.serpentsoftware.tvremote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.io.File;
import java.nio.file.Files;

import org.junit.Test;

public class IdentityTest {
    @Test
    public void createsValidSelfSignedCertificateAndReloadsIt() throws Exception {
        File dir = Files.createTempDirectory("identity").toFile();
        Identity a = Identity.loadOrCreate(dir);
        a.certificate.verify(a.certificate.getPublicKey());
        a.certificate.checkValidity();
        assertEquals("CN=atvremote", a.certificate.getSubjectX500Principal().getName());
        assertEquals(2048, a.publicKey().getModulus().bitLength());
        Identity b = Identity.loadOrCreate(dir);
        assertEquals(a.certificate, b.certificate);
        assertNotNull(b.socketFactory(null));
    }
}
