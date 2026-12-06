/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Point;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.fragment.app.FragmentActivity;

import com.android.settings.R;
import com.android.systemui.rr.depth.render.DepthClockAdjust;
import com.android.systemui.rr.depth.render.DepthClockFace;
import com.android.systemui.rr.depth.render.DepthClockView;
import com.google.android.material.slider.Slider;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Adjust clock: the lock screen at full size with the clock to drag and resize, and a sheet with
 * Behind or In front, Size, Fit to subject and Reset. Nothing is saved until Done.
 */
public class DepthClockActivity extends FragmentActivity
        implements DepthClockEditView.Listener {
    private static final String STATE_FRAMING = "framing";
    private static final String STATE_ADJUST = "adjust";

    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final BroadcastReceiver mTimeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_TIMEZONE_CHANGED.equals(intent.getAction())) {
                mClock.setTimeZone(null);
            }
            mClock.refreshTime();
            mEditor.invalidate();
        }
    };

    private DepthUi mUi;
    private DepthClockEditView mEditor;
    private DepthClockView mClock;
    private View mProgress;
    private final TextView[] mLayers = new TextView[2];
    private Slider mSize;
    private TextView mSizeValue;
    private TextView mFit;
    private DepthScene mScene;
    private DepthFaces.Art mArt;
    private int mStyle;
    private int mFraming;
    private int[] mAdjust;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.remixer_depth_clock_adjust);
        mUi = new DepthUi(this);
        final ContentResolver resolver = getContentResolver();
        final int framing = get(resolver, DepthClient.FRAMING, DepthClient.DEFAULT_FRAMING);
        mFraming = framing >= DepthClockFace.FRAMING_BEHIND
                && framing <= DepthClockFace.FRAMING_IN_FRONT ? framing
                : DepthClient.DEFAULT_FRAMING;
        mAdjust = new int[] {
                DepthClockAdjust.clampSize(get(resolver, DepthClient.CLOCK_SIZE,
                        DepthClockAdjust.DEFAULT_SIZE)),
                DepthClockAdjust.clampX(get(resolver, DepthClient.CLOCK_X, 0)),
                DepthClockAdjust.clampY(get(resolver, DepthClient.CLOCK_Y, 0))};
        if (savedInstanceState != null) {
            mFraming = savedInstanceState.getInt(STATE_FRAMING, mFraming);
            final int[] adjust = savedInstanceState.getIntArray(STATE_ADJUST);
            if (adjust != null && adjust.length == 3) {
                mAdjust = adjust;
            }
        }
        final int style = DepthFaces.current(this);
        mStyle = style > 0 && style < getResources().getStringArray(R.array.clock_face_names)
                .length ? style : DepthFaces.SYSTEM;
        bindViews();
        load();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_FRAMING, mFraming);
        outState.putIntArray(STATE_ADJUST, mAdjust);
    }

    @Override
    protected void onStart() {
        super.onStart();
        final IntentFilter time = new IntentFilter(Intent.ACTION_TIME_TICK);
        time.addAction(Intent.ACTION_TIME_CHANGED);
        time.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(mTimeReceiver, time, Context.RECEIVER_EXPORTED);
        mClock.refreshTime();
        mEditor.invalidate();
    }

    @Override
    protected void onStop() {
        unregisterReceiver(mTimeReceiver);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        mExecutor.shutdown();
        mEditor.setScene(null, null, DepthClient.DEFAULT_FADE, DepthClient.DEFAULT_OPACITY);
        if (mScene != null) {
            mScene.recycleExcept(null);
            mScene = null;
        }
        super.onDestroy();
    }

    private void bindViews() {
        // The lock screen runs under the bars, light on dark.
        getWindow().setDecorFitsSystemWindows(false);
        final WindowInsetsController bars = getWindow().getInsetsController();
        if (bars != null) {
            bars.setSystemBarsAppearance(0,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }
        final View sheet = findViewById(R.id.depth_clock_sheet);
        final int margin = mUi.dp(12);
        sheet.setOnApplyWindowInsetsListener((view, insets) -> {
            final Insets inset = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            final ViewGroup.MarginLayoutParams lp =
                    (ViewGroup.MarginLayoutParams) view.getLayoutParams();
            if (lp.bottomMargin != margin + inset.bottom || lp.leftMargin != margin + inset.left
                    || lp.rightMargin != margin + inset.right) {
                lp.setMargins(margin + inset.left, margin, margin + inset.right,
                        margin + inset.bottom);
                view.setLayoutParams(lp);
            }
            return insets;
        });
        final GradientDrawable sheetBg = new GradientDrawable();
        sheetBg.setColor(ColorUtils.setAlphaComponent(mUi.tile, 0xF2));
        sheetBg.setCornerRadius(28 * mUi.density);
        sheetBg.setStroke(Math.round(mUi.density), 0x26FFFFFF);
        sheet.setBackground(sheetBg);

        mClock = new DepthClockView(this);
        mClock.setAccent(mUi.sceneAccent);
        mClock.refreshTime();
        mEditor = findViewById(R.id.depth_clock_editor);
        mEditor.setListener(this);
        mEditor.setClock(mClock);
        mEditor.setFraming(mFraming);
        mEditor.setAdjust(mAdjust[0], mAdjust[1], mAdjust[2]);
        mProgress = findViewById(R.id.depth_clock_progress);

        final TextView title = findViewById(R.id.depth_clock_title);
        title.setTypeface(Typeface.create(Typeface.DEFAULT, 750, false));
        title.setTextColor(mUi.text);
        final TextView cancel = findViewById(R.id.depth_clock_cancel);
        mUi.outlinePill(cancel, 40);
        cancel.setOnClickListener(v -> finish());
        final TextView done = findViewById(R.id.depth_clock_done);
        mUi.accentPill(done, 40);
        done.setCompoundDrawablesRelative(icon(R.drawable.remixer_ic_pulse_check, mUi.onAccent),
                null, null, null);
        done.setOnClickListener(v -> {
            save();
            finish();
        });

        final LinearLayout track = findViewById(R.id.depth_clock_layers);
        final GradientDrawable shape = new GradientDrawable();
        shape.setColor(mUi.track);
        shape.setStroke(Math.round(mUi.density), mUi.outline);
        shape.setCornerRadius(23 * mUi.density);
        track.setBackground(shape);
        final int[] labels = {R.string.depth_clock_behind, R.string.depth_framing_in_front};
        for (int i = 0; i < labels.length; i++) {
            final int framing = i == 1 ? DepthClockFace.FRAMING_IN_FRONT
                    : DepthClockFace.FRAMING_BEHIND;
            final TextView segment = mUi.pill(this, getString(labels[i]),
                    DepthUi.selected(mUi.accent, Color.TRANSPARENT), null,
                    DepthUi.selected(mUi.onAccent, mUi.muted), 38, 700);
            final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    mUi.dp(38), 1f);
            lp.setMarginStart(i == 0 ? 0 : mUi.dp(4));
            segment.setPadding(0, 0, 0, 0);
            segment.setOnClickListener(v -> {
                mFraming = framing;
                mEditor.setFraming(framing);
                sync();
            });
            segment.setAccessibilityDelegate(DepthUi.RADIO);
            track.addView(segment, lp);
            mLayers[i] = segment;
        }

        final TextView sizeLabel = findViewById(R.id.depth_clock_size_label);
        sizeLabel.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        sizeLabel.setTextColor(mUi.text);
        mSizeValue = findViewById(R.id.depth_clock_size_value);
        mSizeValue.setTextColor(mUi.muted);
        mSize = findViewById(R.id.depth_clock_size);
        mSize.setLabelFormatter(value -> getString(R.string.depth_percent, Math.round(value)));
        mSize.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                mEditor.resizeTo(Math.round(value), mAdjust[0], mAdjust[1], mAdjust[2]);
            }
        });

        mFit = findViewById(R.id.depth_clock_fit);
        mFit.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        mFit.setTextColor(DepthUi.enabled(mUi.accent, mUi.text & 0x61FFFFFF));
        mUi.setPillBackground(mFit,
                ColorStateList.valueOf(ColorUtils.setAlphaComponent(mUi.accent, 0x2E)), null, 40,
                mUi.ripple);
        mFit.setCompoundDrawablesRelative(icon(R.drawable.depth_ic_spark, mUi.accent), null,
                null, null);
        mFit.setOnClickListener(v -> {
            final Point frame = new Point();
            DepthScene.frame(this, mScene, frame);
            final int[] fit = DepthClockFit.fit(mArt, mScene != null ? mScene.wide : -1f,
                    frame.y / (float) frame.x);
            setAdjust(fit[0], fit[1], fit[2]);
        });
        final TextView reset = findViewById(R.id.depth_clock_reset);
        mUi.outlinePill(reset, 40);
        reset.setCompoundDrawablesRelative(icon(R.drawable.depth_ic_undo, mUi.text), null, null,
                null);
        reset.setOnClickListener(v -> setAdjust(DepthClockAdjust.DEFAULT_SIZE, 0, 0));
        sync();
    }

    /** The full-size wallpaper and subject, and the face as System UI draws it. */
    private void load() {
        final Context app = getApplicationContext();
        final Point frame = new Point();
        DepthScene.frame(this, null, frame);
        final float density = mUi.density;
        final int style = ownLayout() ? DepthFaces.SYSTEM : mStyle;
        mExecutor.execute(() -> {
            final DepthScene.Loaded loaded = DepthScene.load(app, null, frame.y, 0, density,
                    false);
            final DepthFaces.Art art = style > 0 ? DepthFaces.render(app, style, frame.x, 0)
                    : null;
            mHandler.post(() -> show(loaded, art));
        });
    }

    private void show(DepthScene.Loaded loaded, DepthFaces.Art art) {
        if (isDestroyed()) {
            loaded.recycle();
            return;
        }
        mScene = DepthScene.from(null, loaded);
        mArt = art;
        final ContentResolver resolver = getContentResolver();
        mEditor.setScene(mScene.wallpaper, mScene.subject,
                get(resolver, DepthClient.FADE, DepthClient.DEFAULT_FADE),
                get(resolver, DepthClient.OPACITY, DepthClient.DEFAULT_OPACITY));
        mEditor.setFace(art);
        mProgress.setVisibility(View.GONE);
        sync();
    }

    @Override
    public void onAdjusted(int size, int x, int y) {
        mAdjust = new int[] {size, x, y};
        sync();
    }

    private void setAdjust(int size, int x, int y) {
        mEditor.setAdjust(size, x, y);
        onAdjusted(size, x, y);
    }

    private boolean ownLayout() {
        return mFraming == DepthClockFace.FRAMING_STACKED
                || mFraming == DepthClockFace.FRAMING_FRAMED;
    }

    /** The sheet, after any change. */
    private void sync() {
        final boolean own = ownLayout();
        for (int i = 0; i < mLayers.length; i++) {
            mLayers[i].setEnabled(!own);
            mLayers[i].setSelected(!own && (i == 1)
                    == (mFraming == DepthClockFace.FRAMING_IN_FRONT));
        }
        if (Math.round(mSize.getValue()) != mAdjust[0]) {
            mSize.setValue(mAdjust[0]);
        }
        mSizeValue.setText(getString(R.string.depth_percent, mAdjust[0]));
        mFit.setEnabled(mArt != null && mScene != null && mScene.wide >= 0f);
        mEditor.setName(DepthFaces.name(this, mFraming == DepthClockFace.FRAMING_STACKED
                ? DepthFaces.STACKED : mFraming == DepthClockFace.FRAMING_FRAMED
                        ? DepthFaces.FRAMED : mStyle));
    }

    private void save() {
        final ContentResolver resolver = getContentResolver();
        put(resolver, DepthClient.FRAMING, mFraming);
        put(resolver, DepthClient.CLOCK_SIZE, mAdjust[0]);
        put(resolver, DepthClient.CLOCK_X, mAdjust[1]);
        put(resolver, DepthClient.CLOCK_Y, mAdjust[2]);
    }

    private Drawable icon(int res, int color) {
        final Drawable icon = getDrawable(res).mutate();
        final int size = mUi.dp(18);
        icon.setBounds(0, 0, size, size);
        icon.setTint(color);
        return icon;
    }

    private static int get(ContentResolver resolver, String key, int def) {
        return Settings.System.getIntForUser(resolver, key, def, UserHandle.USER_CURRENT);
    }

    private static void put(ContentResolver resolver, String key, int value) {
        Settings.System.putIntForUser(resolver, key, value, UserHandle.USER_CURRENT);
    }
}
