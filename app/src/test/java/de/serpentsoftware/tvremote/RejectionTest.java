package de.serpentsoftware.tvremote;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.EOFException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.security.cert.CertificateException;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;

import org.junit.Test;

public class RejectionTest {
    @Test
    public void certificateAlertsAreRejections() {
        assertTrue(RemoteConnection.isRejection(new SSLHandshakeException(
                "Read error: ssl=0x7b: Failure in SSL library, usually a protocol error\n"
                        + "error:10000416:SSL routines:OPENSSL_internal:SSLV3_ALERT_CERTIFICATE_UNKNOWN")));
        assertTrue(RemoteConnection.isRejection(new SSLException("Received fatal alert: bad_certificate")));
        assertTrue(RemoteConnection.isRejection(new SSLException("TLSV1_ALERT_CERTIFICATE_REQUIRED")));
        SSLHandshakeException changed = new SSLHandshakeException("handshake failed");
        changed.initCause(new CertificateException(Identity.CERT_CHANGED));
        assertTrue(RemoteConnection.isRejection(changed));
    }

    @Test
    public void wakeUpHiccupsAreNotRejections() {
        assertFalse(RemoteConnection.isRejection(new SSLException("Connection reset",
                new SocketException("Connection reset"))));
        assertFalse(RemoteConnection.isRejection(new SSLHandshakeException("connection closed")));
        assertFalse(RemoteConnection.isRejection(new SSLException("Read timed out",
                new SocketTimeoutException("Read timed out"))));
        assertFalse(RemoteConnection.isRejection(new SSLException(new EOFException())));
        assertFalse(RemoteConnection.isRejection(new SSLException((String) null)));
    }
}
