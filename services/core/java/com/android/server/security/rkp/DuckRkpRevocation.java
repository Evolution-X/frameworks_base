/* SPDX-License-Identifier: Apache-2.0 */
package com.android.server.security.rkp;

import android.os.Environment;
import android.os.FileUtils;
import android.os.SystemClock;
import android.util.AtomicFile;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.HttpsURLConnection;

final class DuckRkpRevocation {
    static final long MAX_AGE_MS = TimeUnit.HOURS.toMillis(24);
    private static final int LIMIT = 8 * 1024 * 1024;
    private static final String URL_STRING = "https://android.googleapis.com/attestation/status";

    record Result(String status, long checkedAt, boolean cached, boolean stale) {
        static Result unknown() {
            return new Result("unknown", 0, false, false);
        }
    }

    private final AtomicFile mCache = new AtomicFile(
            new File(Environment.getDataSystemDirectory(), "duck_rkp_revocation.json"));
    private long mNextFetchElapsed;

    Result check(List<X509Certificate> certificates) {
        if (certificates.isEmpty()) return Result.unknown();
        JSONObject cached = null;
        long checkedAt = 0;
        long now = System.currentTimeMillis();
        try (InputStream input = mCache.openRead()) {
            JSONObject saved = new JSONObject(new String(readBounded(input), StandardCharsets.UTF_8));
            checkedAt = saved.getLong("fetched_at");
            cached = saved.getJSONObject("entries");
            if (isFresh(checkedAt, now)) {
                return new Result(evaluate(cached, certificates), checkedAt, true, false);
            }
        } catch (Exception ignored) {
            cached = null;
            checkedAt = 0;
        }
        if (SystemClock.elapsedRealtime() < mNextFetchElapsed) {
            return offline(cached, checkedAt, certificates, now);
        }
        try {
            JSONObject entries = fetch();
            String status = evaluate(entries, certificates);
            checkedAt = System.currentTimeMillis();
            save(entries, checkedAt);
            return new Result(status, checkedAt, false, false);
        } catch (Exception ignored) {
            mNextFetchElapsed = SystemClock.elapsedRealtime() + TimeUnit.HOURS.toMillis(1);
            return offline(cached, checkedAt, certificates, now);
        }
    }

    static Result offline(JSONObject entries, long checkedAt, List<X509Certificate> certificates,
            long now) {
        if (entries == null || checkedAt <= 0 || checkedAt > now) return Result.unknown();
        try {
            String status = evaluate(entries, certificates);
            return new Result("good".equals(status) ? "stale" : status, checkedAt, true, true);
        } catch (Exception invalidCache) {
            return Result.unknown();
        }
    }

    static boolean isFresh(long checkedAt, long now) {
        return checkedAt > 0 && checkedAt <= now && now - checkedAt < MAX_AGE_MS;
    }

    static String evaluate(JSONObject entries, List<X509Certificate> certificates)
            throws Exception {
        if (certificates.isEmpty()) return "unknown";
        String result = "good";
        for (X509Certificate certificate : certificates) {
            // The status list uses the X.509 serial in hexadecimal, not the subject serial.
            String serial = certificate.getSerialNumber().toString(16);
            if (!entries.has(serial)) continue;
            String status;
            try {
                status = entries.getJSONObject(serial).getString("status");
            } catch (Exception malformedEntry) {
                if (!"suspended".equals(result)) result = "unknown";
                continue;
            }
            if ("REVOKED".equals(status)) return "revoked";
            if ("SUSPENDED".equals(status)) result = "suspended";
            else if (!"suspended".equals(result)) result = "unknown";
        }
        return result;
    }

    private static byte[] readBounded(InputStream input) throws Exception {
        byte[] data = input.readNBytes(LIMIT + 1);
        if (data.length > LIMIT) throw new java.io.IOException("Revocation list too large");
        return data;
    }

    private static JSONObject fetch() throws Exception {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(URL_STRING).openConnection();
        try {
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/json");
            if (connection.getResponseCode() != 200 || connection.getContentLengthLong() > LIMIT) {
                throw new java.io.IOException("Revocation list unavailable");
            }
            long deadline = SystemClock.elapsedRealtime() + TimeUnit.SECONDS.toMillis(30);
            try (InputStream input = connection.getInputStream();
                    java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (count > LIMIT - output.size() || SystemClock.elapsedRealtime() > deadline) {
                        throw new java.io.IOException("Revocation list read limit");
                    }
                    output.write(buffer, 0, count);
                }
                return new JSONObject(output.toString(StandardCharsets.UTF_8))
                        .getJSONObject("entries");
            }
        } finally {
            connection.disconnect();
        }
    }

    private void save(JSONObject entries, long checkedAt) {
        FileOutputStream output = null;
        try {
            byte[] encoded = new JSONObject().put("fetched_at", checkedAt)
                    .put("entries", entries).toString().getBytes(StandardCharsets.UTF_8);
            if (encoded.length > LIMIT) return;
            output = mCache.startWrite();
            if (FileUtils.setPermissions(output.getFD(), 0600, -1, -1) != 0) {
                throw new java.io.IOException("Cannot protect revocation cache");
            }
            output.write(encoded);
            mCache.finishWrite(output);
        } catch (Exception ignored) {
            if (output != null) mCache.failWrite(output);
        }
    }
}
