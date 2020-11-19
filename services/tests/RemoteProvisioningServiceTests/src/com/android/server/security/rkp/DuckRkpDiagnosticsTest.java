/* SPDX-License-Identifier: Apache-2.0 */
package com.android.server.security.rkp;

import static com.google.common.truth.Truth.assertThat;

import android.os.Bundle;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;

public class DuckRkpDiagnosticsTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void exportsOnlyAllowlistedFieldsAndValues() throws Exception {
        Bundle state = new Bundle();
        String secret = "DO_NOT_EXPORT_PRIVATE_KEY_OR_DEVICE_ID";
        state.putString("keybox", secret);
        state.putString("csr", secret);
        state.putString("fingerprint", secret);
        state.putString("error", secret);
        state.putString("backend", secret);
        state.putStringArray("conflicting_modules", new String[] {"tricky_store", secret});
        state.putLong("request_elapsed_ms", 1234);
        state.putString("request_state", "timed_out_worker_running");
        String report = DuckRkpDiagnostics.report(state);
        assertThat(report).doesNotContain(secret);
        JSONObject json = new JSONObject(report);
        assertThat(json.has("keybox")).isFalse();
        assertThat(json.has("csr")).isFalse();
        assertThat(json.has("fingerprint")).isFalse();
        assertThat(json.getString("backend")).isEqualTo("unknown");
        assertThat(json.getString("error")).isEqualTo("unknown");
        assertThat(json.getString("play_integrity")).isEqualTo("not_checked");
        assertThat(json.getLong("request_elapsed_ms")).isEqualTo(1234);
        assertThat(json.getJSONArray("conflicting_modules").length()).isEqualTo(1);
    }

    @Test
    public void detectsKnownEnabledModulesWithoutChangingFiles() throws Exception {
        File directory = temporary.newFolder("modules");
        File enabled = new File(directory, "tricky_store");
        assertThat(enabled.mkdir()).isTrue();
        File disabled = new File(directory, "playintegrityfix");
        assertThat(disabled.mkdir()).isTrue();
        File marker = new File(disabled, "disable");
        assertThat(marker.createNewFile()).isTrue();
        File unrelated = new File(directory, "private_module_name");
        assertThat(unrelated.mkdir()).isTrue();
        DuckRkpDiagnostics.Conflicts result = DuckRkpDiagnostics.scan(directory);
        assertThat(result.status()).isEqualTo("detected");
        assertThat(result.modules()).containsExactly("tricky_store");
        assertThat(enabled.isDirectory()).isTrue();
        assertThat(new File(enabled, "disable").exists()).isFalse();
        assertThat(marker.exists()).isTrue();
        assertThat(unrelated.isDirectory()).isTrue();
    }

    @Test
    public void missingModuleDirectoryIsUnavailableRatherThanClean() {
        assertThat(DuckRkpDiagnostics.scan(new File(temporary.getRoot(), "missing")).status())
                .isEqualTo("unavailable");
    }

    @Test
    public void emptyReadableDirectoryReportsOnlyTheScopedScan() throws Exception {
        assertThat(DuckRkpDiagnostics.scan(temporary.newFolder("empty")).status())
                .isEqualTo("none_detected");
    }
}
