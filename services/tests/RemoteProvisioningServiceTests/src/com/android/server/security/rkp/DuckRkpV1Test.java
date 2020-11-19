/* SPDX-License-Identifier: Apache-2.0 */
package com.android.server.security.rkp;

import static com.google.common.truth.Truth.assertThat;

import org.junit.Test;

import java.time.Instant;
import java.util.concurrent.TimeUnit;

public class DuckRkpV1Test {
    @Test
    public void httpResponsesNeverTriggerAnotherBackend() {
        for (int status : new int[] {400, 403, 408, 422, 429, 444, 500, 503}) {
            assertThat(DuckRkpV1.canTryAnotherBackend(
                    new DuckRkpV1.Failure("http_error", status))).isFalse();
        }
        for (String code : new String[] {"submission_unknown", "certificate_invalid", "timeout"}) {
            assertThat(DuckRkpV1.canTryAnotherBackend(new DuckRkpV1.Failure(code))).isFalse();
        }
        for (String code : new String[] {"hal_rejected", "native_rejected", "native_unavailable",
                "missing_eek", "invalid_hal_response"}) {
            assertThat(DuckRkpV1.canTryAnotherBackend(new DuckRkpV1.Failure(code))).isTrue();
        }
    }

    @Test
    public void retryAfterSupportsSecondsAndHttpDate() {
        long now = Instant.parse("2026-12-10T00:00:00Z").toEpochMilli();
        assertThat(DuckRkpV1.retryAfterMillis(" 3600 ", now))
                .isEqualTo(TimeUnit.HOURS.toMillis(1));
        assertThat(DuckRkpV1.retryAfterMillis("Thu, 10 Dec 2026 02:00:00 GMT", now))
                .isEqualTo(TimeUnit.HOURS.toMillis(2));
        assertThat(DuckRkpV1.retryAfterMillis("Wed, 09 Dec 2026 00:00:00 GMT", now))
                .isEqualTo(0);
    }

    @Test
    public void retryAfterRejectsMalformedValuesAndCapsLongDelays() {
        for (String value : new String[] {null, "", "no date", "-1", "+1", "1.5"}) {
            assertThat(DuckRkpV1.retryAfterMillis(value, 0)).isEqualTo(0);
        }
        for (String value : new String[] {"9999999999999999999999999", "172800",
                "Thu, 10 Dec 2026 02:00:00 GMT"}) {
            assertThat(DuckRkpV1.retryAfterMillis(value, 0))
                    .isEqualTo(DuckRkpV1.MAX_RETRY_AFTER_MS);
        }
    }
}
