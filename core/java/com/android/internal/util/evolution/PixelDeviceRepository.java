/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.internal.util.evolution;

import android.content.Context;
import android.os.Build;
import android.os.SystemProperties;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class PixelDeviceRepository {

    private static final String TAG = "PixelDeviceRepository";
    public static final String CACHE_KEY = "pi_pixel_device_cache";
    public static final String STABLE_CACHE_KEY = "pi_pixel_stable_device_cache";
    public static final String BETA_CACHE_KEY = "pi_pixel_beta_device_cache";
    private static final int CACHE_VERSION = 2;
    private static final String GOOGLE_URL = "https://developer.android.com";
    private static final String FACTORY_IMAGES_URL = "https://developers.google.com/android/images";

    private static volatile List<PixelProfile> sMemoryCache = null;
    private static final Object sFetchLock = new Object();
    private static final Object sStableFetchLock = new Object();
    private static final Object sBetaFetchLock = new Object();

    /** Set by fetchFromNetwork() when it couldn't fetch every device it listed. */
    private static volatile boolean sCanaryCrawlCut;
    /** When the cached Canary list was written from a cut crawl; 0 when complete. */
    private static final String CANARY_PARTIAL_KEY = "pi_pixel_device_cache_partial_at";
    /** How long a Canary list from a cut crawl is used before it is fetched again. */
    private static final long PARTIAL_RETRY_MS = 60L * 60 * 1000;

    /** Where a {@link PixelProfile} came from. */
    public static final String SOURCE_CANARY = "canary";
    public static final String SOURCE_BETA = "beta";
    public static final String SOURCE_STABLE = "stable";

    /**
     * PIF config key naming the channel a fingerprint was fetched from, so the
     * auto-refresh keeps it on that channel: {@link #CHANNEL_CANARY} (default when
     * absent) or {@link #CHANNEL_BETA}.
     */
    public static final String CONFIG_CHANNEL_KEY = "_channel";
    public static final String CHANNEL_CANARY = SOURCE_CANARY;
    public static final String CHANNEL_BETA = SOURCE_BETA;

    /** PIF config keys holding the Android version / QPR of the fetched build. */
    public static final String CONFIG_ANDROID_VERSION_KEY = "_android_version";
    public static final String CONFIG_QPR_KEY = "_qpr";

    /** This build's device codename, set by the Evolution-X build system. */
    private static final String OWN_DEVICE_PROP = "ro.evolution.device";

    /** A Canary fingerprint is replaced once it has this many days or fewer left. */
    public static final long REFETCH_WINDOW_DAYS = 15L;

    /** Beta cache age after which a non-forced getBetaProfiles() goes to the network. */
    private static final long BETA_CACHE_MAX_AGE_MS = 3L * 24 * 60 * 60 * 1000;

    /** Highest QPR whose beta OTA page is probed when the version page doesn't link it. */
    private static final int MAX_BETA_QPR = 4;

    /**
     * Bytes read from the start of a beta OTA zip, enough for its metadata entry when
     * that is the first entry and stored. Otherwise see {@link #readOtaMetadata}.
     */
    private static final int OTA_METADATA_BYTES = 16 * 1024;

    /** Bytes read from the end of an OTA zip to find its central directory. */
    private static final int OTA_TAIL_BYTES = 64 * 1024;

    /** Largest central directory or metadata entry read from an OTA zip. */
    private static final int OTA_MAX_RANGE_BYTES = 1024 * 1024;

    private static final String OTA_METADATA_ENTRY = "META-INF/com/android/metadata";

    public static final class PixelProfile {
        public final String codename;
        public final String model;
        public final String brand;
        public final String device;
        public final String product;
        public final String fingerprint;
        public final String buildId;
        public final String securityPatch;
        public final long fetchedAt;
        // Precise factory image publish date (yyyy-MM-dd), from the image's
        // Last-Modified header. Null when unavailable — callers fall back to
        // estimating from the canary month instead.
        public final String releaseDate;
        // SOURCE_CANARY (Flash Tool canary build), SOURCE_BETA (developer beta
        // OTA) or SOURCE_STABLE (public factory-images page, the Canary
        // channel's fallback for a device with no canary yet).
        public final String source;
        // source == SOURCE_CANARY. Only a canary build carries the ~6 week
        // expiry tracked by _canary_month / _canary_release_date.
        public final boolean isCanary;
        // Android version and QPR (0 = base release) of the beta cycle this
        // profile was fetched from. 0 when unknown (stable builds, old caches).
        public final int androidVersion;
        public final int qpr;

        public PixelProfile(String codename, String model, String brand, String device,
                String product, String fingerprint, String buildId,
                String securityPatch, long fetchedAt) {
            this(codename, model, brand, device, product, fingerprint, buildId,
                    securityPatch, fetchedAt, null, true);
        }

        public PixelProfile(String codename, String model, String brand, String device,
                String product, String fingerprint, String buildId,
                String securityPatch, long fetchedAt, String releaseDate) {
            this(codename, model, brand, device, product, fingerprint, buildId,
                    securityPatch, fetchedAt, releaseDate, true);
        }

        public PixelProfile(String codename, String model, String brand, String device,
                String product, String fingerprint, String buildId,
                String securityPatch, long fetchedAt, String releaseDate, boolean isCanary) {
            this(codename, model, brand, device, product, fingerprint, buildId,
                    securityPatch, fetchedAt, releaseDate,
                    isCanary ? SOURCE_CANARY : SOURCE_STABLE, 0, 0);
        }

        public PixelProfile(String codename, String model, String brand, String device,
                String product, String fingerprint, String buildId,
                String securityPatch, long fetchedAt, String releaseDate, String source,
                int androidVersion, int qpr) {
            this.codename      = codename;
            this.model         = model;
            this.brand         = brand;
            this.device        = device;
            this.product       = product;
            this.fingerprint   = fingerprint;
            this.buildId       = buildId;
            this.securityPatch = securityPatch;
            this.fetchedAt     = fetchedAt;
            this.releaseDate   = releaseDate;
            this.source        = source;
            this.isCanary      = SOURCE_CANARY.equals(source);
            this.androidVersion = androidVersion;
            this.qpr           = qpr;
        }

        // Kotlin-style getters for compatibility with existing call sites
        public String getCodename()      { return codename; }
        public String getModel()         { return model; }
        public String getBrand()         { return brand; }
        public String getDevice()        { return device; }
        public String getProduct()       { return product; }
        public String getFingerprint()   { return fingerprint; }
        public String getBuildId()       { return buildId; }
        public String getSecurityPatch() { return securityPatch; }
        public long   getFetchedAt()     { return fetchedAt; }
        public String getReleaseDate()   { return releaseDate; }
        public boolean isCanary()        { return isCanary; }
        public String getSource()        { return source; }
        public int    getAndroidVersion() { return androidVersion; }
        public int    getQpr()           { return qpr; }

        /** This profile's canary month (YYYY-MM), derived from securityPatch. */
        public String getCanaryMonth() {
            return securityPatch != null && securityPatch.length() >= 7
                    ? securityPatch.substring(0, 7) : null;
        }
    }

    public static final Map<String, String> DEVICE_MODEL_MAP;
    static {
        Map<String, String> m = new HashMap<>();
        m.put("oriole",    "Pixel 6");
        m.put("raven",     "Pixel 6 Pro");
        m.put("bluejay",   "Pixel 6a");
        m.put("panther",   "Pixel 7");
        m.put("cheetah",   "Pixel 7 Pro");
        m.put("lynx",      "Pixel 7a");
        m.put("felix",     "Pixel Fold");
        m.put("shiba",     "Pixel 8");
        m.put("husky",     "Pixel 8 Pro");
        m.put("akita",     "Pixel 8a");
        m.put("tangorpro", "Pixel Tablet");
        m.put("tokay",     "Pixel 9");
        m.put("caiman",    "Pixel 9 Pro");
        m.put("komodo",    "Pixel 9 Pro XL");
        m.put("comet",     "Pixel 9 Pro Fold");
        m.put("tegu",      "Pixel 9a");
        m.put("frankel",   "Pixel 10");
        m.put("blazer",    "Pixel 10 Pro");
        m.put("mustang",   "Pixel 10 Pro XL");
        m.put("rango",     "Pixel 10 Pro Fold");
        m.put("stallion",  "Pixel 10a");
        m.put("cubs",      "Pixel 11");
        m.put("grizzly",   "Pixel 11 Pro");
        m.put("kodiak",    "Pixel 11 Pro XL");
        m.put("yogi",      "Pixel 11 Pro Fold");
        m.put("formosan",  "Pixel 11a");
        m.put("galago",    "Pixel 12");
        m.put("sasquatch", "Pixel 12 Pro");
        m.put("silverback","Pixel 12 Pro XL");
        m.put("capuchin",  "Pixel 12 Pro Fold");
        DEVICE_MODEL_MAP = Collections.unmodifiableMap(m);
    }

    // Must be updated when a codename's *tier* (Pro XL vs Pro vs base vs a-series) is
    // confirmed — used only to pick the default codename, never to filter what the
    // network fetch returns. Newest-first; unranked/unknown codenames are simply not
    // eligible to become the default until added here.
    public static final List<String> GENERATION_ORDER = Collections.unmodifiableList(
            Arrays.asList(
                    // Pixel 11 series (current default tier: Pro XL)
                    "kodiak", "grizzly", "yogi", "cubs",
                    // Pixel 10 series
                    "mustang", "rango", "blazer", "frankel", "stallion",
                    // Pixel 9 series
                    "komodo", "caiman", "comet", "tokay", "tegu",
                    // Tablet
                    "tangorpro"
            ));

    // Device picker order, newest generation first (Pro XL, Pro, Fold, base, then a-series
    // within a generation). Display order only: it never filters what fetchFromNetwork()
    // returns, and a codename missing here is simply listed after the ranked ones.
    public static final List<String> PICKER_ORDER = Collections.unmodifiableList(
            Arrays.asList(
                    // Pixel 12 series
                    "silverback", "sasquatch", "capuchin", "galago",
                    // Pixel 11 series
                    "kodiak", "grizzly", "yogi", "cubs", "formosan",
                    // Pixel 10 series
                    "mustang", "rango", "blazer", "frankel", "stallion",
                    // Pixel 9 series
                    "komodo", "caiman", "comet", "tokay", "tegu",
                    // Tablet
                    "tangorpro",
                    // Pixel 8 series and Fold
                    "husky", "felix", "shiba", "akita",
                    // Pixel 7 series
                    "cheetah", "panther", "lynx",
                    // Pixel 6 series
                    "raven", "oriole", "bluejay"
            ));

    /**
     * Settings.Secure key AxSpoofManager keeps for the attestation chain TrickyStore
     * serves: "1" when it was issued through RKP (Duck RKP, or a keybox under
     * Google's "Droid CA" intermediates), "0" for a legacy factory keybox, unset
     * when no keybox is served. Derived; written by the system only.
     */
    public static final String CHAIN_RKP_KEY = "pi_attestation_chain_rkp";

    /** Highest launch SDK a legacy (non-RKP) chain is expected for: Android 12L. */
    private static final int LEGACY_CHAIN_MAX_INITIAL_SDK = 32;

    /** Folds and tablets: listed, but never picked as the default PIF device. */
    private static final Set<String> NOT_DEFAULT_PIF = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "felix", "comet", "rango", "yogi", "tangorpro")));

    /** DEVICE_INITIAL_SDK_INT used when a device's launch SDK isn't known. */
    public static final String DEFAULT_INITIAL_SDK = "32";

    /**
     * SDK level a Pixel launched with, for DEVICE_INITIAL_SDK_INT and
     * ro.product.first_api_level. Keeps the first API level consistent with the
     * spoofed device instead of claiming the Pixel 6a's for every codename.
     */
    public static String getInitialSdkInt(String device) {
        final String known = getKnownInitialSdkInt(device);
        return known != null ? known : DEFAULT_INITIAL_SDK;
    }

    /**
     * Launch SDK for the config's DEVICE_INITIAL_SDK_INT. A known codename always gets
     * its table value, because a configured one can be stale for the profile it came
     * with (a Pixel 10 Pro XL "mustang" config carrying the Pixel 6a's 32 fails the
     * fingerprint cross-check). Only a codename missing from the table falls back to
     * [configured], which may be null or empty if the config has none.
     */
    public static String resolveInitialSdkInt(String device, String configured) {
        final String known = getKnownInitialSdkInt(device);
        if (known != null) return known;
        return configured == null || configured.trim().isEmpty() ? null : configured.trim();
    }

    /** Launch SDK of a codename in the table, or null for an unknown or missing one. */
    private static String getKnownInitialSdkInt(String device) {
        if (device == null) return null;
        switch (device) {
            case "oriole":
            case "raven":
                return "31";
            case "bluejay":
                return "32";
            case "panther":
            case "cheetah":
            case "lynx":
            case "felix":
            case "tangorpro":
                return "33";
            case "shiba":
            case "husky":
            case "akita":
            case "tokay":
            case "caiman":
            case "komodo":
            case "comet":
                return "34";
            case "tegu":
                return "35";
            case "frankel":
            case "blazer":
            case "mustang":
            case "rango":
            case "stallion":
                return "36";
            case "cubs":
            case "grizzly":
            case "kodiak":
            case "yogi":
                return "37";
            default:
                return null;
        }
    }

    /**
     * Security patch ("YYYY-MM-DD") encoded in a Pixel build ID: CP3A.260905.009 is
     * 2026-09-05. For configs that carry no SECURITY_PATCH, so the device's own patch
     * date doesn't show next to a spoofed fingerprint. Null if [buildId] has no
     * well-formed YYMMDD segment.
     */
    public static String securityPatchFromBuildId(String buildId) {
        if (buildId == null) return null;
        final int firstDot = buildId.indexOf('.');
        final int secondDot = firstDot < 0 ? -1 : buildId.indexOf('.', firstDot + 1);
        if (firstDot < 0 || secondDot != firstDot + 7) return null;
        final String yymmdd = buildId.substring(firstDot + 1, secondDot);
        for (int i = 0; i < yymmdd.length(); i++) {
            final char c = yymmdd.charAt(i);
            if (c < '0' || c > '9') return null;
        }
        final int month = Integer.parseInt(yymmdd.substring(2, 4));
        final int day = Integer.parseInt(yymmdd.substring(4, 6));
        if (month < 1 || month > 12 || day < 1 || day > 31) return null;
        return "20" + yymmdd.substring(0, 2) + "-" + yymmdd.substring(2, 4) + "-"
                + yymmdd.substring(4, 6);
    }

    /**
     * Android release to report for [fingerprint] (brand/product/device:release/id/...).
     * A Canary fingerprint carries the literal "CANARY" where the release goes, which no
     * app can read as a version, so that case takes this ROM's own release instead. Null
     * when there is neither.
     */
    public static String releaseFromFingerprint(String fingerprint) {
        if (fingerprint != null) {
            final int colon = fingerprint.indexOf(':');
            final int slash = colon < 0 ? -1 : fingerprint.indexOf('/', colon + 1);
            if (slash > colon + 1) {
                final String release = fingerprint.substring(colon + 1, slash);
                if (!release.equalsIgnoreCase("CANARY")) return release;
            }
        }
        final String own = Build.VERSION.RELEASE;
        return own == null || own.isEmpty() ? null : own;
    }

    /**
     * Whether the attestation chain TrickyStore serves was issued through RKP, or
     * null when unknown (no keybox served, or not reported yet). See CHAIN_RKP_KEY.
     */
    public static Boolean isRkpChain(Context context) {
        String v = Settings.Secure.getString(context.getContentResolver(), CHAIN_RKP_KEY);
        if ("1".equals(v)) return Boolean.TRUE;
        if ("0".equals(v)) return Boolean.FALSE;
        return null;
    }

    /**
     * Order of Play Integrity profiles, most likely to pass first. Evolver's picker,
     * the default device and the auto-refresh all use it, so they can't drift.
     *  1. Expired canary prints and stable stand-ins last.
     *  2. The chain: on an RKP chain (or unknown) this device's own print first, as
     *     a fingerprint matching the hardware holds longest; on a legacy keybox,
     *     devices that launched on Android 12L or earlier first, the ones Google
     *     still expects factory-provisioned keys from.
     *  3. Freshness: canary days left, otherwise newest beta release, then patch.
     *  4. PICKER_ORDER, newest generation first, as the tiebreak.
     */
    public static java.util.Comparator<PixelProfile> profileOrder(Context context) {
        final Boolean rkp = isRkpChain(context);
        final boolean legacy = Boolean.FALSE.equals(rkp);
        final String own = getOwnDevice();
        return (a, b) -> {
            int c = Boolean.compare(isStale(a), isStale(b));
            if (c != 0) return c;
            c = Boolean.compare(!chainPreferred(a, legacy, own), !chainPreferred(b, legacy, own));
            if (c != 0) return c;
            c = compareFreshness(a, b);
            if (c != 0) return c;
            return Integer.compare(PICKER_ORDER.indexOf(a.codename),
                    PICKER_ORDER.indexOf(b.codename));
        };
    }

    /** [available] sorted with {@link #profileOrder}. */
    public static List<PixelProfile> sortProfiles(Context context,
            List<PixelProfile> available) {
        List<PixelProfile> sorted = new ArrayList<>(available);
        Collections.sort(sorted, profileOrder(context));
        return sorted;
    }

    /**
     * Codename Play Integrity spoofing should use from [available]: the first
     * phone in {@link #profileOrder}, or null when [available] has none.
     */
    public static String getDefaultPifCodename(Context context, List<PixelProfile> available) {
        PixelProfile p = defaultPifProfile(context, available);
        return p != null ? p.codename : null;
    }

    private static PixelProfile defaultPifProfile(Context context,
            List<PixelProfile> available) {
        for (PixelProfile p : sortProfiles(context, available)) {
            if (!NOT_DEFAULT_PIF.contains(p.codename) && isValidFingerprint(p.fingerprint)) {
                return p;
            }
        }
        return null;
    }

    /** An expired canary print, or a stable build standing in for a missing canary. */
    private static boolean isStale(PixelProfile p) {
        if (SOURCE_STABLE.equals(p.source)) return true;
        if (!p.isCanary) return false;
        Long daysLeft = getDaysUntilExpiry(p.getCanaryMonth(), p.releaseDate);
        return daysLeft != null && daysLeft < 0;
    }

    private static boolean chainPreferred(PixelProfile p, boolean legacy, String own) {
        if (!legacy) return !own.isEmpty() && own.equals(p.device);
        String sdk = getKnownInitialSdkInt(p.device);
        try {
            return sdk != null && Integer.parseInt(sdk) <= LEGACY_CHAIN_MAX_INITIAL_SDK;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** Negative when [a] is fresher than [b]. */
    private static int compareFreshness(PixelProfile a, PixelProfile b) {
        if (a.isCanary && b.isCanary) {
            Long da = getDaysUntilExpiry(a.getCanaryMonth(), a.releaseDate);
            Long db = getDaysUntilExpiry(b.getCanaryMonth(), b.releaseDate);
            long la = da != null ? da : Long.MIN_VALUE;
            long lb = db != null ? db : Long.MIN_VALUE;
            if (la != lb) return Long.compare(lb, la);
        } else {
            if (a.androidVersion != b.androidVersion) {
                return Integer.compare(b.androidVersion, a.androidVersion);
            }
            if (a.qpr != b.qpr) return Integer.compare(b.qpr, a.qpr);
        }
        String pa = a.securityPatch != null ? a.securityPatch : "";
        String pb = b.securityPatch != null ? b.securityPatch : "";
        return pb.compareTo(pa);
    }

    // Shared default spoof target packages — single source of truth used by both
    // PixelPropsUtils (runtime) and PixelPropsSettings (UI), rather than three
    // separately-maintained copies.
    public static final Set<String> DEFAULT_PP_TARGETS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "com.amazon.avod.thirdpartyclient",
                    "com.android.chrome",
                    "com.breel.wallpapers20",
                    "com.disney.disneyplus",
                    "com.google.android.aicore",
                    "com.google.android.apps.accessibility.magnifier",
                    "com.google.android.apps.ai.icons",
                    "com.google.android.apps.aiwallpapers",
                    "com.google.android.apps.bard",
                    "com.google.android.apps.customization.pixel",
                    "com.google.android.apps.emojiwallpaper",
                    "com.google.android.apps.pixel.agent",
                    "com.google.android.apps.pixel.creativeassistant",
                    "com.google.android.apps.pixel.customizationbundle",
                    "com.google.android.apps.pixel.nowplaying",
                    "com.google.android.apps.pixel.psi",
                    "com.google.android.apps.pixel.subzero",
                    "com.google.android.apps.pixel.support",
                    "com.google.android.apps.privacy.wildlife",
                    "com.google.android.apps.subscriptions.red",
                    "com.google.android.apps.wallpaper",
                    "com.google.android.apps.wallpaper.pixel",
                    "com.google.android.apps.weather",
                    "com.google.android.googlequicksearchbox",
                    "com.google.android.pcs",
                    "com.google.android.wallpaper.effects",
                    "com.google.pixel.livewallpaper",
                    "com.microsoft.android.smsorganizer",
                    "com.nhs.online.nhsonline",
                    "com.nothing.smartcenter",
                    "com.realme.link",
                    "in.startv.hotstar",
                    "jp.id_credit_sp2.android"
            )));

    /**
     * Returns the newest ranked codename present in [available], per GENERATION_ORDER.
     * Unranked/unrecognized codenames (e.g. a not-yet-confirmed Pixel 11 tier) are
     * never auto-selected as default — add them to GENERATION_ORDER once confirmed.
     */
    public static String getDefaultPhoneCodename(List<PixelProfile> available) {
        Set<String> present = new HashSet<>();
        for (PixelProfile p : available) present.add(p.codename);
        for (String c : GENERATION_ORDER) {
            if (present.contains(c)) return c;
        }
        return "kodiak";
    }

    public static String getDefaultPhoneCodename() {
        return getDefaultPhoneCodename(FALLBACK_PROFILES);
    }

    // Hardcoded fallback profiles — only used when network fails AND cache is empty
    public static final List<PixelProfile> FALLBACK_PROFILES;
    static {
        List<PixelProfile> f = new ArrayList<>();
        f.add(new PixelProfile("kodiak",    "Pixel 11 Pro XL",   "google", "kodiak",    "kodiak",
                "google/kodiak/kodiak:17/CP4A.261205.008.B2/16937301:user/release-keys",
                "CP4A.261205.008.B2", "2026-12-05", 0L, null, false));
        f.add(new PixelProfile("mustang",   "Pixel 10 Pro XL",   "google", "mustang",   "mustang",
                "google/mustang/mustang:17/CP4A.261205.008.B3/16940461:user/release-keys",
                "CP4A.261205.008.B3", "2026-12-05", 0L, null, false));
        f.add(new PixelProfile("tangorpro", "Pixel Tablet",      "google", "tangorpro", "tangorpro",
                "google/tangorpro/tangorpro:17/CP4A.261205.008.B2/16937301:user/release-keys",
                "CP4A.261205.008.B2", "2026-12-05", 0L, null, false));
        f.add(new PixelProfile("bluejay",   "Pixel 6a",          "google", "bluejay",   "bluejay_beta",
                "google/bluejay_beta/bluejay:CANARY/ZP11.261016.008/16754936:user/release-keys",
                "ZP11.261016.008", "2026-11-05", 0L, null, true));
        FALLBACK_PROFILES = Collections.unmodifiableList(f);
    }

    /**
     * True if both timestamps fall in the same calendar year+month, using the
     * device's default timezone. Used to gate re-fetching to once per month
     * rather than a rolling window, matching canary's actual release cadence.
     */
    private static boolean isSameMonth(long a, long b) {
        java.util.Calendar ca = java.util.Calendar.getInstance();
        ca.setTimeInMillis(a);
        java.util.Calendar cb = java.util.Calendar.getInstance();
        cb.setTimeInMillis(b);
        return ca.get(java.util.Calendar.YEAR) == cb.get(java.util.Calendar.YEAR)
                && ca.get(java.util.Calendar.MONTH) == cb.get(java.util.Calendar.MONTH);
    }

    private PixelDeviceRepository() {}

    /**
     * Returns cached profiles if fresh, otherwise fetches from network.
     * Must be called from a background thread.
     * Falls back to hardcoded profiles if network fails and cache is empty.
     */
    public static List<PixelProfile> getProfiles(Context context, boolean forceRefresh) {
        synchronized (sFetchLock) {
            List<PixelProfile> cached = readCache(context);
            long fetchedAt = cached.isEmpty() ? 0L : cached.get(0).fetchedAt;
            // Canary profiles turn over roughly once a month; re-fetching within the
            // same calendar month just re-downloads the same builds. Only treat the
            // cache as stale once the wall-clock month has actually rolled over.
            long now = System.currentTimeMillis();
            long partialAt = Settings.Secure.getLong(
                    context.getContentResolver(), CANARY_PARTIAL_KEY, 0L);
            // A list from a cut crawl is retried after PARTIAL_RETRY_MS instead of
            // being kept for the rest of the month.
            boolean stale = cached.isEmpty() || !isSameMonth(fetchedAt, now)
                    || (partialAt > 0 && now - partialAt > PARTIAL_RETRY_MS);

            if (!forceRefresh && !stale) return cached;

            List<PixelProfile> fresh = Collections.emptyList();
            try {
                fresh = fetchFromNetwork();
            } catch (Exception e) {
                Log.w(TAG, "Network fetch failed: " + e.getMessage());
            }

            if (!fresh.isEmpty()) {
                boolean cut = sCanaryCrawlCut;
                if (cut) {
                    // Keep what the cut crawl didn't reach from the last list (or the
                    // built-in profiles) rather than dropping those devices.
                    fresh = withMissing(fresh, cached.isEmpty() ? FALLBACK_PROFILES : cached);
                }
                writeCache(context, fresh);
                Settings.Secure.putLong(
                        context.getContentResolver(), CANARY_PARTIAL_KEY, cut ? now : 0L);
                return fresh;
            } else {
                return cached.isEmpty() ? FALLBACK_PROFILES : cached;
            }
        }
    }

    /** [fresh] plus the profiles of [older] for codenames [fresh] lacks. */
    private static List<PixelProfile> withMissing(List<PixelProfile> fresh,
            List<PixelProfile> older) {
        Set<String> have = new HashSet<>();
        for (PixelProfile p : fresh) have.add(p.codename);
        List<PixelProfile> merged = new ArrayList<>(fresh);
        for (PixelProfile p : older) {
            if (have.add(p.codename)) merged.add(p);
        }
        return merged;
    }

    public static List<PixelProfile> getProfiles(Context context) {
        return getProfiles(context, false);
    }

    /**
     * Same caching/refresh contract as getProfiles(), but returns stable-only
     * profiles for every device Google currently lists on the public
     * factory-images page. PixelPropsSettings uses this instead of
     * getProfiles() — spoofing device props as a canary/beta build is more
     * likely to look anomalous than spoofing a real shipped build, so props
     * spoofing should only ever offer stable fingerprints. PlayIntegrityFix
     * keeps using getProfiles() (canary-first, stable-fallback per device).
     */
    public static List<PixelProfile> getStableProfiles(Context context, boolean forceRefresh) {
        synchronized (sStableFetchLock) {
            List<PixelProfile> cached = readCache(context, STABLE_CACHE_KEY);
            long fetchedAt = cached.isEmpty() ? 0L : cached.get(0).fetchedAt;
            boolean stale = cached.isEmpty() || !isSameMonth(fetchedAt, System.currentTimeMillis());

            if (!forceRefresh && !stale) return cached;

            List<PixelProfile> fresh = Collections.emptyList();
            try {
                fresh = fetchAllStableProfilesFromNetwork();
            } catch (Exception e) {
                Log.w(TAG, "Stable network fetch failed: " + e.getMessage());
            }

            if (!fresh.isEmpty()) {
                writeCache(context, fresh, STABLE_CACHE_KEY);
                return fresh;
            } else {
                return cached.isEmpty() ? FALLBACK_PROFILES : cached;
            }
        }
    }

    public static List<PixelProfile> getStableProfiles(Context context) {
        return getStableProfiles(context, false);
    }

    /**
     * Beta channel: every device with a developer beta OTA in the newest Android
     * version that has any, merged with the version before it, so a device
     * dropped from the current cycle (and from Canary) is still offered with its
     * last beta. Fingerprint and patch level come from each OTA's metadata.
     * Cached for BETA_CACHE_MAX_AGE_MS. Must be called from a background thread.
     * Empty when the network fails and nothing is cached; there is no hardcoded
     * beta fallback.
     */
    public static List<PixelProfile> getBetaProfiles(Context context, boolean forceRefresh) {
        synchronized (sBetaFetchLock) {
            List<PixelProfile> cached = readCache(context, BETA_CACHE_KEY);
            long fetchedAt = cached.isEmpty() ? 0L : cached.get(0).fetchedAt;
            boolean stale = cached.isEmpty()
                    || System.currentTimeMillis() - fetchedAt > BETA_CACHE_MAX_AGE_MS;

            if (!forceRefresh && !stale) return cached;

            List<PixelProfile> fresh = Collections.emptyList();
            try {
                fresh = fetchBetaFromNetwork();
            } catch (Exception e) {
                Log.w(TAG, "Beta network fetch failed: " + e.getMessage());
            }

            if (!fresh.isEmpty()) {
                writeCache(context, fresh, BETA_CACHE_KEY);
                return fresh;
            }
            return cached;
        }
    }

    /** Profiles offered by [channel]: {@link #CHANNEL_BETA} or, otherwise, Canary. */
    public static List<PixelProfile> getProfilesForChannel(Context context, String channel,
            boolean forceRefresh) {
        return CHANNEL_BETA.equals(channel)
                ? getBetaProfiles(context, forceRefresh)
                : getProfiles(context, forceRefresh);
    }

    /** The channel a PIF config was fetched from; Canary when it names none. */
    public static String getConfigChannel(JSONObject config) {
        return config != null && CHANNEL_BETA.equals(config.optString(CONFIG_CHANNEL_KEY))
                ? CHANNEL_BETA : CHANNEL_CANARY;
    }

    /**
     * Writes what [profile] says about its origin into [config]: the channel it
     * belongs to, its Android version/QPR, and for a canary build the month and
     * release date its expiry is tracked from. Metadata from a previous profile
     * is dropped first. A Canary channel stable fallback stays on the Canary
     * channel but carries no expiry.
     */
    public static void putProfileMetadata(JSONObject config, PixelProfile profile)
            throws org.json.JSONException {
        for (String key : new String[] {CONFIG_CHANNEL_KEY, CONFIG_ANDROID_VERSION_KEY,
                CONFIG_QPR_KEY, "_canary_month", "_canary_release_date"}) {
            config.remove(key);
        }
        config.put(CONFIG_CHANNEL_KEY,
                SOURCE_BETA.equals(profile.source) ? CHANNEL_BETA : CHANNEL_CANARY);
        if (profile.androidVersion > 0) {
            config.put(CONFIG_ANDROID_VERSION_KEY, profile.androidVersion);
            config.put(CONFIG_QPR_KEY, profile.qpr);
        }
        if (profile.isCanary) {
            String month = profile.getCanaryMonth();
            if (month != null && month.length() == 7) config.put("_canary_month", month);
            if (profile.releaseDate != null) {
                config.put("_canary_release_date", profile.releaseDate);
            }
        }
    }

    /**
     * Cheap, offline half of the auto-refresh: whether [config] is due for a
     * {@link #findRefreshProfile} check. Never for a manually imported or edited
     * config. A Canary print is due once it is within REFETCH_WINDOW_DAYS of
     * expiring (or its expiry is unknown); a Beta print is always due, callers
     * rate-limit it with their own cooldown.
     */
    public static boolean isRefreshDue(JSONObject config) {
        if (config.optBoolean("manually_imported", false)) return false;
        if (CHANNEL_BETA.equals(getConfigChannel(config))) return true;
        String canaryMonth = config.optString("_canary_month", "");
        if (canaryMonth.isEmpty()) return true;
        String releaseDate = config.has("_canary_release_date")
                ? config.optString("_canary_release_date") : null;
        Long daysLeft = getDaysUntilExpiry(canaryMonth, releaseDate);
        return daysLeft == null || daysLeft <= REFETCH_WINDOW_DAYS;
    }

    /**
     * Network half of the auto-refresh: the profile [config] should be refreshed
     * to on its own channel, or null when there is none. Canary moves to the
     * default PIF device, or to Beta when Canary has no live canary build for
     * it (see {@link #findBetaFallback}); Beta stays on the configured DEVICE
     * and keeps the config as is when that device has no beta left. The caller
     * compares the fingerprint to see whether anything changed. Must run off the
     * main thread.
     */
    public static PixelProfile findRefreshProfile(Context context, JSONObject config) {
        PixelProfile matched;
        if (CHANNEL_BETA.equals(getConfigChannel(config))) {
            String device = config.optString("DEVICE", "");
            if (device.isEmpty()) return null;
            matched = null;
            for (PixelProfile p : getBetaProfiles(context, false)) {
                if (device.equals(p.device)) {
                    matched = p;
                    break;
                }
            }
        } else {
            // Straight from the fetched list: getProfileByCodename() would swap a
            // missing default for kodiak, which hides that Canary has nothing.
            matched = defaultPifProfile(context, getProfiles(context, true));
            if (!isLiveCanary(matched)) {
                PixelProfile beta = findBetaFallback(context);
                if (beta != null) matched = beta;
            }
        }
        return matched != null && isValidFingerprint(matched.fingerprint) ? matched : null;
    }

    /**
     * Whether [profile] is an older build of the device and channel [config] already
     * spoofs, going by the dates in the build IDs. A pulled OTA or an outdated listing
     * can offer one, and the auto-refresh must not go back to it.
     */
    public static boolean isDowngrade(JSONObject config, PixelProfile profile) {
        // A stable build only stands in for a missing canary, anything may replace it.
        if (!getConfigChannel(config).equals(profile.source)
                || (profile.isCanary && config.optString("_canary_month").isEmpty())) {
            return false;
        }
        final String[] current = config.optString("FINGERPRINT", "").split("[/:]");
        if (current.length < 5 || !current[2].equals(profile.device)) return false;
        final String currentDate = securityPatchFromBuildId(current[4]);
        final String newDate = securityPatchFromBuildId(profile.buildId);
        return currentDate != null && newDate != null && newDate.compareTo(currentDate) < 0;
    }

    /** Whether [p] is a canary build that is usable and not past its expiry. */
    private static boolean isLiveCanary(PixelProfile p) {
        if (p == null || !p.isCanary || !isValidFingerprint(p.fingerprint)) return false;
        Long daysLeft = getDaysUntilExpiry(p.getCanaryMonth(), p.releaseDate);
        return daysLeft == null || daysLeft >= 0;
    }

    /**
     * Beta profile the Canary channel falls back to when it has no live canary
     * build: the default PIF device on Beta, per {@link #profileOrder}. Saving
     * it moves the config to the Beta channel, so later refreshes follow that
     * device's betas. Null when Beta has no phone.
     */
    private static PixelProfile findBetaFallback(Context context) {
        return defaultPifProfile(context, getBetaProfiles(context, false));
    }

    /** This build's device codename, unaffected by props spoofing. */
    public static String getOwnDevice() {
        return SystemProperties.get(OWN_DEVICE_PROP, "");
    }

    /**
     * Validates that a fingerprint string matches the expected Android format:
     * brand/product/device:VERSION/ID/INCREMENTAL:TYPE/KEYS
     */
    public static boolean isValidFingerprint(String fp) {
        if (fp == null) return false;
        return fp.matches("^[^/]+/[^/]+/[^:]+:[^/]+/[^/]+/[^:]+:[^/]+/[^:]+$");
    }

    /**
     * Returns days elapsed since a YYYY-MM-DD security patch date, or null if
     * unparseable.
     */
    public static Long getPatchAgeDays(String patch) {
        try {
            java.text.SimpleDateFormat sdf =
                    new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US);
            java.util.Date d = sdf.parse(patch);
            if (d == null) return null;
            return (System.currentTimeMillis() - d.getTime()) / (1000L * 60 * 60 * 24);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Returns days remaining until a canary profile's estimated expiry (~6 weeks
     * from its release date, falling back to the 1st of its canary month), or
     * null if unparseable. Negative once expired.
     */
    public static Long getDaysUntilExpiry(String canaryMonth, String releaseDate) {
        try {
            java.text.SimpleDateFormat sdf =
                    new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US);
            String base = (releaseDate != null && !releaseDate.isEmpty())
                    ? releaseDate : canaryMonth + "-01";
            java.util.Date parsed = sdf.parse(base);
            if (parsed == null) return null;
            long expiry = parsed.getTime() + 42L * 24 * 60 * 60 * 1000;
            return (expiry - System.currentTimeMillis()) / (1000L * 60 * 60 * 24);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Returns a single profile by codename from cache.
     * Falls back to kodiak (mobile) or tangorpro (tablet) if not found.
     * Safe to call from any thread.
     */
    public static PixelProfile getProfileByCodename(Context context, String codename,
            boolean isTablet) {
        try {
            List<PixelProfile> cached = sMemoryCache;
            if (cached == null) {
                cached = readCache(context);
                sMemoryCache = cached;
            }
            String defaultCodename = isTablet ? "tangorpro" : "kodiak";
            PixelProfile result = findByCodename(cached, codename);
            if (result == null) result = findByCodename(cached, defaultCodename);
            if (result == null) result = findByCodename(FALLBACK_PROFILES, codename);
            if (result == null) result = findByCodename(FALLBACK_PROFILES, defaultCodename);
            return result;
        } catch (Exception e) {
            Log.w(TAG, "getProfileByCodename failed, using fallback: " + e.getMessage());
            return findByCodename(FALLBACK_PROFILES, isTablet ? "tangorpro" : "kodiak");
        }
    }

    private static PixelProfile findByCodename(List<PixelProfile> list, String codename) {
        for (PixelProfile p : list) {
            if (p.codename.equals(codename)) return p;
        }
        return null;
    }

    public static List<PixelProfile> readCache(Context context) {
        return readCache(context, CACHE_KEY);
    }

    public static List<PixelProfile> readCache(Context context, String key) {
        try {
            String json = Settings.Secure.getString(context.getContentResolver(), key);
            if (json == null || json.isEmpty()) return Collections.emptyList();
            JSONArray arr = new JSONArray(json);
            List<PixelProfile> result = new ArrayList<>();
            if (arr.length() == 0) return Collections.emptyList();
            if (arr.getJSONObject(0).optInt("cacheVersion", 1) != CACHE_VERSION)
                return Collections.emptyList();
            for (int i = 0; i < arr.length(); i++) {
                try {
                    JSONObject o = arr.getJSONObject(i);
                    result.add(new PixelProfile(
                            o.getString("codename"),
                            o.getString("model"),
                            o.getString("brand"),
                            o.getString("device"),
                            o.getString("product"),
                            o.getString("fingerprint"),
                            o.getString("buildId"),
                            o.getString("securityPatch"),
                            o.getLong("fetchedAt"),
                            o.optString("releaseDate", null),
                            readSource(o),
                            o.optInt("androidVersion", 0),
                            o.optInt("qpr", 0)
                    ));
                } catch (Exception ignored) {}
            }
            return result;
        } catch (Exception e) {
            Log.w(TAG, "Cache read failed: " + e.getMessage());
            return Collections.emptyList();
        }
    }

    /** "source", or for caches written before it existed, the old "isCanary" flag. */
    private static String readSource(JSONObject o) {
        String source = o.optString("source", "");
        if (!source.isEmpty()) return source;
        // Legacy cache entries were canary-only.
        return o.optBoolean("isCanary", true) ? SOURCE_CANARY : SOURCE_STABLE;
    }

    public static void writeCache(Context context, List<PixelProfile> profiles) {
        sMemoryCache = profiles;
        writeCache(context, profiles, CACHE_KEY);
    }

    public static void writeCache(Context context, List<PixelProfile> profiles, String key) {
        try {
            JSONArray arr = new JSONArray();
            for (PixelProfile p : profiles) {
                JSONObject o = new JSONObject();
                o.put("cacheVersion",  CACHE_VERSION);
                o.put("codename",      p.codename);
                o.put("model",         p.model);
                o.put("brand",         p.brand);
                o.put("device",        p.device);
                o.put("product",       p.product);
                o.put("fingerprint",   p.fingerprint);
                o.put("buildId",       p.buildId);
                o.put("securityPatch", p.securityPatch);
                o.put("fetchedAt",     p.fetchedAt);
                if (p.releaseDate != null) o.put("releaseDate", p.releaseDate);
                o.put("source", p.source);
                if (p.androidVersion > 0) {
                    o.put("androidVersion", p.androidVersion);
                    o.put("qpr", p.qpr);
                }
                arr.put(o);
            }
            String json = arr.toString();
            if (json.length() > 7500) {
                Log.w(TAG, "Cache JSON too large (" + json.length() + " chars), trimming to newest entries");
                // Drop oldest entries (tail of list) until it fits
                while (arr.length() > 1) {
                    arr.remove(arr.length() - 1);
                    json = arr.toString();
                    if (json.length() <= 7500) break;
                }
            }
            Settings.Secure.putString(context.getContentResolver(), key, json);
        } catch (Exception e) {
            Log.w(TAG, "Cache write failed: " + e.getMessage());
        }
    }

    private static List<PixelProfile> fetchFromNetwork() throws Exception {
        sCanaryCrawlCut = false;

        // Step 1: find all known Android versions
        List<Integer> knownVersions = fetchKnownVersions();

        if (knownVersions.isEmpty()) return Collections.emptyList();

        // Also try maxVersion+1 in case a new release isn't linked yet
        List<Integer> versions = new ArrayList<>();
        versions.add(knownVersions.get(0) + 1);
        versions.addAll(knownVersions);

        for (int version : versions) {
            try {
                // Steps 2-3: device rows of the newest release with download pages,
                // plus the release before it. A device a new release leaves out (the
                // Pixel 6a on Android 18) keeps getting canary builds, and the default
                // PIF device must not vanish from Canary the day a new beta lands.
                Map<String, String[]> rows = new java.util.LinkedHashMap<>();
                if (!collectDeviceRows(version, rows)) continue;
                collectDeviceRows(version - 1, rows);
                List<String> deviceCodenames = crawlOrder(rows.keySet());

                // Step 4: get Flash Tool API key (same method as PIF canary fetch)
                String flashHtml = readUrl("https://flash.android.com");
                String apiKey = extractFlashApiKey(flashHtml);
                if (apiKey == null) continue;

                // Step 5: for each device, hit the Flash Tool API and extract canary fingerprint
                long now = System.currentTimeMillis();
                List<PixelProfile> profiles = new ArrayList<>();
                String[] imagesHtmlHolder = new String[1]; // lazily fetched, only if needed
                boolean[] imagesFetchFailed = new boolean[1]; // sticky — don't retry a failed fetch per run

                for (String device : deviceCodenames) {
                    String product = device + "_beta";
                    try {
                        URLConnection conn = new URL(
                                "https://content-flashstation-pa.googleapis.com/v1/builds"
                                + "?product=" + product + "&key=" + apiKey)
                                .openConnection();
                        conn.setRequestProperty("Referer", "https://flash.android.com");
                        conn.setRequestProperty("X-Goog-Api-Key", apiKey);
                        conn.setConnectTimeout(15000);
                        conn.setReadTimeout(15000);
                        String buildsJson = new String(
                                conn.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                        if (!buildsJson.trim().startsWith("{")) {
                            // An HTML bot-wall instead of JSON: every remaining device
                            // would hit the same wall, so keep what we have.
                            Log.w(TAG, "flashstation rate-limited at " + product
                                    + ", stopping crawl");
                            sCanaryCrawlCut = true;
                            break;
                        }

                        org.json.JSONObject root = new org.json.JSONObject(buildsJson);
                        org.json.JSONArray buildsArray = root.optJSONArray("flashstationBuild");
                        if (buildsArray == null) continue;

                        String id = null;
                        String incremental = null;
                        String canaryId = null;
                        String factoryImageUrl = null;
                        long bestBuildId = -1;

                        // Take the canary with the highest numeric buildId rather than
                        // relying on the order the API returns them in.
                        for (int i = 0; i < buildsArray.length(); i++) {
                            org.json.JSONObject b = buildsArray.optJSONObject(i);
                            if (b == null) continue;
                            org.json.JSONObject meta = b.optJSONObject("previewMetadata");
                            if (meta == null || !meta.optBoolean("canary")) continue;
                            String rc = b.optString("releaseCandidateName");
                            String bid = b.optString("buildId");
                            if (rc.isEmpty() || bid.isEmpty()) continue;
                            long rank;
                            try {
                                rank = Long.parseLong(bid);
                            } catch (NumberFormatException e) {
                                rank = 0;
                            }
                            if (rank <= bestBuildId) continue;
                            bestBuildId = rank;
                            id = rc;
                            incremental = bid;
                            String mid = meta.optString("id");
                            canaryId = mid.contains("canary-") ? mid : null;
                            String fiUrl = b.optString("factoryImageDownloadUrl");
                            if (fiUrl.isEmpty()) fiUrl = meta.optString("factoryImageDownloadUrl");
                            factoryImageUrl = fiUrl.isEmpty() ? null : fiUrl;
                        }
                        if (id == null || incremental == null) {
                            // No canary/beta build published for this device yet
                            // (e.g. a newly announced generation) — fall back to
                            // its newest published stable build instead of
                            // dropping it from the list entirely.
                            if (imagesFetchFailed[0]) continue;
                            try {
                                if (imagesHtmlHolder[0] == null) {
                                    imagesHtmlHolder[0] = readUrl(FACTORY_IMAGES_URL);
                                }
                                String scrapedName = scrapeHeadingName(device, imagesHtmlHolder[0]);
                                PixelProfile stable = fetchStableProfile(
                                        device, imagesHtmlHolder[0], now, scrapedName);
                                if (stable != null) {
                                    profiles.add(stable);
                                } else {
                                    Log.w(TAG, "No canary or stable build found for " + device);
                                }
                            } catch (Exception e) {
                                Log.w(TAG, "Stable fallback failed for " + device + ": " + e.getMessage());
                                imagesFetchFailed[0] = true;
                            }
                            continue;
                        }

                        // Derive security patch from canary ID month (e.g. "canary-202605")
                        String securityPatch = patchFromBuildId(id);
                        if (canaryId != null) {
                            java.util.regex.Matcher cm = java.util.regex.Pattern.compile(
                                    "canary-(\\d{4})(\\d{2})")
                                    .matcher(canaryId);
                            if (cm.find()) {
                                securityPatch = cm.group(1) + "-" + cm.group(2) + "-05";
                            }
                        }

                        // Precise release date from the factory image itself — this is what
                        // lets expiry tracking be maximally accurate rather than assuming the
                        // 1st of the canary month.
                        String releaseDate = fetchLastModifiedDate(factoryImageUrl);

                        String fingerprint = "google/" + product + "/" + device
                                + ":CANARY/" + id + "/" + incremental + ":user/release-keys";
                        String[] row = rows.get(device);
                        String model = row[0] != null ? row[0] : DEVICE_MODEL_MAP.getOrDefault(
                                device, "Unknown Pixel (" + device + ")");

                        profiles.add(new PixelProfile(
                                device, model, "google", device, product,
                                fingerprint, id, securityPatch, now, releaseDate,
                                SOURCE_CANARY, Integer.parseInt(row[1]),
                                Integer.parseInt(row[2])));
                    } catch (Exception e) {
                        Log.w(TAG, "Failed to fetch canary build for " + device + ": " + e.getMessage());
                        sCanaryCrawlCut = true;
                    }
                }

                if (!profiles.isEmpty()) return profiles;
            } catch (Exception e) {
                // try next version
            }
        }
        return Collections.emptyList();
    }

    /**
     * Adds the device rows of [version]'s newest QPR download pages to [rows]
     * (codename -> {model or null, version, qpr}), keeping rows already there.
     * The OTA and factory image pages are unioned, OTA first so its naming wins:
     * Google doesn't always publish a device to both at the same time. No
     * known-codename filter, so a new device is picked up as soon as it's
     * listed. Returns whether this version had any rows.
     */
    private static boolean collectDeviceRows(int version, Map<String, String[]> rows) {
        String latestHtml;
        try {
            latestHtml = readUrl(GOOGLE_URL + "/about/versions/" + version);
        } catch (Exception e) {
            return false;
        }

        // Factory image (".../download") and OTA (".../download-ota") pages, for
        // either a QPR or the base release. Early in a cycle only the base
        // release has pages.
        java.util.regex.Matcher pm = java.util.regex.Pattern.compile(
                "href=\"(/about/versions/" + version
                + "(?:/qpr(\\d+))?/download(-ota)?)\"").matcher(latestHtml);
        int bestQpr = -1;
        List<String[]> pages = new ArrayList<>();
        while (pm.find()) {
            int qprNum = pm.group(2) == null ? 0 : Integer.parseInt(pm.group(2));
            pages.add(new String[] { pm.group(1), String.valueOf(qprNum) });
            if (qprNum > bestQpr) bestQpr = qprNum;
        }
        if (pages.isEmpty()) return false;

        List<String> paths = new ArrayList<>();
        for (String[] page : pages) {
            if (Integer.parseInt(page[1]) != bestQpr || paths.contains(page[0])) continue;
            if (page[0].endsWith("-ota")) paths.add(0, page[0]);
            else paths.add(page[0]);
        }

        boolean found = false;
        for (String path : paths) {
            String sourceHtml;
            try {
                sourceHtml = readUrl(GOOGLE_URL + path);
            } catch (Exception e) {
                continue; // page missing/unreachable — use whichever one is left
            }
            java.util.regex.Matcher rm = DEVICE_ROW_PATTERN.matcher(sourceHtml);
            while (rm.find()) {
                found = true;
                String device = rm.group(1).trim();
                String modelName = rm.group(2).trim();
                String[] row = rows.get(device);
                if (row == null) {
                    rows.put(device, new String[] {
                            modelName.isEmpty() ? null : modelName,
                            String.valueOf(version), String.valueOf(bestQpr) });
                } else if (row[0] == null && !modelName.isEmpty()) {
                    row[0] = modelName;
                }
            }
        }
        return found;
    }

    /**
     * [devices] in crawl order: codenames PICKER_ORDER doesn't know yet (a
     * just-announced Pixel), then newest generation first. Pages list the oldest
     * devices first, so a crawl cut short by the flashstation bot wall used to
     * lose exactly the newest series.
     */
    private static List<String> crawlOrder(java.util.Collection<String> devices) {
        List<String> order = new ArrayList<>(devices);
        Collections.sort(order, (a, b) -> Integer.compare(rank(a), rank(b)));
        return order;
    }

    private static int rank(String codename) {
        return PICKER_ORDER.indexOf(codename); // -1 sorts unknown codenames first
    }

    private static final java.util.regex.Pattern BETA_OTA_LINK_PATTERN =
            java.util.regex.Pattern.compile(
                    "href=\"(https://dl\\.google\\.com/[^\"]*ota/([^/\"]+)_beta[^\"]*?)\"");
    private static final java.util.regex.Pattern DEVICE_ROW_PATTERN =
            java.util.regex.Pattern.compile(
                    "<tr id=\"([^\"]+)\">\\s*<td[^>]*>([^<]+)</td>",
                    java.util.regex.Pattern.DOTALL);

    /** Beta OTA link for one device, as found on a download-ota page. */
    private static final class BetaOta {
        final String url;
        final String model;
        final int version;
        final int qpr;

        BetaOta(String url, String model, int version, int qpr) {
            this.url = url;
            this.model = model;
            this.version = version;
            this.qpr = qpr;
        }
    }

    /**
     * Collects the newest beta OTA of every device from developer.android.com's
     * download-ota pages: newest QPR first within a version, the newest version
     * with any betas plus the one before it. Then reads each OTA's metadata for
     * its fingerprint and patch level.
     */
    private static List<PixelProfile> fetchBetaFromNetwork() throws Exception {
        List<Integer> knownVersions = fetchKnownVersions();
        if (knownVersions.isEmpty()) return Collections.emptyList();

        List<Integer> versions = new ArrayList<>();
        versions.add(knownVersions.get(0) + 1);
        versions.addAll(knownVersions);

        // device -> its beta OTAs, newest first, devices in page order.
        Map<String, List<BetaOta>> otas = new java.util.LinkedHashMap<>();
        int firstHit = -1;
        for (int version : versions) {
            if (firstHit > 0 && version < firstHit - 1) break;

            // QPR pages aren't always linked from the version page (a new QPR beta
            // can go up before the link does, or be linked only by its factory image
            // page), so probe QPR1..MAX_BETA_QPR as well as what is linked.
            Set<Integer> qprs = new HashSet<>();
            qprs.add(0);
            for (int q = 1; q <= MAX_BETA_QPR; q++) qprs.add(q);
            try {
                java.util.regex.Matcher qm = java.util.regex.Pattern.compile(
                        "href=\"/about/versions/" + version + "/qpr(\\d+)/download")
                        .matcher(readUrl(GOOGLE_URL + "/about/versions/" + version));
                while (qm.find()) qprs.add(Integer.parseInt(qm.group(1)));
            } catch (Exception e) {
                // No version page: the base release and probed QPRs are still tried.
            }
            List<Integer> qprOrder = new ArrayList<>(qprs);
            Collections.sort(qprOrder, Collections.reverseOrder());

            for (int qpr : qprOrder) {
                String path = qpr > 0 ? version + "/qpr" + qpr : String.valueOf(version);
                String html;
                try {
                    html = readUrl(GOOGLE_URL + "/about/versions/" + path + "/download-ota");
                } catch (Exception e) {
                    continue;
                }

                Map<String, String> names = new HashMap<>();
                java.util.regex.Matcher rm = DEVICE_ROW_PATTERN.matcher(html);
                while (rm.find()) {
                    String name = rm.group(2).trim();
                    if (!name.isEmpty()) names.putIfAbsent(rm.group(1).trim(), name);
                }

                boolean found = false;
                int links = 0;
                java.util.regex.Matcher om = BETA_OTA_LINK_PATTERN.matcher(html);
                while (om.find()) {
                    found = true;
                    links++;
                    String device = om.group(2);
                    String model = names.getOrDefault(device,
                            DEVICE_MODEL_MAP.getOrDefault(device, "Unknown Pixel (" + device + ")"));
                    List<BetaOta> list = otas.get(device);
                    if (list == null) {
                        list = new ArrayList<>();
                        otas.put(device, list);
                    }
                    if (list.isEmpty() || !list.get(list.size() - 1).url.equals(om.group(1))) {
                        list.add(new BetaOta(om.group(1), model, version, qpr));
                    }
                }
                Log.i(TAG, "Beta: " + links + " OTA links for Android " + version
                        + (qpr > 0 ? " QPR" + qpr : ""));
                if (found && firstHit < 0) firstHit = version;
            }
        }

        long now = System.currentTimeMillis();
        List<PixelProfile> profiles = new ArrayList<>();
        for (Map.Entry<String, List<BetaOta>> e : otas.entrySet()) {
            String device = e.getKey();
            // The newest OTA whose metadata reads; an unreadable one (still
            // uploading, a changed zip layout) no longer drops the device when an
            // older beta of it is listed.
            List<BetaOta> list = e.getValue();
            for (BetaOta ota : list) {
                PixelProfile profile = readBetaProfile(device, ota, now);
                if (profile != null) {
                    if (ota != list.get(0)) {
                        BetaOta newest = list.get(0);
                        Log.w(TAG, "Using an older beta for " + device + " (Android "
                                + ota.version + (ota.qpr > 0 ? " QPR" + ota.qpr : "")
                                + "), Android " + newest.version
                                + (newest.qpr > 0 ? " QPR" + newest.qpr : "")
                                + " couldn't be read");
                    }
                    profiles.add(profile);
                    break;
                }
            }
        }
        return profiles;
    }

    /** Beta profile from [ota]'s metadata, or null when it can't be read. */
    private static PixelProfile readBetaProfile(String device, BetaOta ota, long now) {
        try {
            String metadata = readOtaMetadata(ota.url);
            String fingerprint = metadataValue(metadata, "post-build");
            String securityPatch = metadataValue(metadata, "post-security-patch-level");
            if (securityPatch == null) {
                securityPatch = metadataValue(metadata, "security-patch-level");
            }
            if (fingerprint == null || securityPatch == null
                    || !isValidFingerprint(fingerprint)) {
                Log.w(TAG, "No usable OTA metadata for " + device + " beta (Android "
                        + ota.version + (ota.qpr > 0 ? " QPR" + ota.qpr : "") + ")");
                return null;
            }
            String[] parts = fingerprint.split("/");
            String buildId = parts.length > 3 ? parts[3] : "";
            return new PixelProfile(
                    device, ota.model, "google", device, device + "_beta",
                    fingerprint, buildId, securityPatch, now, null,
                    SOURCE_BETA, ota.version, ota.qpr);
        } catch (Exception ex) {
            Log.w(TAG, "Failed to read beta OTA for " + device + ": " + ex.getMessage());
            return null;
        }
    }

    /** Value of "[key]=..." in an OTA metadata file, or null. */
    private static String metadataValue(String metadata, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "(?m)^" + java.util.regex.Pattern.quote(key) + "=(.*)$").matcher(metadata);
        if (!m.find()) return null;
        String value = m.group(1).trim();
        return value.isEmpty() ? null : value;
    }

    /** Android versions linked from developer.android.com/about/versions, newest first. */
    private static List<Integer> fetchKnownVersions() throws Exception {
        String versionsHtml = readUrl(GOOGLE_URL + "/about/versions");
        List<Integer> knownVersions = new ArrayList<>();
        java.util.regex.Matcher vm = java.util.regex.Pattern.compile(
                "https://developer\\.android\\.com/about/versions/(\\d+)")
                .matcher(versionsHtml);
        Set<Integer> seen = new HashSet<>();
        while (vm.find()) {
            int v = Integer.parseInt(vm.group(1));
            if (seen.add(v)) knownVersions.add(v);
        }
        Collections.sort(knownVersions, Collections.reverseOrder());
        return knownVersions;
    }

    private static final java.util.regex.Pattern FLASH_API_KEY_PATTERN =
            java.util.regex.Pattern.compile("AIza[0-9A-Za-z_-]{35}");
    private static final java.util.regex.Pattern FLASH_CLIENT_CONFIG_PATTERN =
            java.util.regex.Pattern.compile("data-client-config=\"([^\"]*)\"");

    /**
     * The Flash Tool key lives in the page's data-client-config attribute (HTML-escaped
     * JSON). Look there first so another Google key on the page is never picked up,
     * and only fall back to scanning the whole page.
     */
    private static String extractFlashApiKey(String html) {
        java.util.regex.Matcher cm = FLASH_CLIENT_CONFIG_PATTERN.matcher(html);
        if (cm.find()) {
            java.util.regex.Matcher km = FLASH_API_KEY_PATTERN.matcher(cm.group(1));
            if (km.find()) return km.group();
        }
        java.util.regex.Matcher km = FLASH_API_KEY_PATTERN.matcher(html);
        return km.find() ? km.group() : null;
    }

    /**
     * Scrapes the public factory-images page for every device section it
     * lists, returning each device's newest published stable build. This
     * feeds PixelPropsSettings (which only ever spoofs a stable, shipped
     * build — never a canary/beta one) and doubles as auto-discovery for
     * newly announced codenames: a device shows up here, with a real
     * fingerprint and a name pulled straight from its page heading, the
     * moment Google publishes a stable factory image for it — no
     * DEVICE_MODEL_MAP edit required to pick it up.
     *
     * NOTE: the "<h2 id=...>" heading pattern below is a best-effort match
     * against the current page structure, same as the rest of the scraping
     * in this file — if Google reformats the page, this (and
     * fetchStableProfile below) is the first place to check.
     */
    private static List<PixelProfile> fetchAllStableProfilesFromNetwork() throws Exception {
        String imagesHtml = readUrl(FACTORY_IMAGES_URL);
        long now = System.currentTimeMillis();
        List<PixelProfile> profiles = new ArrayList<>();

        java.util.regex.Matcher headingMatcher = java.util.regex.Pattern.compile(
                "<h2 id=\"([a-z0-9]+)\"[^>]*>(.*?)</h2>",
                java.util.regex.Pattern.DOTALL).matcher(imagesHtml);

        List<String> codenames = new ArrayList<>();
        Map<String, String> scrapedNames = new HashMap<>();
        while (headingMatcher.find()) {
            String codename = headingMatcher.group(1);
            String headingText = headingMatcher.group(2).replaceAll("<[^>]+>", "").trim();
            // Strip a trailing "(codename)" so what's left is just the model
            // name, e.g. "Pixel 6a (bluejay)" -> "Pixel 6a".
            String name = headingText.replaceFirst(
                    "^[\"\u201c]?" + java.util.regex.Pattern.quote(codename) + "[\"\u201d]?\\s+for\\s+", "").trim();
            codenames.add(codename);
            if (!name.isEmpty()) scrapedNames.put(codename, name);
        }

        for (String device : codenames) {
            try {
                PixelProfile stable = fetchStableProfile(
                        device, imagesHtml, now, scrapedNames.get(device));
                if (stable == null) continue;
                profiles.add(stable);
            } catch (Exception e) {
                Log.w(TAG, "Stable scrape failed for " + device + ": " + e.getMessage());
            }
        }
        return profiles;
    }

    /**
     * Scrapes just the display name for a single device's "<h2 id=...>"
     * heading on the factory-images page, without walking the whole page.
     * Used by the inline per-device fallback in fetchFromNetwork() so it
     * gets the same real scraped name as fetchAllStableProfilesFromNetwork()
     * instead of falling back to the (possibly stale/missing) static
     * DEVICE_MODEL_MAP entry for a brand-new codename.
     */
    private static String scrapeHeadingName(String device, String imagesHtml) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "<h2 id=\"" + java.util.regex.Pattern.quote(device) + "\"[^>]*>(.*?)</h2>",
                java.util.regex.Pattern.DOTALL).matcher(imagesHtml);
        if (!m.find()) return null;
        String headingText = m.group(1).replaceAll("<[^>]+>", "").trim();
        String name = headingText.replaceFirst(
                "^[\"\u201c]?" + java.util.regex.Pattern.quote(device) + "[\"\u201d]?\\s+for\\s+", "").trim();
        return name.isEmpty() ? null : name;
    }

    /**
     * scrapedName, when non-null, is preferred over DEVICE_MODEL_MAP so a
     * device with no static map entry (e.g. a just-announced codename) still
     * gets a real model name instead of "Unknown Pixel (codename)".
     */
    private static PixelProfile fetchStableProfile(
            String device, String imagesHtml, long now, String scrapedName) {
        java.util.regex.Matcher sectionMatcher = java.util.regex.Pattern.compile(
                "<h2 id=\"" + java.util.regex.Pattern.quote(device) + "\"[^>]*>.*?</table>",
                java.util.regex.Pattern.DOTALL).matcher(imagesHtml);
        if (!sectionMatcher.find()) return null;
        String section = sectionMatcher.group(0);

        // Table rows are listed oldest-first, so the LAST match is the newest
        // published build.
        java.util.regex.Matcher rowMatcher = java.util.regex.Pattern.compile(
                "<td>([^<]+)</td>\\s*<td><a href=\"https://flash\\.android\\.com/build/(\\d+)\\?target="
                        + java.util.regex.Pattern.quote(device) + "-user&signed\">Flash</a>",
                java.util.regex.Pattern.DOTALL).matcher(section);
        String versionText = null;
        String flashBuildId = null;
        while (rowMatcher.find()) {
            versionText = rowMatcher.group(1);
            flashBuildId = rowMatcher.group(2);
        }
        if (versionText == null || flashBuildId == null) return null;

        // e.g. "17.0.0 (CD1A.260714.001.A9, Aug 2026)"
        java.util.regex.Matcher fieldMatcher = java.util.regex.Pattern.compile(
                "(\\d+)\\.\\d+\\.\\d+ \\(([^,]+),\\s*(\\w+)\\s+(\\d{4})").matcher(versionText);
        if (!fieldMatcher.find()) return null;
        String majorVersion = fieldMatcher.group(1);
        String buildId = fieldMatcher.group(2).trim();
        String monthName = fieldMatcher.group(3);
        String year = fieldMatcher.group(4);

        String model = (scrapedName != null) ? scrapedName
                : DEVICE_MODEL_MAP.getOrDefault(device, "Unknown Pixel (" + device + ")");
        String securityPatch = year + "-" + monthNumber(monthName) + "-05";
        // Stable images use the bare codename as both device and product; the
        // Flash Tool build id doubles as the fingerprint "incremental" value,
        // matching the convention already used by FALLBACK_PROFILES.
        String fingerprint = "google/" + device + "/" + device + ":" + majorVersion
                + "/" + buildId + "/" + flashBuildId + ":user/release-keys";

        return new PixelProfile(device, model, "google", device, device, fingerprint,
                buildId, securityPatch, now, null, false);
    }

    /**
     * Derives YYYY-MM-05 from the YYMMDD segment of a build id, e.g.
     * "ZP11.260618.005" -> "2026-06-05". Used when the canary metadata carries
     * no month; falls back to a fixed date if the id has no such segment.
     */
    private static String patchFromBuildId(String id) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\\.(\\d{2})(0[1-9]|1[0-2])\\d{2}\\.").matcher(id);
        return m.find() ? "20" + m.group(1) + "-" + m.group(2) + "-05" : "2026-05-05";
    }

    private static String monthNumber(String month) {
        switch (month.substring(0, Math.min(3, month.length())).toLowerCase(java.util.Locale.US)) {
            case "jan": return "01";
            case "feb": return "02";
            case "mar": return "03";
            case "apr": return "04";
            case "may": return "05";
            case "jun": return "06";
            case "jul": return "07";
            case "aug": return "08";
            case "sep": return "09";
            case "oct": return "10";
            case "nov": return "11";
            default:    return "12";
        }
    }

    /**
     * Text of the metadata entry of the OTA zip at [url]. Reads the start of the zip
     * first, which is enough while the entry is the first one and stored. Otherwise
     * it finds the entry through the central directory with range requests, so it
     * doesn't matter where in the zip the entry is or whether it is deflated.
     */
    private static String readOtaMetadata(String url) throws Exception {
        String head = fetchPartialUrl(url, OTA_METADATA_BYTES);
        if (head.contains("post-build=")) return head;
        Log.i(TAG, "OTA metadata isn't at the start of " + url + ", reading its zip index");

        long[] total = new long[1];
        byte[] tail = fetchRange(url, -1, OTA_TAIL_BYTES, total);
        long tailStart = total[0] - tail.length;

        // End of central directory record, searched backwards past any zip comment.
        int eocd = -1;
        for (int i = tail.length - 22; i >= 0; i--) {
            if (le32(tail, i) == 0x06054b50L) {
                eocd = i;
                break;
            }
        }
        if (eocd < 0) throw new java.io.IOException("No zip end record");
        long cdSize = le32(tail, eocd + 12);
        long cdOffset = le32(tail, eocd + 16);
        if (cdOffset == 0xffffffffL || cdSize == 0xffffffffL) {
            // Zip64: the locator sits right before the end record.
            int loc = eocd - 20;
            if (loc < 0 || le32(tail, loc) != 0x07064b50L) {
                throw new java.io.IOException("No zip64 locator");
            }
            long rec64 = le64(tail, loc + 8) - tailStart;
            int rec = rec64 < 0 || rec64 > tail.length ? -1 : (int) rec64;
            if (rec < 0 || rec + 56 > tail.length || le32(tail, rec) != 0x06064b50L) {
                throw new java.io.IOException("zip64 end record out of range");
            }
            cdSize = le64(tail, rec + 40);
            cdOffset = le64(tail, rec + 48);
        }
        if (cdSize <= 0 || cdSize > OTA_MAX_RANGE_BYTES) {
            throw new java.io.IOException("Central directory size " + cdSize);
        }

        byte[] cd;
        int cdPos;
        if (cdOffset >= tailStart && cdOffset + cdSize <= total[0]) {
            cd = tail;
            cdPos = (int) (cdOffset - tailStart);
        } else {
            cd = fetchRange(url, cdOffset, (int) cdSize, null);
            cdPos = 0;
        }
        int cdEnd = (int) Math.min(cd.length, cdPos + cdSize);

        for (int p = cdPos; p + 46 <= cdEnd && le32(cd, p) == 0x02014b50L; ) {
            int method = le16(cd, p + 10);
            long compSize = le32(cd, p + 20);
            long size = le32(cd, p + 24);
            int nameLen = le16(cd, p + 28);
            int extraLen = le16(cd, p + 30);
            int commentLen = le16(cd, p + 32);
            long localOffset = le32(cd, p + 42);
            String name = new String(cd, p + 46, nameLen, StandardCharsets.UTF_8);
            if (OTA_METADATA_ENTRY.equals(name)) {
                // Zip64 extra field: only the 0xffffffff fields are in it, in this order.
                int x = p + 46 + nameLen;
                int xEnd = x + extraLen;
                while (x + 4 <= xEnd) {
                    int id = le16(cd, x);
                    int len = le16(cd, x + 2);
                    if (id == 0x0001) {
                        int q = x + 4;
                        if (size == 0xffffffffL) { size = le64(cd, q); q += 8; }
                        if (compSize == 0xffffffffL) { compSize = le64(cd, q); q += 8; }
                        if (localOffset == 0xffffffffL) localOffset = le64(cd, q);
                        break;
                    }
                    x += 4 + len;
                }
                if (compSize > OTA_MAX_RANGE_BYTES || size > OTA_MAX_RANGE_BYTES) {
                    throw new java.io.IOException("Metadata entry too large");
                }
                // Local header is 30 bytes plus its own name and extra, which can
                // differ from the central directory's.
                byte[] local = fetchRange(url, localOffset, 30 + 1024 + (int) compSize, null);
                if (le32(local, 0) != 0x04034b50L) {
                    throw new java.io.IOException("Bad local header");
                }
                int dataStart = 30 + le16(local, 26) + le16(local, 28);
                if (dataStart + compSize > local.length) {
                    local = fetchRange(url, localOffset, dataStart + (int) compSize, null);
                }
                byte[] data;
                if (method == 0) {
                    data = Arrays.copyOfRange(local, dataStart, dataStart + (int) compSize);
                } else if (method == 8) {
                    java.util.zip.Inflater inflater = new java.util.zip.Inflater(true);
                    try {
                        inflater.setInput(local, dataStart, (int) compSize);
                        data = new byte[(int) size];
                        int n = 0;
                        while (n < data.length && !inflater.finished()) {
                            int r = inflater.inflate(data, n, data.length - n);
                            if (r == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                                break;
                            }
                            n += r;
                        }
                        if (n != data.length) throw new java.io.IOException("Short inflate");
                    } finally {
                        inflater.end();
                    }
                } else {
                    throw new java.io.IOException("Unsupported zip method " + method);
                }
                return new String(data, StandardCharsets.UTF_8);
            }
            p += 46 + nameLen + extraLen + commentLen;
        }
        throw new java.io.IOException("No " + OTA_METADATA_ENTRY + " in zip");
    }

    /**
     * [length] bytes at [start] of [url], or its last [length] bytes when [start] is
     * negative. Puts the file's total size in [total] when given. Fails rather than
     * reading the whole file when the server ignores the range.
     */
    private static byte[] fetchRange(String url, long start, int length, long[] total)
            throws Exception {
        java.net.HttpURLConnection conn =
                (java.net.HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("Range", start < 0
                ? "bytes=-" + length
                : "bytes=" + start + "-" + (start + length - 1));
        try {
            if (conn.getResponseCode() != 206) {
                throw new java.io.IOException("Range not served (" + conn.getResponseCode() + ")");
            }
            if (total != null) {
                String range = conn.getHeaderField("Content-Range");
                int slash = range != null ? range.lastIndexOf('/') : -1;
                if (slash < 0) throw new java.io.IOException("No Content-Range");
                total[0] = Long.parseLong(range.substring(slash + 1).trim());
            }
            try (InputStream input = conn.getInputStream()) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(
                        Math.min(length, OTA_MAX_RANGE_BYTES));
                byte[] buf = new byte[8192];
                int r;
                while (out.size() < length && (r = input.read(buf)) != -1) {
                    out.write(buf, 0, Math.min(r, length - out.size()));
                }
                return out.toByteArray();
            }
        } finally {
            conn.disconnect();
        }
    }

    private static int le16(byte[] b, int i) {
        return (b[i] & 0xff) | (b[i + 1] & 0xff) << 8;
    }

    private static long le32(byte[] b, int i) {
        return (le16(b, i) | (long) le16(b, i + 2) << 16) & 0xffffffffL;
    }

    private static long le64(byte[] b, int i) {
        return le32(b, i) | le32(b, i + 4) << 32;
    }

    private static String fetchPartialUrl(String url, int maxBytes) throws Exception {
        URLConnection conn = new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        InputStream input = conn.getInputStream();
        try {
            byte[] buf = new byte[512];
            StringBuilder sb = new StringBuilder();
            int total = 0;
            while (total < maxBytes) {
                int read = input.read(buf);
                if (read == -1) break;
                sb.append(new String(buf, 0, read, StandardCharsets.ISO_8859_1));
                total += read;
            }
            return sb.toString();
        } finally {
            input.close();
        }
    }

    private static String readUrl(String url) throws Exception {
        URLConnection conn = new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        InputStream input = conn.getInputStream();
        try {
            byte[] bytes = input.readAllBytes();
            return new String(bytes, StandardCharsets.UTF_8);
        } finally {
            input.close();
        }
    }

    /**
     * HEAD-requests a factory image URL to read its Last-Modified header,
     * giving a precise release date instead of assuming the 1st of the
     * canary month. Returns a yyyy-MM-dd string, or null if unavailable.
     */
    private static String fetchLastModifiedDate(String url) {
        if (url == null || url.isEmpty()) return null;
        try {
            java.net.HttpURLConnection conn =
                    (java.net.HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("HEAD");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            String lastModified = conn.getHeaderField("Last-Modified");
            conn.disconnect();
            if (lastModified == null) return null;
            java.text.SimpleDateFormat httpFmt = new java.text.SimpleDateFormat(
                    "EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US);
            java.util.Date parsed = httpFmt.parse(lastModified);
            if (parsed == null) return null;
            return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(parsed);
        } catch (Exception e) {
            return null;
        }
    }
}
