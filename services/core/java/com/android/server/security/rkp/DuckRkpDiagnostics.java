/* SPDX-License-Identifier: Apache-2.0 */
package com.android.server.security.rkp;

import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

final class DuckRkpDiagnostics {
    private static final Set<String> MODULES = Set.of(
            "tricky_store", "teesim", "playintegrityfix", "playintegrityfork", "integritybox");
    private static final Set<String> ERRORS = Set.of("", "network_error", "http_error",
            "hal_unavailable", "hal_unsupported", "hal_rejected", "native_rejected",
            "native_unavailable", "native_transport", "native_timeout", "missing_eek",
            "invalid_hal_response", "invalid_response", "submission_unknown", "timeout",
            "certificate_invalid", "stored_key_invalid", "certificate_expired",
            "certificate_not_yet_valid", "canceled", "save_failed", "settings_unavailable",
            "provision_failed");

    record Conflicts(String status, List<String> modules) {}

    static Conflicts scan(File directory) {
        if (!directory.isDirectory() || !directory.canRead() || !directory.canExecute()) {
            return new Conflicts("unavailable", List.of());
        }
        List<String> found = new ArrayList<>();
        boolean complete = true;
        for (String id : MODULES) {
            File module = new File(directory, id);
            if (!module.isDirectory()) continue;
            if (!module.canRead() || !module.canExecute()) {
                complete = false;
                continue;
            }
            if (!new File(module, "disable").exists() && !new File(module, "remove").exists()) {
                found.add(id);
            }
        }
        found.sort(String::compareTo);
        return new Conflicts(!found.isEmpty() ? "detected" : complete ? "none_detected"
                : "unavailable", List.copyOf(found));
    }

    static String report(Bundle state) {
        try {
            JSONObject report = new JSONObject().put("schema_version", 1)
                    .put("play_integrity", "not_checked");
            for (String key : new String[] {"available", "enabled", "busy", "active", "imported",
                    "has_keybox", "automatic_paused", "provisioning_blocked", "timed_out",
                    "health_check_running", "revocation_from_cache", "revocation_stale"}) {
                report.put(key, state.getBoolean(key));
            }
            for (String key : new String[] {"expires_at", "renew_at", "next_automatic_at",
                    "retry_after_ms", "request_elapsed_ms", "revocation_checked_at"}) {
                report.put(key, Math.max(0, state.getLong(key)));
            }
            report.put("detail", state.getInt("detail"))
                    .put("last_http_status", state.getInt("last_http_status"))
                    .put("certificate_count", Math.max(0, Math.min(64,
                            state.getInt("certificate_count"))))
                    .put("failure_count", Math.max(0, Math.min(5, state.getInt("failure_count"))))
                    .put("error", value(state, "error", ERRORS))
                    .put("stage", value(state, "stage", Set.of("idle", "hardware", "fetching",
                            "signing", "validating", "saving", "ready")))
                    .put("failed_stage", value(state, "failed_stage", Set.of("idle", "hardware",
                            "fetching", "signing", "validating", "saving", "ready")))
                    .put("backend", value(state, "backend", Set.of("none", "aidl", "native_v1",
                            "native_v2")))
                    .put("request_state", value(state, "request_state", Set.of("idle",
                            "in_progress", "complete", "failed", "timed_out",
                            "timed_out_worker_running", "canceling_worker_running",
                            "submission_unknown")))
                    .put("submission_state", value(state, "submission_state", Set.of(
                            "not_submitted", "possibly_submitted", "response_received", "unknown")))
                    .put("key_source", value(state, "key_source", Set.of("none", "generated",
                            "imported")))
                    .put("certificate_state", value(state, "certificate_state", Set.of("no_key",
                            "checking", "valid", "invalid", "expired", "not_yet_valid",
                            "imported_unverified")))
                    .put("revocation_status", value(state, "revocation_status", Set.of("good",
                            "revoked", "suspended", "unknown", "stale")))
                    .put("conflict_scan", value(state, "conflict_scan", Set.of("detected",
                            "none_detected", "unavailable")));
            JSONArray conflicts = new JSONArray();
            String[] ids = state.getStringArray("conflicting_modules");
            if (ids != null) for (String id : ids) if (MODULES.contains(id)) conflicts.put(id);
            report.put("conflicting_modules", conflicts);
            return report.toString(2);
        } catch (Exception e) {
            return "{\"schema_version\":1,\"error\":\"diagnostics_unavailable\"}";
        }
    }

    private static String value(Bundle state, String key, Set<String> allowed) {
        String value = state.getString(key, "unknown");
        return allowed.contains(value) ? value : "unknown";
    }
}
