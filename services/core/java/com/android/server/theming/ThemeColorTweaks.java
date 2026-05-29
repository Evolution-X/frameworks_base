/*
 * Copyright (C) 2023-2026 The RisingOS Android Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.theming;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.theming.ThemeStyle;
import android.graphics.Color;
import android.text.TextUtils;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.graphics.ColorUtils;
import com.android.internal.graphics.cam.Cam;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * The monet customizations of the color settings, read from the same
 * {@code theme_customization_overlay_packages} JSON as the rest of the theme settings.
 *
 * <p>They change how the seed and style are turned into a scheme (fidelity, hue shift, contrast,
 * a second seed for the secondary and tertiary roles) and then adjust each generated color
 * (chroma boost per palette, tone shift per light and dark).
 */
@Hide
@VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
public record ThemeColorTweaks(
        boolean fidelity,
        @Nullable Float contrastLevel,
        double chromaBoost,
        double chromaAccent1,
        double chromaAccent2,
        double chromaAccent3,
        double chromaNeutral1,
        double chromaNeutral2,
        @Nullable Integer secondarySeed,
        double hueShift,
        double toneShiftLight,
        double toneShiftDark) {
    private static final String TAG = "ThemeColorTweaks";

    static final ThemeColorTweaks NONE = new ThemeColorTweaks(false, null, 0, 0, 0, 0, 0, 0,
            null, 0, 0, 0);

    /**
     * Reads the customizations from the theme settings JSON. Missing or broken values are left
     * at their defaults, so a bad value never drops the whole theme.
     */
    @NonNull
    static ThemeColorTweaks fromJson(@Nullable String jsonString) {
        if (TextUtils.isEmpty(jsonString)) {
            return NONE;
        }
        final JSONObject json;
        try {
            json = new JSONObject(jsonString);
        } catch (JSONException e) {
            Slog.w(TAG, "Can't parse theme settings: " + e.getMessage());
            return NONE;
        }

        final boolean fidelity = json.optBoolean("_fidelity_enabled", false);
        final Float contrast = json.has("_contrast_level")
                ? (float) json.optDouble("_contrast_level", 0.0) : null;

        return new ThemeColorTweaks(
                fidelity,
                contrast,
                finite(json.optDouble("_chroma_boost", 0.0)),
                finite(json.optDouble("_chroma_accent1", 0.0)),
                finite(json.optDouble("_chroma_accent2", 0.0)),
                finite(json.optDouble("_chroma_accent3", 0.0)),
                finite(json.optDouble("_chroma_neutral1", 0.0)),
                finite(json.optDouble("_chroma_neutral2", 0.0)),
                parseColor(json.optString("_secondary_seed_color", "")),
                finite(json.optDouble("_hue_shift", 0.0)),
                finite(json.optDouble("_tone_shift_light", 0.0)),
                finite(json.optDouble("_tone_shift_dark", 0.0)));
    }

    private static double finite(double value) {
        return Double.isFinite(value) ? value : 0.0;
    }

    @Nullable
    private static Integer parseColor(String value) {
        if (TextUtils.isEmpty(value)) {
            return null;
        }
        try {
            return Color.parseColor(value.startsWith("#") ? value : "#" + value);
        } catch (IllegalArgumentException e) {
            Slog.w(TAG, "Invalid _secondary_seed_color: " + value);
            return null;
        }
    }

    /** Whether any customization changes the generated colors. */
    boolean isEmpty() {
        return equals(NONE);
    }

    /** The style the schemes are built with. */
    @ThemeStyle.Type
    int schemeStyle(@ThemeStyle.Type int style) {
        return fidelity ? ThemeStyle.CONTENT : style;
    }

    /** The contrast the schemes are built with. */
    float schemeContrast(float contrast) {
        return contrastLevel != null ? contrastLevel : contrast;
    }

    /** The primary seed after the hue shift. */
    int primarySeed(int argb) {
        if (hueShift == 0.0) {
            return argb;
        }
        Cam cam = Cam.fromInt(argb);
        float hue = (float) (((cam.getHue() + hueShift) % 360.0 + 360.0) % 360.0);
        int shifted = ColorUtils.CAMToColor(hue, cam.getChroma(), cam.getJ());
        return ColorUtils.setAlphaComponent(shifted, Color.alpha(argb));
    }

    /** Whether the token takes its color from the second seed, when one is set. */
    boolean usesSecondarySeed(String token) {
        return secondarySeed != null
                && (token.startsWith("accent2")
                || token.startsWith("accent3")
                || token.startsWith("secondary")
                || token.startsWith("on_secondary")
                || token.startsWith("tertiary")
                || token.startsWith("on_tertiary"));
    }

    /** Applies the chroma boost and tone shift of the token to a generated color. */
    int apply(String token, int argb, boolean isDark) {
        int color = boostChroma(argb, chromaFor(token));
        return shiftTone(color, isDark ? toneShiftDark : toneShiftLight);
    }

    private double chromaFor(String token) {
        if (token.startsWith("accent1") || token.startsWith("primary")
                || token.startsWith("on_primary") || token.startsWith("inverse_primary")) {
            return orBoost(chromaAccent1);
        }
        if (token.startsWith("accent2") || token.startsWith("secondary")
                || token.startsWith("on_secondary")) {
            return orBoost(chromaAccent2);
        }
        if (token.startsWith("accent3") || token.startsWith("tertiary")
                || token.startsWith("on_tertiary")) {
            return orBoost(chromaAccent3);
        }
        if (token.startsWith("neutral2") || token.startsWith("surface_variant")
                || token.startsWith("on_surface_variant")) {
            return orBoost(chromaNeutral2);
        }
        if (token.startsWith("neutral1") || token.startsWith("background")
                || token.startsWith("on_background") || token.equals("surface")
                || token.equals("on_surface") || token.startsWith("surface_bright")
                || token.startsWith("surface_container") || token.startsWith("surface_dim")
                || token.startsWith("inverse_surface") || token.startsWith("on_inverse_surface")
                || token.startsWith("outline") || token.startsWith("scrim")) {
            return orBoost(chromaNeutral1);
        }
        return chromaBoost;
    }

    private double orBoost(double value) {
        return value != 0.0 ? value : chromaBoost;
    }

    private static int boostChroma(int argb, double boost) {
        if (boost == 0.0) {
            return argb;
        }
        Cam cam = Cam.fromInt(argb);
        float chroma = Math.min(cam.getChroma() * (1f + (float) boost / 100f), 150f);
        int boosted = ColorUtils.CAMToColor(cam.getHue(), Math.max(chroma, 0f), cam.getJ());
        return ColorUtils.setAlphaComponent(boosted, Color.alpha(argb));
    }

    private static int shiftTone(int argb, double shift) {
        if (shift == 0.0) {
            return argb;
        }
        Cam cam = Cam.fromInt(argb);
        float j = (float) Math.max(0.0, Math.min(100.0, cam.getJ() + shift));
        int shifted = ColorUtils.CAMToColor(cam.getHue(), cam.getChroma(), j);
        return ColorUtils.setAlphaComponent(shifted, Color.alpha(argb));
    }
}
