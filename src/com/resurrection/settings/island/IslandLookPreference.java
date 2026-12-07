/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.island;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.android.settings.R;
import com.android.systemui.rr.island.render.IslandPreviewView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The Look tile: the four looks drawn by the island's renderer, the rim colours and Apply. Picks
 * only play on the stage until Apply writes them.
 */
public class IslandLookPreference extends Preference {
    private static final int COUNT = 4;

    private static final String KEY_THICKNESS = "rr_island_thickness";
    private static final String KEY_SURFACE = "rr_island_surface";
    private static final String KEY_RIM_STRENGTH = "rr_island_rim_strength";
    private static final String KEY_SWEEP_GLOW = "rr_island_sweep_glow";
    private static final String KEY_SWEEP_COLOR = "rr_island_sweep_color";
    private static final String KEY_SWEEP_STYLE = "rr_island_sweep_style";

    private static final Uri URI_THICKNESS = Settings.System.getUriFor(KEY_THICKNESS);
    private static final Uri URI_SURFACE = Settings.System.getUriFor(KEY_SURFACE);
    private static final Uri URI_RIM_STRENGTH = Settings.System.getUriFor(KEY_RIM_STRENGTH);
    private static final Uri URI_SWEEP_GLOW = Settings.System.getUriFor(KEY_SWEEP_GLOW);
    private static final Uri URI_SWEEP_COLOR = Settings.System.getUriFor(KEY_SWEEP_COLOR);
    private static final Uri URI_SWEEP_STYLE = Settings.System.getUriFor(KEY_SWEEP_STYLE);

    private final CharSequence[] mLooks;
    private final CharSequence[] mRims;
    private final List<View> mLookViews = new ArrayList<>();
    private final List<View> mRimViews = new ArrayList<>();
    private TextView mApply;
    private Runnable mOnPicked;
    private WeakReference<IslandPreviewView> mPreview;
    private boolean mObserving;
    private int mLook;
    private int mRim;
    private int mAppliedLook;
    private int mAppliedRim;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private int mInitialSyncTries;

    private final Runnable mInitialSync = new Runnable() {
        @Override
        public void run() {
            final IslandPreviewView preview = resolvePreview(null);
            if (preview != null) {
                syncStage(preview, false);
            } else if (mObserving && mInitialSyncTries++ < 5) {
                mHandler.postDelayed(this, 60);
            }
        }
    };

    private final ContentObserver mStageObserver = new ContentObserver(mHandler) {
        @Override
        public void onChange(boolean selfChange, Uri uri) {
            final boolean sweepChanged = URI_SWEEP_COLOR.equals(uri)
                    || URI_SWEEP_STYLE.equals(uri);
            syncStage(resolvePreview(null), sweepChanged);
        }
    };

    public IslandLookPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.remixer_island_look);
        setSelectable(false);
        setPersistent(false);
        mLooks = context.getResources().getTextArray(R.array.island_looks);
        mRims = context.getResources().getTextArray(R.array.island_rims);
        readApplied();
        mLook = mAppliedLook;
        mRim = mAppliedRim;
    }

    int getLook() {
        return mLook;
    }

    int getRim() {
        return mRim;
    }

    /** Runs after a pick, so the stage can play it. */
    void setOnPicked(Runnable onPicked) {
        mOnPicked = onPicked;
    }

    /** Another look and rim at random; Apply keeps them. */
    void remix(Random random) {
        int look;
        int rim;
        do {
            look = random.nextInt(COUNT);
            rim = random.nextInt(COUNT);
        } while (look == mLook && rim == mRim);
        pick(look, rim);
    }

    /** The settings changed: picks nobody touched follow them. */
    void refresh() {
        final boolean untouched = mLook == mAppliedLook && mRim == mAppliedRim;
        readApplied();
        if (untouched) {
            mLook = mAppliedLook;
            mRim = mAppliedRim;
        }
        update();
        syncStage(resolvePreview(null), false);
    }

    @Override
    public void onAttached() {
        super.onAttached();
        if (mObserving) {
            return;
        }
        final ContentResolver resolver = getContext().getContentResolver();
        resolver.registerContentObserver(URI_THICKNESS, false, mStageObserver,
                UserHandle.USER_CURRENT);
        resolver.registerContentObserver(URI_SURFACE, false, mStageObserver,
                UserHandle.USER_CURRENT);
        resolver.registerContentObserver(URI_RIM_STRENGTH, false, mStageObserver,
                UserHandle.USER_CURRENT);
        resolver.registerContentObserver(URI_SWEEP_GLOW, false, mStageObserver,
                UserHandle.USER_CURRENT);
        resolver.registerContentObserver(URI_SWEEP_COLOR, false, mStageObserver,
                UserHandle.USER_CURRENT);
        resolver.registerContentObserver(URI_SWEEP_STYLE, false, mStageObserver,
                UserHandle.USER_CURRENT);
        mObserving = true;
        mInitialSyncTries = 0;
        mHandler.post(mInitialSync);
    }

    @Override
    public void onDetached() {
        mHandler.removeCallbacks(mInitialSync);
        if (mObserving) {
            getContext().getContentResolver().unregisterContentObserver(mStageObserver);
            mObserving = false;
        }
        mPreview = null;
        super.onDetached();
    }

    private void readApplied() {
        final ContentResolver resolver = getContext().getContentResolver();
        mAppliedLook = valid(Settings.System.getIntForUser(resolver, IslandSettings.LOOK, 0,
                UserHandle.USER_CURRENT));
        mAppliedRim = valid(Settings.System.getIntForUser(resolver, IslandSettings.RIM, 0,
                UserHandle.USER_CURRENT));
    }

    private static int valid(int value) {
        return value >= 0 && value < COUNT ? value : 0;
    }

    private void pick(int look, int rim) {
        mLook = look;
        mRim = rim;
        update();
        if (mOnPicked != null) {
            mOnPicked.run();
        }
    }

    private void apply() {
        final ContentResolver resolver = getContext().getContentResolver();
        Settings.System.putIntForUser(resolver, IslandSettings.LOOK, mLook,
                UserHandle.USER_CURRENT);
        Settings.System.putIntForUser(resolver, IslandSettings.RIM, mRim, UserHandle.USER_CURRENT);
        mAppliedLook = mLook;
        mAppliedRim = mRim;
        update();
    }

    private IslandPreviewView resolvePreview(View anchor) {
        if (anchor != null) {
            final View found = anchor.getRootView().findViewById(R.id.island_preview);
            if (found instanceof IslandPreviewView) {
                final IslandPreviewView preview = (IslandPreviewView) found;
                mPreview = new WeakReference<>(preview);
                return preview;
            }
        }
        final IslandPreviewView bound = mPreview != null ? mPreview.get() : null;
        return bound != null ? bound : IslandPreviewView.active();
    }

    private void syncStage(IslandPreviewView preview, boolean triggerSweep) {
        if (preview == null) {
            return;
        }
        final ContentResolver resolver = getContext().getContentResolver();
        final int thickness = Settings.System.getIntForUser(resolver, KEY_THICKNESS, 100,
                UserHandle.USER_CURRENT);
        final int surface = Settings.System.getIntForUser(resolver, KEY_SURFACE, 0,
                UserHandle.USER_CURRENT);
        final int rimStrength = Settings.System.getIntForUser(resolver, KEY_RIM_STRENGTH, 100,
                UserHandle.USER_CURRENT);
        final boolean sweepGlow = Settings.System.getIntForUser(resolver, KEY_SWEEP_GLOW, 1,
                UserHandle.USER_CURRENT) != 0;
        final int sweepColor = Settings.System.getIntForUser(resolver, KEY_SWEEP_COLOR, 0,
                UserHandle.USER_CURRENT);
        final int sweepStyle = Settings.System.getIntForUser(resolver, KEY_SWEEP_STYLE, 1,
                UserHandle.USER_CURRENT);
        preview.setThickness(thickness);
        preview.setSurface(surface);
        preview.setRimStrength(rimStrength);
        preview.setSweepGlow(sweepGlow);
        preview.setSweepColor(sweepColor);
        preview.setSweepStyle(sweepStyle);
        if (triggerSweep && sweepGlow) {
            preview.triggerSweep();
        }
    }

    private void sweep(View anchor) {
        final IslandPreviewView preview = resolvePreview(anchor);
        if (preview != null) {
            syncStage(preview, false);
            preview.triggerSweep();
        } else {
            IslandPreviewView.triggerActiveSweep();
        }
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        final Context context = getContext();
        final IslandUi ui = new IslandUi(context);
        final boolean enabled = isEnabled();
        // The accent the island itself uses, so Neon's tile is the real outline.
        final int accent = context.getColor(android.R.color.system_accent1_400);

        final ViewGroup looks = (ViewGroup) holder.findViewById(R.id.island_looks);
        looks.removeAllViews();
        mLookViews.clear();
        for (int i = 0; i < COUNT; i++) {
            final View look = lookColumn(context, ui, i, accent);
            look.setEnabled(enabled);
            look.setAlpha(enabled ? 1f : 0.5f);
            looks.addView(look);
            mLookViews.add(look);
        }

        final ViewGroup rims = (ViewGroup) holder.findViewById(R.id.island_rims);
        rims.removeAllViews();
        mRimViews.clear();
        for (int i = 0; i < COUNT; i++) {
            final int rim = i;
            final TextView chip = ui.choiceChip(context, mRims[i]);
            chip.setOnClickListener(v -> pick(mLook, rim));
            chip.setEnabled(enabled);
            chip.setAlpha(enabled ? 1f : 0.5f);
            rims.addView(chip);
            mRimViews.add(chip);
        }

        mApply = (TextView) holder.findViewById(R.id.island_apply);
        mApply.setTypeface(Typeface.create(Typeface.DEFAULT, 700, false));
        mApply.setTextColor(IslandUi.enabled(ui.onAccent, ui.text & 0x61FFFFFF));
        ui.setPillBackground(mApply, IslandUi.enabled(ui.accent, ui.text & 0x1FFFFFFF), null, 48,
                ui.ripple);
        mApply.setOnClickListener(v -> apply());
        mApply.setAlpha(enabled ? 1f : 0.5f);

        final TextView sweep = (TextView) holder.findViewById(R.id.island_sweep);
        sweep.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        sweep.setTextColor(ui.text);
        ui.setPillBackground(sweep, ColorStateList.valueOf(Color.TRANSPARENT),
                ColorStateList.valueOf(ui.outline), 48, ui.ripple);
        sweep.setEnabled(enabled);
        sweep.setAlpha(enabled ? 1f : 0.5f);
        sweep.setOnClickListener(this::sweep);

        update();
        final View itemView = holder.itemView;
        final IslandPreviewView bound = resolvePreview(itemView);
        if (bound != null) {
            syncStage(bound, false);
        } else {
            itemView.post(() -> syncStage(resolvePreview(itemView), false));
        }
    }

    /** A look's tile and name; the whole column is the button. */
    private View lookColumn(Context context, IslandUi ui, int look, int accent) {
        final float d = ui.density;
        final LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginStart(look == 0 ? 0 : Math.round(4 * d));
        column.setLayoutParams(lp);
        final GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(18 * d);
        column.setBackground(new RippleDrawable(ColorStateList.valueOf(ui.ripple), null, mask));
        column.addView(new IslandLookView(context, ui, look, accent),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        Math.round(62 * d)));
        final TextView name = new TextView(context);
        name.setText(mLooks[look]);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        name.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        name.setTextColor(ui.text);
        name.setSingleLine(true);
        name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        final LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.topMargin = Math.round(4 * d);
        nameLp.bottomMargin = Math.round(4 * d);
        column.addView(name, nameLp);
        column.setContentDescription(mLooks[look]);
        column.setAccessibilityDelegate(IslandUi.RADIO);
        column.setOnClickListener(v -> pick(look, mRim));
        return column;
    }

    /** Marks the picks and Apply in place; no view is rebuilt for a pick. */
    private void update() {
        // A column passes its state on, so its tile draws the ring.
        for (int i = 0; i < mLookViews.size(); i++) {
            mLookViews.get(i).setSelected(i == mLook);
        }
        for (int i = 0; i < mRimViews.size(); i++) {
            mRimViews.get(i).setSelected(i == mRim);
        }
        if (mApply != null) {
            final boolean pending = mLook != mAppliedLook || mRim != mAppliedRim;
            mApply.setEnabled(pending && isEnabled());
            mApply.setText(pending ? R.string.island_apply : R.string.island_applied);
        }
    }
}
