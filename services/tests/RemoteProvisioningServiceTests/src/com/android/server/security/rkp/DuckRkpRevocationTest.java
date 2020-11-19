/* SPDX-License-Identifier: Apache-2.0 */
package com.android.server.security.rkp;

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.json.JSONObject;
import org.junit.Test;

import java.math.BigInteger;
import java.security.cert.X509Certificate;
import java.util.List;

public class DuckRkpRevocationTest {
    private static X509Certificate certificate(String serial) {
        X509Certificate certificate = mock(X509Certificate.class);
        when(certificate.getSerialNumber()).thenReturn(new BigInteger(serial, 16));
        return certificate;
    }

    @Test
    public void checksIntermediateAndRootInAdditionToLeaf() throws Exception {
        List<X509Certificate> chain = List.of(certificate("a"), certificate("b"), certificate("c"));
        assertThat(DuckRkpRevocation.evaluate(new JSONObject(
                "{\"b\":{\"status\":\"REVOKED\"}}"), chain)).isEqualTo("revoked");
        assertThat(DuckRkpRevocation.evaluate(new JSONObject(
                "{\"c\":{\"status\":\"SUSPENDED\"}}"), chain)).isEqualTo("suspended");
    }

    @Test
    public void usesCanonicalHexRatherThanDecimalOrPaddedSerial() throws Exception {
        List<X509Certificate> chain = List.of(certificate("000a"));
        assertThat(DuckRkpRevocation.evaluate(new JSONObject(
                "{\"a\":{\"status\":\"REVOKED\"}}"), chain)).isEqualTo("revoked");
        assertThat(DuckRkpRevocation.evaluate(new JSONObject(
                "{\"10\":{\"status\":\"REVOKED\"}}"), chain)).isEqualTo("good");
    }

    @Test
    public void malformedOrUnknownMatchedEntryNeverMeansGood() throws Exception {
        for (String entry : new String[] {"null", "{}", "{\"status\":\"NEW_STATUS\"}"}) {
            assertThat(DuckRkpRevocation.evaluate(new JSONObject("{\"a\":" + entry + "}"),
                    List.of(certificate("a")))).isEqualTo("unknown");
        }
        assertThat(DuckRkpRevocation.evaluate(new JSONObject(), List.of())).isEqualTo("unknown");
    }

    @Test
    public void revocationTakesPrecedenceOverUnknownAndSuspended() throws Exception {
        JSONObject entries = new JSONObject("{\"a\":null,\"b\":{\"status\":\"SUSPENDED\"},"
                + "\"c\":{\"status\":\"REVOKED\"}}");
        assertThat(DuckRkpRevocation.evaluate(entries,
                List.of(certificate("a"), certificate("b"), certificate("c"))))
                .isEqualTo("revoked");
    }

    @Test
    public void freshnessRejectsMissingFutureAndExpiredTimestamps() {
        long now = DuckRkpRevocation.MAX_AGE_MS * 10;
        assertThat(DuckRkpRevocation.isFresh(now - 1, now)).isTrue();
        assertThat(DuckRkpRevocation.isFresh(0, now)).isFalse();
        assertThat(DuckRkpRevocation.isFresh(now + 1, now)).isFalse();
        assertThat(DuckRkpRevocation.isFresh(now - DuckRkpRevocation.MAX_AGE_MS, now)).isFalse();
    }

    @Test
    public void offlineCacheCannotAssertGoodAndKeepsNegativeWarning() throws Exception {
        long now = DuckRkpRevocation.MAX_AGE_MS * 10;
        long before = now - DuckRkpRevocation.MAX_AGE_MS;
        List<X509Certificate> chain = List.of(certificate("a"));
        DuckRkpRevocation.Result stale = DuckRkpRevocation.offline(new JSONObject(), before,
                chain, now);
        assertThat(stale.status()).isEqualTo("stale");
        assertThat(stale.stale()).isTrue();
        assertThat(stale.cached()).isTrue();
        DuckRkpRevocation.Result revoked = DuckRkpRevocation.offline(new JSONObject(
                "{\"a\":{\"status\":\"REVOKED\"}}"), before, chain, now);
        assertThat(revoked.status()).isEqualTo("revoked");
        assertThat(revoked.stale()).isTrue();
        assertThat(DuckRkpRevocation.offline(null, before, chain, now).status())
                .isEqualTo("unknown");
        assertThat(DuckRkpRevocation.offline(new JSONObject(), now + 1, chain, now).status())
                .isEqualTo("unknown");
    }
}
