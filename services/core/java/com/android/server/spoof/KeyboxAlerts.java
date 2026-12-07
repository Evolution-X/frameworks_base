/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.server.spoof;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.os.UserHandle;
import android.provider.Settings;
import android.security.trickystore.TrickyStoreService;
import android.text.format.DateFormat;
import android.util.Log;

import com.android.internal.R;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.Date;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Notifications about the installed TrickyStore keybox: revoked or suspended by
 * Google, expiring soon, or expired. Covers both the official mirror keybox and
 * one the user imported, with wording for each: a mirror keybox is replaced
 * automatically once a new one is published, a user keybox only by the user.
 *
 * Revocation verdicts come from TrickyStoreService's own daily check; expiry is
 * read from the keybox certificates on every sync. Each alert is shown once per
 * keybox, and everything is cleared as soon as the keybox changes (mirror update
 * or import), so a fixed keybox never leaves a stale warning behind.
 *
 * All methods run on AxSpoofManager's handler thread.
 */
final class KeyboxAlerts {
    private static final String TAG = "KeyboxAlerts";

    /** Settings.Secure switch, on unless set to 0. Shown in Evolver's TrickyStore screen. */
    static final String ENABLED_KEY = "spoof_trickystore_keybox_alerts";

    /** Settings.Secure JSON: {"hash", "revoked", "leads": [days already warned about]}. */
    private static final String STATE_KEY = "spoof_trickystore_keybox_alert_state";

    /** Days before expiry to warn, largest first. 0 stands for "expired". */
    private static final int[] LEAD_DAYS = {7, 1};
    private static final int LEAD_EXPIRED = 0;

    private static final String CHANNEL_ID = "keybox_alerts";
    private static final int NOTIFY_REVOKED = 0x6b62;
    private static final int NOTIFY_EXPIRY = 0x6b63;

    private static final String SETTINGS_PACKAGE = "com.android.settings";
    private static final String SUB_SETTINGS = "com.android.settings.SubSettings";
    private static final String EXTRA_SHOW_FRAGMENT = ":settings:show_fragment";
    private static final String TRICKYSTORE_FRAGMENT =
            "org.evolution.settings.fragments.miscellaneous.TrickyStore";

    private static final long DAY_MS = TimeUnit.DAYS.toMillis(1);
    private static final Pattern PEM = Pattern.compile(
            "-----BEGIN CERTIFICATE-----([\\s\\S]+?)-----END CERTIFICATE-----");

    private final Context mContext;
    private final ContentResolver mResolver;

    KeyboxAlerts(Context context) {
        mContext = context;
        mResolver = context.getContentResolver();
    }

    private static final class State {
        String hash = "";
        boolean revoked;
        final Set<Integer> leads = new HashSet<>();
    }

    /**
     * Brings the notifications in line with [keyboxXml], the installed keybox, or
     * null when none applies (none installed, TrickyStore off, Duck RKP). Posts the
     * expiry warning that has come due, if any.
     */
    void sync(String keyboxXml, boolean userKeybox) {
        if (keyboxXml == null || !isEnabled()) {
            cancelAll();
            return;
        }
        State state = stateFor(keyboxXml);
        if (state.revoked) return; // an expiry warning for a revoked keybox is only noise

        Long expiry = earliestExpiry(keyboxXml);
        if (expiry == null) return;
        long left = expiry - System.currentTimeMillis();

        int due = -1;
        if (left <= 0) {
            due = LEAD_EXPIRED;
        } else {
            for (int lead : LEAD_DAYS) {
                if (left <= lead * DAY_MS) due = lead;
            }
        }
        if (due < 0 || state.leads.contains(due)) return;

        postExpiry(due, expiry, userKeybox);
        // A later, closer warning still fires; earlier ones it supersedes don't.
        state.leads.add(due);
        for (int lead : LEAD_DAYS) {
            if (lead > due) state.leads.add(lead);
        }
        saveState(state);
    }

    /** A revocation check of [keyboxXml] came back with [status] (TrickyStoreService.REVOCATION_*). */
    void onRevocationChecked(String keyboxXml, String currentXml, boolean userKeybox,
            String status, String reason) {
        if (currentXml == null || !isEnabled()) return;
        // The check runs on its own thread; the keybox may have changed meanwhile.
        if (!sha256(keyboxXml).equals(sha256(currentXml))) return;

        State state = stateFor(currentXml);
        if (TrickyStoreService.REVOCATION_OK.equals(status)) {
            if (state.revoked) {
                // A suspension can be lifted.
                cancel(NOTIFY_REVOKED);
                state.revoked = false;
                saveState(state);
            }
            return;
        }
        if (state.revoked) return;
        cancel(NOTIFY_EXPIRY);
        postRevoked(TrickyStoreService.REVOCATION_SUSPENDED.equals(status), reason, userKeybox);
        state.revoked = true;
        saveState(state);
    }

    private boolean isEnabled() {
        return Settings.Secure.getIntForUser(mResolver, ENABLED_KEY, 1,
                UserHandle.USER_SYSTEM) != 0;
    }

    /** The saved state if it belongs to [xml]; otherwise a fresh one, clearing old alerts. */
    private State stateFor(String xml) {
        String hash = sha256(xml);
        State state = readState();
        if (hash.equals(state.hash)) return state;
        cancel(NOTIFY_REVOKED);
        cancel(NOTIFY_EXPIRY);
        State fresh = new State();
        fresh.hash = hash;
        saveState(fresh);
        return fresh;
    }

    private State readState() {
        State state = new State();
        try {
            String raw = Settings.Secure.getStringForUser(mResolver, STATE_KEY,
                    UserHandle.USER_SYSTEM);
            if (raw == null || raw.isEmpty()) return state;
            JSONObject o = new JSONObject(raw);
            state.hash = o.optString("hash", "");
            state.revoked = o.optBoolean("revoked", false);
            JSONArray leads = o.optJSONArray("leads");
            if (leads != null) {
                for (int i = 0; i < leads.length(); i++) state.leads.add(leads.optInt(i));
            }
        } catch (Exception e) {
            Log.w(TAG, "Unreadable alert state, starting over", e);
        }
        return state;
    }

    private void saveState(State state) {
        try {
            JSONObject o = new JSONObject();
            o.put("hash", state.hash);
            o.put("revoked", state.revoked);
            JSONArray leads = new JSONArray();
            for (int lead : state.leads) leads.put(lead);
            o.put("leads", leads);
            Settings.Secure.putStringForUser(mResolver, STATE_KEY, o.toString(),
                    UserHandle.USER_SYSTEM);
        } catch (Exception e) {
            Log.w(TAG, "Failed to save alert state", e);
        }
    }

    private void cancelAll() {
        cancel(NOTIFY_REVOKED);
        cancel(NOTIFY_EXPIRY);
        Settings.Secure.putStringForUser(mResolver, STATE_KEY, null, UserHandle.USER_SYSTEM);
    }

    private void postRevoked(boolean suspended, String reason, boolean userKeybox) {
        String why = reason == null || reason.isEmpty()
                ? mContext.getString(R.string.keybox_alert_reason_unknown) : reason;
        post(NOTIFY_REVOKED,
                mContext.getString(suspended
                        ? R.string.keybox_alert_suspended_title
                        : R.string.keybox_alert_revoked_title),
                mContext.getString(userKeybox
                        ? R.string.keybox_alert_revoked_text_user
                        : R.string.keybox_alert_revoked_text_official, why));
        Log.i(TAG, "Keybox " + (suspended ? "suspended" : "revoked") + ": " + why);
    }

    private void postExpiry(int lead, long expiry, boolean userKeybox) {
        String title;
        String text;
        if (lead == LEAD_EXPIRED) {
            title = mContext.getString(R.string.keybox_alert_expired_title);
            text = mContext.getString(userKeybox
                    ? R.string.keybox_alert_expired_text_user
                    : R.string.keybox_alert_expired_text_official);
        } else {
            int days = (int) Math.max(1,
                    Math.min(lead, (expiry - System.currentTimeMillis() + DAY_MS - 1) / DAY_MS));
            String date = DateFormat.getMediumDateFormat(mContext).format(new Date(expiry));
            title = mContext.getResources().getQuantityString(
                    R.plurals.keybox_alert_expiry_title, days, days);
            text = mContext.getString(userKeybox
                    ? R.string.keybox_alert_expiry_text_user
                    : R.string.keybox_alert_expiry_text_official, date);
        }
        post(NOTIFY_EXPIRY, title, text);
        Log.i(TAG, "Keybox expiry alert posted: " + title);
    }

    private void post(int id, String title, String text) {
        NotificationManager nm = mContext.getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                mContext.getString(R.string.keybox_alerts_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription(mContext.getString(R.string.keybox_alerts_channel_description));
        nm.createNotificationChannel(channel);

        Intent open = new Intent(Intent.ACTION_MAIN)
                .setClassName(SETTINGS_PACKAGE, SUB_SETTINGS)
                .putExtra(EXTRA_SHOW_FRAGMENT, TRICKYSTORE_FRAGMENT)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        PendingIntent contentIntent = PendingIntent.getActivityAsUser(mContext, id, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT,
                null, UserHandle.CURRENT);

        Notification notification = new Notification.Builder(mContext, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setColor(mContext.getColor(R.color.system_notification_accent_color))
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(contentIntent)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build();
        nm.notifyAsUser(TAG, id, notification, UserHandle.ALL);
    }

    private void cancel(int id) {
        NotificationManager nm = mContext.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancelAsUser(TAG, id, UserHandle.ALL);
    }

    /** Earliest notAfter of any certificate in the keybox, or null if none parse. */
    private static Long earliestExpiry(String xml) {
        Long earliest = null;
        try {
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            Matcher m = PEM.matcher(xml);
            while (m.find()) {
                try {
                    byte[] der = Base64.getDecoder().decode(m.group(1).replaceAll("\\s", ""));
                    X509Certificate cert = (X509Certificate) factory.generateCertificate(
                            new ByteArrayInputStream(der));
                    long notAfter = cert.getNotAfter().getTime();
                    if (earliest == null || notAfter < earliest) earliest = notAfter;
                } catch (Exception ignored) {
                    // skip a certificate that doesn't parse
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to read keybox certificates", e);
        }
        return earliest;
    }

    private static String sha256(String s) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }
}
