/* SPDX-License-Identifier: Apache-2.0 */
package com.android.server.security.rkp;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.List;

import javax.security.auth.x500.X500Principal;

public class DuckRkpCertificatesTest {
    private static X509Certificate certificate(String subject) throws Exception {
        X509Certificate certificate = mock(X509Certificate.class);
        X500Principal principal = new X500Principal("CN=" + subject);
        when(certificate.getSubjectX500Principal()).thenReturn(principal);
        when(certificate.getIssuerX500Principal()).thenReturn(principal);
        when(certificate.getEncoded()).thenReturn(principal.getEncoded());
        when(certificate.getBasicConstraints()).thenReturn(2);
        when(certificate.getNotAfter()).thenReturn(new Date(Long.MAX_VALUE));
        return certificate;
    }

    @Test
    public void rejectsDuplicateCertificates() throws Exception {
        X509Certificate root = certificate("root");
        assertThat(assertThrows(IllegalArgumentException.class,
                () -> DuckRkpCertificates.validate(List.of(root, root))))
                .hasMessageThat().contains("Duplicate");
    }

    @Test
    public void rejectsNonSelfIssuedRoot() throws Exception {
        X509Certificate root = certificate("root");
        when(root.getIssuerX500Principal()).thenReturn(new X500Principal("CN=other"));
        assertThat(assertThrows(IllegalArgumentException.class,
                () -> DuckRkpCertificates.validate(List.of(certificate("signer"), root))))
                .hasMessageThat().contains("not self-issued");
    }

    @Test
    public void checksAllCertificateDatesAtTheSameInstantAndRejectsUntrustedRoot()
            throws Exception {
        X509Certificate signer = certificate("signer");
        X509Certificate root = certificate("root");
        assertThat(assertThrows(IllegalArgumentException.class,
                () -> DuckRkpCertificates.validate(List.of(signer, root))))
                .hasMessageThat().contains("Untrusted");
        ArgumentCaptor<Date> signerDate = ArgumentCaptor.forClass(Date.class);
        ArgumentCaptor<Date> rootDate = ArgumentCaptor.forClass(Date.class);
        verify(signer).checkValidity(signerDate.capture());
        verify(root).checkValidity(rootDate.capture());
        assertThat(signerDate.getValue()).isSameInstanceAs(rootDate.getValue());
    }

    @Test
    public void preservesExpiredAndNotYetValidFailures() throws Exception {
        X509Certificate signer = certificate("signer");
        X509Certificate root = certificate("root");
        doThrow(new CertificateExpiredException()).when(signer).checkValidity(any(Date.class));
        assertThrows(CertificateExpiredException.class,
                () -> DuckRkpCertificates.validate(List.of(signer, root)));
        doThrow(new CertificateNotYetValidException()).when(signer).checkValidity(any(Date.class));
        assertThrows(CertificateNotYetValidException.class,
                () -> DuckRkpCertificates.validate(List.of(signer, root)));
    }
}
