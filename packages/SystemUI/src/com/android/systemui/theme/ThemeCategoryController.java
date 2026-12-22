/*
 * Copyright (C) 2026 The Evolution X Project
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

package com.android.systemui.theme;

import static com.android.systemui.theme.ThemeOverlayApplier.OVERLAY_CATEGORY_ACCENT_COLOR;
import static com.android.systemui.theme.ThemeOverlayApplier.OVERLAY_CATEGORY_DYNAMIC_COLOR;
import static com.android.systemui.theme.ThemeOverlayApplier.OVERLAY_CATEGORY_SYSTEM_PALETTE;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.om.OverlayIdentifier;
import android.content.pm.UserInfo;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.Log;

import androidx.annotation.NonNull;

import com.android.systemui.CoreStartable;
import com.android.systemui.broadcast.BroadcastDispatcher;
import com.android.systemui.dagger.SysUISingleton;
import com.android.systemui.dagger.qualifiers.Background;
import com.android.systemui.dagger.qualifiers.Main;
import com.android.systemui.flags.SystemPropertiesHelper;
import com.android.systemui.settings.UserTracker;
import com.android.systemui.statusbar.policy.ConfigurationController;
import com.android.systemui.statusbar.policy.ConfigurationController.ConfigurationListener;
import com.android.systemui.util.settings.SecureSettings;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

import javax.inject.Inject;

/**
 * Runs the theme work that stays in SystemUI when the theme service in system_server makes the
 * color overlays: the overlay categories of the theme settings (fonts, shapes, icon packs, navbar,
 * signal and wifi icons), the boot animation colors and the shade color style.
 *
 * <p>{@link ThemeOverlayController} does all of this together with the colors when the theme
 * service is off.
 */
@SysUISingleton
public class ThemeCategoryController implements CoreStartable {
    private static final String TAG = "ThemeCategoryController";

    private static final String ACTION_BOOTANIM_STYLE_CHANGED =
            "org.evolution.intent.action.BOOTANIM_STYLE_CHANGED";

    private static final int[] BOOTANIM_COLOR_RES_IDS = {
            android.R.color.system_accent3_500,
            android.R.color.system_accent1_500,
            android.R.color.system_accent2_500,
            android.R.color.system_accent1_300,
    };

    // The theme service owns these: their values are colors, not overlay packages.
    private static final Set<String> COLOR_CATEGORIES = Set.of(OVERLAY_CATEGORY_SYSTEM_PALETTE,
            OVERLAY_CATEGORY_ACCENT_COLOR, OVERLAY_CATEGORY_DYNAMIC_COLOR);

    private final ThemeOverlayApplier mThemeOverlayApplier;
    private final SecureSettings mSecureSettings;
    private final UserTracker mUserTracker;
    private final UserManager mUserManager;
    private final BroadcastDispatcher mBroadcastDispatcher;
    private final ConfigurationController mConfigurationController;
    private final SystemPropertiesHelper mSystemPropertiesHelper;
    private final Resources mResources;
    private final Handler mBgHandler;
    private final Executor mMainExecutor;
    private final Executor mBgExecutor;

    private final UserTracker.Callback mUserTrackerCallback = new UserTracker.Callback() {
        @Override
        public void onUserChanged(int newUser, @NonNull Context userContext) {
            applyCategories();
        }
    };

    private final BroadcastReceiver mProfileReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            applyCategories();
        }
    };

    @Inject
    public ThemeCategoryController(
            ThemeOverlayApplier themeOverlayApplier,
            SecureSettings secureSettings,
            UserTracker userTracker,
            UserManager userManager,
            BroadcastDispatcher broadcastDispatcher,
            ConfigurationController configurationController,
            SystemPropertiesHelper systemPropertiesHelper,
            @Main Resources resources,
            @Background Handler bgHandler,
            @Main Executor mainExecutor,
            @Background Executor bgExecutor) {
        mThemeOverlayApplier = themeOverlayApplier;
        mSecureSettings = secureSettings;
        mUserTracker = userTracker;
        mUserManager = userManager;
        mBroadcastDispatcher = broadcastDispatcher;
        mConfigurationController = configurationController;
        mSystemPropertiesHelper = systemPropertiesHelper;
        mResources = resources;
        mBgHandler = bgHandler;
        mMainExecutor = mainExecutor;
        mBgExecutor = bgExecutor;
    }

    @Override
    public void start() {
        mConfigurationController.addCallback(new ConfigurationListener() {
            @Override
            public void onThemeChanged() {
                setBootColorSystemProps();
            }
        });
        mBroadcastDispatcher.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                setBootColorSystemProps();
            }
        }, new IntentFilter(ACTION_BOOTANIM_STYLE_CHANGED), mMainExecutor, UserHandle.ALL);
        setBootColorSystemProps();

        // The shade colors are read again when the theme changes.
        mSecureSettings.registerContentObserverForUserSync(
                Settings.Secure.getUriFor(Settings.Secure.SHADE_COLOR_STYLE),
                false,
                new ContentObserver(mBgHandler) {
                    @Override
                    public void onChange(boolean selfChange, Collection<Uri> collection,
                            int flags, int userId) {
                        if (mUserTracker.getUserId() == userId) {
                            refreshTheme();
                        }
                    }
                },
                UserHandle.USER_ALL);

        mSecureSettings.registerContentObserverForUserSync(
                Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES,
                false,
                new ContentObserver(mBgHandler) {
                    @Override
                    public void onChange(boolean selfChange, Collection<Uri> collection,
                            int flags, int userId) {
                        if (mUserTracker.getUserId() == userId) {
                            applyCategories();
                        }
                    }
                },
                UserHandle.USER_ALL);

        final IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_PROFILE_ADDED);
        filter.addAction(Intent.ACTION_USER_UNLOCKED);
        mBroadcastDispatcher.registerReceiver(mProfileReceiver, filter, mMainExecutor,
                UserHandle.ALL);
        mUserTracker.addCallback(mUserTrackerCallback, mMainExecutor);

        applyCategories();
    }

    private void refreshTheme() {
        mMainExecutor.execute(mConfigurationController::notifyThemeChanged);
    }

    private void applyCategories() {
        mBgExecutor.execute(() -> {
            final int currentUser = mUserTracker.getUserId();
            final Map<String, OverlayIdentifier> categoryToPackage = readCategories(currentUser);

            final Set<UserHandle> managedProfiles = new HashSet<>();
            for (UserInfo userInfo : mUserManager.getEnabledProfiles(currentUser)) {
                if (userInfo.isProfile()) {
                    managedProfiles.add(userInfo.getUserHandle());
                }
            }

            mThemeOverlayApplier.applyCurrentUserOverlays(categoryToPackage, null, currentUser,
                    managedProfiles, null);
        });
    }

    private Map<String, OverlayIdentifier> readCategories(int userId) {
        final Map<String, OverlayIdentifier> categoryToPackage = new ArrayMap<>();
        final String overlayPackageJson = mSecureSettings.getStringForUser(
                Settings.Secure.THEME_CUSTOMIZATION_OVERLAY_PACKAGES, userId);
        if (TextUtils.isEmpty(overlayPackageJson)) {
            return categoryToPackage;
        }
        try {
            JSONObject object = new JSONObject(overlayPackageJson);
            for (String category : ThemeOverlayApplier.THEME_CATEGORIES) {
                if (!COLOR_CATEGORIES.contains(category) && object.has(category)) {
                    categoryToPackage.put(category,
                            new OverlayIdentifier(object.getString(category)));
                }
            }
        } catch (JSONException e) {
            Log.i(TAG, "Failed to parse THEME_CUSTOMIZATION_OVERLAY_PACKAGES.", e);
        }
        return categoryToPackage;
    }

    private void setBootColorSystemProps() {
        try {
            for (int i = 0; i < BOOTANIM_COLOR_RES_IDS.length; i++) {
                final int color = mResources.getColor(BOOTANIM_COLOR_RES_IDS[i], null);
                mSystemPropertiesHelper.set("persist.bootanim.color" + (i + 1),
                        Integer.toString(color));
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Cannot set bootanim sysprop", e);
        }
    }
}
