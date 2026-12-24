/*
 * Copyright (C) 2014 The Android Open Source Project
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
 * limitations under the License
 */

package com.android.systemui.statusbar.notification.row;

import static com.android.systemui.shared.system.BlurUtils.isLockscreenBlurForNotificationsEnabled;
import static com.android.systemui.util.ColorUtilKt.hexColorString;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.android.internal.graphics.drawable.BackgroundBlurDrawable;
import com.android.internal.util.ContrastColorUtil;
import com.android.systemui.Dumpable;
import com.android.systemui.common.shared.colors.SurfaceEffectColors;
import com.android.systemui.qs.shared.style.LiquidGlass;
import com.android.systemui.qs.shared.style.LiquidGlassShade;
import com.android.systemui.qs.shared.style.LockscreenGlass;
import com.android.systemui.qs.shared.style.NotificationGlass;
import com.android.systemui.res.R;
import com.android.systemui.statusbar.notification.shared.AlphaPropagationHelper;
import com.android.systemui.statusbar.notification.shared.ParentAlphaListener;
import com.android.systemui.statusbar.notification.shared.NotificationAddXOnHoverToDismiss;
import com.android.systemui.util.DrawableDumpKt;

import com.google.android.material.focus.FocusRingDrawable;

import java.io.PrintWriter;
import java.util.Arrays;

/**
 * A view that can be used for both the dimmed and normal background of an notification.
 */
public class NotificationBackgroundView extends View implements Dumpable,
        ExpandableNotificationRow.DismissButtonTargetVisibilityListener, ParentAlphaListener {

    private final boolean mDontModifyCorners;
    private Drawable mBackground;
    private int mClipTopAmount;
    private int mTopOverlap;
    private int mBottomOverlap;
    private int mClipBottomAmount;
    private int mTintColor;
    @Nullable private Integer mRippleColor;
    private final float[] mCornerRadii = new float[8];
    private final float[] mFocusOverlayCornerRadii = new float[8];
    private boolean mBottomIsRounded;
    private boolean mBottomAmountClips = true;
    private int mActualHeight = -1;
    private int mActualWidth = -1;
    private boolean mExpandAnimationRunning;
    private int mExpandAnimationWidth = -1;
    private int mExpandAnimationHeight = -1;
    private int mDrawableAlpha = 255;
    private final ColorStateList mLightColoredStatefulColors;
    private final ColorStateList mDarkColoredStatefulColors;
    private int mNormalColor;
    private final int convexR = 9;
    private final int concaveR = 22;

    // True only if the dismiss button is visible.
    private boolean mDrawDismissButtonCutout = false;

    // For rendering lockscreen notification blur
    private final int mBlurRadius;
    private BackgroundBlurDrawable mBlurDrawable;
    private boolean mShouldBlurBehind;
    private boolean mFocused;
    private int mBlurDrawableAlpha = 255;
    private final Rect mBlurBounds = new Rect();
    private boolean mBlurHiddenInShelf;
    private final AlphaPropagationHelper mAlphaPropagationHelper = new AlphaPropagationHelper(
            combinedAlpha -> {
                mBlurDrawableAlpha = (int) (255 * combinedAlpha);

                if (mBlurDrawable != null) {
                    final int blurAlpha = mBlurHiddenInShelf ? 0 : mBlurDrawableAlpha;
                    boolean needsToRefresh = blurAlpha > 0
                            && mBlurDrawable.getAlpha() == 0;

                    mBlurDrawable.setAlpha(blurAlpha);

                    // Force invalidate so that BackgroundBlurDrawable can get its dummy
                    // RenderNode to redraw and then trigger its internal position update
                    // listener to get the render node bounds to send to SF. Without this,
                    // the position update listener stops listening when alpha is set to 0.
                    // Without any redraw that involves a position update, the internal bounds
                    // don't get updated.
                    if (needsToRefresh) {
                        invalidate();
                    }
                }
            });

    private boolean mIsBlurSupported = false;

    // Liquid Glass
    private boolean mHeadsUpGlass;
    private boolean mGlassCard;
    private int mHeadsUpMaterial = BackgroundBlurDrawable.MATERIAL_NONE;
    private final RectF mGlassBounds = new RectF();

    public NotificationBackgroundView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mDontModifyCorners = getResources().getBoolean(R.bool.config_clipNotificationsToOutline);
        mLightColoredStatefulColors = getResources().getColorStateList(
                R.color.notification_state_color_light);
        mDarkColoredStatefulColors = getResources().getColorStateList(
                R.color.notification_state_color_dark);
        if (mIsBlurSupported) {
            mNormalColor = SurfaceEffectColors.surfaceEffect1(getContext());
        } else {
            mNormalColor = mContext.getColor(
                    com.android.internal.R.color.materialColorSurfaceContainerHigh);
        }
        mBlurRadius = getResources().getDimensionPixelSize(
                R.dimen.notification_background_blur_radius);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();

        createBlurDrawableIfNull();
        updateBlurDrawableVisibility();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mBlurDrawable != null) {
            // Setting the blur drawable to invisible so that BackgroundBlurDrawable.Aggregator
            // stops holding a reference to this drawable in order to be garbage collected.
            mBlurDrawable.setVisible(false /* visible */, false /* restart */);
        }
        mBlurDrawable = null;

        super.onDetachedFromWindow();
    }

    /** Sets whether blur/translucency is supported for notification rows. */
    public void setIsBlurSupported(boolean isBlurSupported) {
        if (mIsBlurSupported != isBlurSupported) {
            mIsBlurSupported = isBlurSupported;
            setStatefulColors();
            invalidate();
        }
    }

    @Override
    public void onTargetVisibilityChanged(boolean targetVisible) {
        if (NotificationAddXOnHoverToDismiss.isUnexpectedlyInLegacyMode()) {
            return;
        }

        if (mDrawDismissButtonCutout != targetVisible) {
            mDrawDismissButtonCutout = targetVisible;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float clipTop = Math.max(mClipTopAmount, mTopOverlap);
        int clipBottomAmount = Math.max(mClipBottomAmount, mBottomOverlap);
        if (clipTop + clipBottomAmount < getActualHeight() || mExpandAnimationRunning) {
            canvas.save();
            if (!mExpandAnimationRunning) {
                canvas.clipRect(0, clipTop, getWidth(),
                        getActualHeight() - clipBottomAmount);
            }

            if (!NotificationAddXOnHoverToDismiss.isEnabled()) {
                if (mBackground != null) {
                    Rect bounds = calculateBackgroundBoundsInLegacyMode();
                    if (isBlurBehindEnabled() && mBlurDrawable != null && mShouldBlurBehind) {
                        drawLockscreenBlur(canvas, bounds);
                    }

                    mBackground.setBounds(bounds);
                    mBackground.draw(canvas);
                    drawGlassRim(canvas, bounds);
                }
                canvas.restore();
                return;
            }

            Rect backgroundBounds = null;
            if (mBackground != null || mDrawDismissButtonCutout) {
                backgroundBounds = calculateBackgroundBounds();
            }

            if (mDrawDismissButtonCutout) {
                canvas.clipPath(calculateDismissButtonCutoutPath(backgroundBounds));
            }
            if (isBlurBehindEnabled() && mBlurDrawable != null && mShouldBlurBehind) {
                drawLockscreenBlur(canvas, backgroundBounds);
            }
            if (mBackground != null) {
                mBackground.setBounds(backgroundBounds);
                mBackground.draw(canvas);
                drawGlassRim(canvas, backgroundBounds);
            }

            canvas.restore();
        }
    }

    /** Whether the row may blur what is behind the window: on the lock screen, or a heads-up. */
    private boolean isBlurBehindEnabled() {
        return mHeadsUpGlass || isLockscreenBlurForNotificationsEnabled();
    }

    /**
     * Whether the card shows the plain see-through color, which turns into glass. A card with a
     * color of its own keeps that.
     */
    private boolean isGlassCard() {
        return mIsBlurSupported
                && mTintColor == SurfaceEffectColors.surfaceEffect1(getContext())
                && (mHeadsUpGlass || LiquidGlassShade.ownsShade(getContext()));
    }

    private void drawGlassRim(Canvas canvas, Rect bounds) {
        // The material of the heads-up draws its own edge.
        if (bounds.isEmpty() || !mGlassCard
                || mHeadsUpMaterial != BackgroundBlurDrawable.MATERIAL_NONE) {
            return;
        }
        mGlassBounds.set(bounds);
        LiquidGlass.drawRim(canvas, mGlassBounds, mCornerRadii,
                getResources().getDisplayMetrics().density);
    }

    /** Sets whether the card is a heads-up on Liquid Glass, which blurs the app behind it. */
    public void setHeadsUpGlass(boolean headsUpGlass) {
        if (mHeadsUpGlass == headsUpGlass) return;
        mHeadsUpGlass = headsUpGlass;
        updateGlass();
    }

    /** Draws the card anew after the look of the glass has changed. */
    public void updateGlass() {
        updateBlurDrawableLook();
        if (mBackground != null) setTint(mTintColor);
    }

    private void updateBlurDrawableLook() {
        mHeadsUpMaterial = mHeadsUpGlass
                ? NotificationGlass.headsUpMaterial(getContext(),
                        BackgroundBlurDrawable.MATERIAL_HEADS_UP_DARK,
                        BackgroundBlurDrawable.MATERIAL_HEADS_UP_LIGHT)
                : BackgroundBlurDrawable.MATERIAL_NONE;
        if (mBlurDrawable == null) return;
        mBlurDrawable.setMaterial(mHeadsUpMaterial);
        final int radius;
        if (mHeadsUpGlass) {
            radius = NotificationGlass.headsUpBlurRadius(getContext(), mBlurRadius);
        } else if (LiquidGlassShade.ownsShade(getContext())) {
            radius = LockscreenGlass.blurRadius(mBlurRadius);
        } else {
            radius = mBlurRadius;
        }
        mBlurDrawable.setBlurRadius(radius);
    }

    @Override
    public void onParentAlphaChanged(float alpha) {
        mAlphaPropagationHelper.setParentAlpha(alpha);
    }

    private Path calculateDismissButtonCutoutPath(Rect backgroundBounds) {
        // TODO(b/365585705): Adapt to RTL after the UX design is finalized.

        NotificationAddXOnHoverToDismiss.isUnexpectedlyInLegacyMode();

        Path path = new Path();

        final int left = backgroundBounds.left;
        final int right = backgroundBounds.right;
        final int top = backgroundBounds.top;
        final int bottom = backgroundBounds.bottom;

        // Generate the path clockwise from the left-top corner.
        path.moveTo(left, top);
        path.lineTo(right - 2 * convexR - concaveR, top);
        path.quadTo(right - convexR - concaveR, top, right - convexR - concaveR,
                top + convexR);
        path.quadTo(right - convexR - concaveR, top + convexR + concaveR, right - convexR,
                top + convexR + concaveR);
        path.quadTo(right, top + convexR + concaveR, right, top + 2 * convexR + concaveR);
        path.lineTo(right, bottom);
        path.lineTo(left, bottom);
        path.lineTo(left, top);

        return path;
    }

    private Rect calculateBackgroundBounds() {
        NotificationAddXOnHoverToDismiss.isUnexpectedlyInLegacyMode();

        int top = 0;
        int bottom = getActualHeight();
        if (mBottomIsRounded
                && mBottomAmountClips
                && !mExpandAnimationRunning) {
            bottom -= Math.max(mClipBottomAmount, mBottomOverlap);
        }
        final boolean alignedToRight = isAlignedToRight();
        final int width = getWidth();
        final int actualWidth = getActualWidth();

        int left = alignedToRight ? width - actualWidth : 0;
        int right = alignedToRight ? width : actualWidth;

        if (mExpandAnimationRunning) {
            // Horizontally center this background view inside of the container
            left = (int) ((width - actualWidth) / 2.0f);
            right = (int) (left + actualWidth);
        }

        return new Rect(left, top, right, bottom);
    }

    /**
     * @return Whether the background view should be right-aligned. This only matters if the
     * actualWidth is different than the full (measured) width. In other words, this is used to
     * define the short-shelf alignment.
     */
    protected boolean isAlignedToRight() {
        return isLayoutRtl();
    }

    private Rect calculateBackgroundBoundsInLegacyMode() {
        NotificationAddXOnHoverToDismiss.assertInLegacyMode();

        int top = 0;
        int bottom = getActualHeight();
        if (mBottomIsRounded
                && mBottomAmountClips
                && !mExpandAnimationRunning) {
            bottom -= Math.max(mClipBottomAmount, mBottomOverlap);
        }

        final boolean alignedToRight = isAlignedToRight();
        final int width = getWidth();
        final int actualWidth = getActualWidth();

        int left = alignedToRight ? width - actualWidth : 0;
        int right = alignedToRight ? width : actualWidth;

        if (mExpandAnimationRunning) {
            // Horizontally center this background view inside of the container
            left = (int) ((width - actualWidth) / 2.0f);
            right = (int) (left + actualWidth);
        }

        return new Rect(left, top, right, bottom);
    }

    @Override
    protected boolean verifyDrawable(Drawable who) {
        return super.verifyDrawable(who) || who == mBackground;
    }

    @Override
    protected void drawableStateChanged() {
        setState(getDrawableState());
        // Force a redraw to clear the focus ring when focus is lost.
        invalidate();
    }

    @Override
    public void drawableHotspotChanged(float x, float y) {
        if (mBackground != null) {
            mBackground.setHotspot(x, y);
        }
    }

    public void setShouldBlurBehind(boolean shouldBlurBehind) {
        if (mShouldBlurBehind == shouldBlurBehind
                || (shouldBlurBehind && !isBlurBehindEnabled())) {
            return;
        }

        mShouldBlurBehind = shouldBlurBehind;
        // The fill of the glass depends on what is behind it.
        if (mBackground != null) setTint(mTintColor);

        if (isAttachedToWindow()) {
            createBlurDrawableIfNull();
            updateBlurDrawableVisibility();
        }
    }

    /**
     * Blur regions are composited by SurfaceFlinger and ignore canvas clipping, so clip the
     * region bounds to the visible part of the row.
     */
    private void drawLockscreenBlur(Canvas canvas, Rect backgroundBounds) {
        final Rect bounds = mBlurBounds;
        bounds.set(backgroundBounds);
        if (!mExpandAnimationRunning) {
            bounds.top = Math.max(bounds.top, Math.max(mClipTopAmount, mTopOverlap));
            bounds.bottom = Math.min(bounds.bottom,
                    getActualHeight() - Math.max(mClipBottomAmount, mBottomOverlap));
        }
        // A heads-up unfolds within its clip bounds.
        final Rect clip = mHeadsUpGlass ? getClipBounds() : null;
        if (bounds.isEmpty() || (clip != null && !bounds.intersect(clip))) {
            return;
        }
        mBlurDrawable.setBounds(bounds);
        updateBlurDrawableCornerRadii();
        mBlurDrawable.draw(canvas);
    }

    /** Drops the blur region while the row is fully in the shelf. */
    public void setBlurHiddenInShelf(boolean hidden) {
        if (mBlurHiddenInShelf == hidden) {
            return;
        }
        mBlurHiddenInShelf = hidden;
        if (mBlurDrawable != null) {
            mBlurDrawable.setAlpha(hidden ? 0 : mBlurDrawableAlpha);
            invalidate();
        }
    }

    private void createBlurDrawableIfNull() {
        if (mShouldBlurBehind && mBlurDrawable == null) {
            mBlurDrawable = getViewRootImpl().createBackgroundBlurDrawable();
            updateBlurDrawableLook();
            mBlurDrawable.setXfermode(null);
            updateBackgroundRadii();
            mBlurDrawable.setVisible(false, false);
            mBlurDrawable.setAlpha(mBlurHiddenInShelf ? 0 : mBlurDrawableAlpha);
        }
    }

    private void updateBlurDrawableVisibility() {
        if (mBlurDrawable != null) {
            // If we don't need to render blur, making the drawable invisible will stop ViewRootImpl
            // from dispatching its bounds to SF.
            mBlurDrawable.setVisible(mShouldBlurBehind, false);
            if (!mShouldBlurBehind) {
                mBlurDrawable.setBounds(0, 0, 0, 0);
            } else {
                // TODO(b/549753760): Best thing we can do right now to fetch the blur drawable
                // bounds to send to SF when it becomes visible. BackgroundBlurDrawble stops
                // tracking its position when it's made invisible. We should change that logic in
                // the future to continue tracking, while only dispatching when it's visible, but
                // for now this is the best we can do.
                invalidate();
            }
        }
    }

    private void updateFocusRingAppearanceIfFocused(@Nullable FocusRingDrawable focusRingDrawable) {
        if (focusRingDrawable != null && mFocused) {
            focusRingDrawable.updateFocusRingShapeAppearanceFromWrappedDrawable();
        }
    }

    /**
     * Stateful colors are colors that will overlay on the notification original color when one of
     * hover states, pressed states or other similar states is activated.
     */
    private void setStatefulColors() {
        Drawable statefulLayer = getStatefulBackgroundLayer();
        if (statefulLayer == null) {
            return;
        }
        if (mTintColor != mNormalColor) {
            ColorStateList newColor = ContrastColorUtil.isColorDark(mTintColor)
                    ? mDarkColoredStatefulColors : mLightColoredStatefulColors;
            ((GradientDrawable) statefulLayer.mutate()).setColor(newColor);
        }
    }

    /**
     * Sets a background drawable. As we need to change our bounds independently of layout, we need
     * the notion of a background independently of the regular View background..
     */
    public void setCustomBackground(Drawable background) {
        if (mBackground != null) {
            mBackground.setCallback(null);
            unscheduleDrawable(mBackground);
        }
        mBackground = background;
        mRippleColor = null;
        mBackground.mutate();
        if (mBackground != null) {
            mBackground.setCallback(this);
            setTint(mTintColor);
        }
        if (mBackground instanceof RippleDrawable) {
            ((RippleDrawable) mBackground).setForceSoftware(true);
        }
        updateBackgroundRadii();
        invalidate();
    }

    public void setCustomBackground(int drawableResId) {
        final Drawable d = mContext.getDrawable(drawableResId);
        setCustomBackground(d);
    }

    public Drawable getBaseBackgroundLayer() {
        return ((LayerDrawable) mBackground).getDrawable(0);
    }

    private Drawable getStatefulBackgroundLayer() {
        Drawable layer = ((LayerDrawable) mBackground).getDrawable(1);
        if (layer instanceof DrawableWrapper wrapper) {
            return wrapper.getDrawable();
        }
        return layer;
    }

    public void setTint(int tintColor) {
        Drawable baseLayer = getBaseBackgroundLayer();
        mTintColor = tintColor;
        mGlassCard = isGlassCard();
        if (mIsBlurSupported) {
            final int color;
            if (!mGlassCard) {
                color = tintColor;
            } else if (mHeadsUpMaterial != BackgroundBlurDrawable.MATERIAL_NONE) {
                // The material frosts the card itself.
                color = Color.TRANSPARENT;
            } else {
                color = NotificationGlass.surface(getContext(),
                        mHeadsUpGlass || mShouldBlurBehind);
            }
            ((GradientDrawable) baseLayer.mutate()).setColor(color);
        } else {
            baseLayer.mutate().setTintMode(PorterDuff.Mode.SRC_ATOP);
            baseLayer.setTint(tintColor);
        }
        setStatefulColors();
        invalidate();
    }

    public void setActualHeight(int actualHeight) {
        if (mExpandAnimationRunning) {
            return;
        }
        mActualHeight = actualHeight;
        invalidate();
    }

    private int getActualHeight() {
        if (mExpandAnimationRunning && mExpandAnimationHeight > -1) {
            return mExpandAnimationHeight;
        } else if (mActualHeight > -1) {
            return mActualHeight;
        }
        return getHeight();
    }

    public void setActualWidth(int actualWidth) {
        mActualWidth = actualWidth;
    }

    private int getActualWidth() {
        if (mExpandAnimationRunning && mExpandAnimationWidth > -1) {
            return mExpandAnimationWidth;
        } else if (mActualWidth > -1) {
            return mActualWidth;
        }
        return getWidth();
    }

    public void setClipTopAmount(int clipTopAmount) {
        mClipTopAmount = clipTopAmount;
        invalidate();
    }

    /**
     * Sets the overlap on the top of the view with other views. As a result we should clip the
     * background and content such that no overlap is visible anymore.
     * This is related to setClipTopAmount, however it is a separate way to clip which is usually
     * then combined with the clipTopAmount to take the maximum.
     */
    public void setTopOverlap(int topOverlap) {
        mTopOverlap = topOverlap;
        invalidate();
    }

    /**
     * Sets the overlap on the bottom of the view with other views. As a result we should clip the
     * background and content such that no overlap is visible anymore.
     * This is related to setClipBottomAmount, however it is a separate way to clip which is usually
     * then combined with the clipBottomAmount to take the maximum.
     */
    public void setBottomOverlap(int bottomOverlap) {
        mBottomOverlap = bottomOverlap;
        invalidate();
    }

    public void setClipBottomAmount(int clipBottomAmount) {
        mClipBottomAmount = clipBottomAmount;
        invalidate();
    }

    @Override
    public boolean hasOverlappingRendering() {

        // Prevents this view from creating a layer when alpha is animating.
        return false;
    }

    private boolean isFocused(int[] drawableState) {
        if (drawableState != null) {
            for (int state : drawableState) {
                if (state == android.R.attr.state_focused) {
                    return true;
                }
            }
        }
        return false;
    }

    public void setState(int[] drawableState) {
        if (mBackground != null && mBackground.isStateful()) {
            mBackground.setState(drawableState);
        }
        boolean focused = isFocused(drawableState);
        if (mFocused != focused) {
            mFocused = focused;
            updateFocusRingAppearanceIfFocused(FocusRingDrawable.find(mBackground));
        }
    }

    public void setRippleColor(int color) {
        if (mBackground instanceof RippleDrawable) {
            RippleDrawable ripple = (RippleDrawable) mBackground;
            ripple.setColor(ColorStateList.valueOf(color));
            mRippleColor = color;
        } else {
            mRippleColor = null;
        }
    }

    public void setDrawableAlpha(int drawableAlpha) {
        mDrawableAlpha = drawableAlpha;
        if (mExpandAnimationRunning) {
            return;
        }
        mBackground.setAlpha(drawableAlpha);
        mAlphaPropagationHelper.setSelfAlpha(drawableAlpha / 255.0f);
    }

    /**
     * Sets the current top and bottom radius for this background.
     */
    public void setRadius(float topRoundness, float bottomRoundness) {
        if (topRoundness == mCornerRadii[0] && bottomRoundness == mCornerRadii[4]) {
            return;
        }
        mBottomIsRounded = bottomRoundness != 0.0f;
        mCornerRadii[0] = topRoundness;
        mCornerRadii[1] = topRoundness;
        mCornerRadii[2] = topRoundness;
        mCornerRadii[3] = topRoundness;
        mCornerRadii[4] = bottomRoundness;
        mCornerRadii[5] = bottomRoundness;
        mCornerRadii[6] = bottomRoundness;
        mCornerRadii[7] = bottomRoundness;
        updateBackgroundRadii();
    }

    public void setBottomAmountClips(boolean clips) {
        if (clips != mBottomAmountClips) {
            mBottomAmountClips = clips;
            invalidate();
        }
    }

    @VisibleForTesting
    protected boolean isBlurEnabled() {
        return mBlurDrawable != null;
    }

    private void updateBackgroundRadii() {
        if (mDontModifyCorners) {
            return;
        }
        if (mBackground instanceof LayerDrawable layerDrawable) {
            int numberOfLayers = layerDrawable.getNumberOfLayers();
            for (int i = 0; i < numberOfLayers; i++) {
                Drawable layer = layerDrawable.getDrawable(i);
                Drawable drawable =
                        layer instanceof DrawableWrapper
                                ? ((DrawableWrapper) layer).getDrawable()
                                : layer;
                if (drawable instanceof GradientDrawable gradient) {
                    gradient.setCornerRadii(mCornerRadii);
                    if (layer instanceof FocusRingDrawable focusRingDrawable) {
                        updateFocusRingAppearanceIfFocused(focusRingDrawable);
                    }
                }
            }
        }
        updateBlurDrawableCornerRadii();
    }

    private void updateBlurDrawableCornerRadii() {
        if (mBlurDrawable != null && mShouldBlurBehind) {
            mBlurDrawable.setCornerRadius(mCornerRadii[0], mCornerRadii[1],
                    mCornerRadii[2], mCornerRadii[3], mCornerRadii[4], mCornerRadii[5],
                    mCornerRadii[6], mCornerRadii[7]);
        }
    }

    /** Set the current expand animation size. */
    public void setExpandAnimationSize(int width, int height) {
        mExpandAnimationHeight = height;
        mExpandAnimationWidth = width;
        invalidate();
    }

    public void setExpandAnimationRunning(boolean running) {
        mExpandAnimationRunning = running;
        if (mBackground instanceof LayerDrawable) {
            GradientDrawable gradientDrawable =
                    (GradientDrawable) ((LayerDrawable) mBackground).getDrawable(0);
            // Speed optimization: disable AA if transfer mode is not SRC_OVER. AA is not easy to
            // spot during animation anyways.
            gradientDrawable.setAntiAlias(!running);
        }
        if (!mExpandAnimationRunning) {
            setDrawableAlpha(mDrawableAlpha);
        }
        invalidate();
    }

    @Override
    public void dump(PrintWriter pw, @NonNull String[] args) {
        pw.println("mDontModifyCorners: " + mDontModifyCorners);
        pw.println("mClipTopAmount: " + mClipTopAmount);
        pw.println("mClipBottomAmount: " + mClipBottomAmount);
        pw.println("mTopOverlap: " + mTopOverlap);
        pw.println("mBottomOverlap: " + mBottomOverlap);
        pw.println("mCornerRadii: " + Arrays.toString(mCornerRadii));
        pw.println("mBottomIsRounded: " + mBottomIsRounded);
        pw.println("mBottomAmountClips: " + mBottomAmountClips);
        pw.println("mActualWidth: " + mActualWidth);
        pw.println("mActualHeight: " + mActualHeight);
        pw.println("mTintColor: " + hexColorString(mTintColor));
        pw.println("mRippleColor: " + hexColorString(mRippleColor));
        pw.println("mBackground: " + DrawableDumpKt.dumpToString(mBackground));
        pw.println("mBlurDrawable: " + DrawableDumpKt.dumpToString(mBlurDrawable));
    }

    /** create a concise dump of this view's colors */
    public String toDumpString() {
        return "<NotificationBackgroundView"
                + " tintColor=" + hexColorString(mTintColor)
                + " rippleColor=" + hexColorString(mRippleColor)
                + " bgColor=" + DrawableDumpKt.getSolidColor(mBackground)
                + " blurEnabled=" + (mBlurDrawable != null)
                + ">";

    }
}
