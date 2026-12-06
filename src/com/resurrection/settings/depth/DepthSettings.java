/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.animation.ValueAnimator;
import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.Point;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.preference.Preference;
import androidx.preference.TwoStatePreference;

import com.android.internal.logging.nano.MetricsProto.MetricsEvent;
import com.android.internal.util.rr.Utils;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.android.systemui.rr.depth.render.DepthClockAdjust;
import com.android.systemui.rr.depth.render.DepthClockFace;
import com.android.systemui.rr.depth.render.DepthClockView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.resurrection.settings.preferences.SystemSettingSeekBarPreference;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Depth wallpaper's page: the lock screen on a pinned stage, drawn by the renderer System UI
 * uses, and the options it reads. The subject itself belongs to System UI; this page asks for
 * it, opens the studio to change it, and only watches its id.
 */
public class DepthSettings extends SettingsPreferenceFragment {
    private static final String KEY_NOTICE = "depth_notice";
    private static final String KEY_EDIT = "depth_edit_subject";
    private static final String KEY_REMOVE = "depth_remove_subject";
    private static final String KEY_CLOCK = "depth_clock";
    private static final String KEY_ADJUST = "depth_adjust_clock";
    private static final String[] LOOK_KEYS = {DepthClient.ENABLED, DepthClient.FRAMING,
            DepthClient.PARALLAX, DepthClient.FADE, DepthClient.OPACITY, DepthClient.CLOCK_SIZE,
            DepthClient.CLOCK_X, DepthClient.CLOCK_Y};
    private static final int NO_PICK = Integer.MIN_VALUE;
    /** The fade band per step, in dp, as the lock screen draws it. */
    private static final float FADE_DP = 4.6f;
    private static final int MIN_OPACITY = 20;
    private static final int THUMB_DP = 56;
    private static final int STAGE_TEXT = 0xFFF0DEE0;
    private static final int STAGE_MUTED = 0xFFD6C1C4;
    private static final int STAGE_CHIP = 0x73000000;
    private static final int STAGE_RIPPLE = 0x33FFFFFF;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Random mRandom = new Random();
    private final ContentObserver mLookObserver = new ContentObserver(mHandler) {
        @Override
        public void onChange(boolean selfChange) {
            updateLook();
        }
    };
    private final ContentObserver mSubjectObserver = new ContentObserver(mHandler) {
        @Override
        public void onChange(boolean selfChange) {
            reload();
        }
    };
    private final BroadcastReceiver mWallpaperReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            reload();
        }
    };
    private final WallpaperManager.OnColorsChangedListener mColorsListener = (colors, which) -> {
        // The lock wallpaper alone changing sends no broadcast, only new colours.
        if ((which & WallpaperManager.FLAG_LOCK) != 0) {
            reload();
        }
    };
    private final BroadcastReceiver mTimeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (mClock != null && Intent.ACTION_TIMEZONE_CHANGED.equals(intent.getAction())) {
                mClock.setTimeZone(null);
            }
            tick();
        }
    };

    private ExecutorService mExecutor;
    private int mGeneration;
    private DepthScene mScene;
    /** Set once System UI has answered since the view was made. */
    private boolean mLoaded;
    private boolean mResumed;
    private DepthUi mUi;
    private DepthClockView mClock;
    private DepthStageView mStage;
    private DepthTilt mTilt;
    private DepthFaces mFaces;
    private TextView mStageFraming;
    private TextView mStageSize;
    private TextView mLive;
    private TextView mTiltLabel;
    private TextView mTiltLess;
    private TextView mTiltMore;
    private TextView mLegendClock;

    private DepthNoticePreference mNotice;
    private TwoStatePreference mEnabled;
    private DepthClockPreference mClockCard;
    private Preference mAdjust;
    private DepthSegmentsPreference mParallax;
    private SystemSettingSeekBarPreference mFade;
    private SystemSettingSeekBarPreference mOpacity;
    private Preference mEdit;
    private Preference mRemove;
    private int mFramingValue = DepthClient.DEFAULT_FRAMING;
    private int mStyle = DepthFaces.SYSTEM;
    private int mClockSize = DepthClockAdjust.DEFAULT_SIZE;
    private int mClockX;
    private int mClockY;
    /** A face picked before its picture came in, saved once it does; or NO_PICK. */
    private int mPendingStyle = NO_PICK;
    private int mPendingFraming;
    private boolean mPendingRestart;
    /** The page has been shown before, so the faces' look may have changed meanwhile. */
    private boolean mShown;
    private int mParallaxValue = DepthClient.DEFAULT_PARALLAX;
    /** The sliders' values, which follow a drag before it is saved. */
    private int mFadeValue = DepthClient.DEFAULT_FADE;
    private int mOpacityValue = DepthClient.DEFAULT_OPACITY;

    @Override
    public void onCreate(Bundle icicle) {
        super.onCreate(icicle);
        addPreferencesFromResource(R.xml.remixer_depth);
        mNotice = findPreference(KEY_NOTICE);
        mEnabled = findPreference(DepthClient.ENABLED);
        mClockCard = findPreference(KEY_CLOCK);
        mAdjust = findPreference(KEY_ADJUST);
        mParallax = findPreference(DepthClient.PARALLAX);
        mFade = findPreference(DepthClient.FADE);
        mOpacity = findPreference(DepthClient.OPACITY);
        mEdit = findPreference(KEY_EDIT);
        mRemove = findPreference(KEY_REMOVE);

        mClockCard.setListener(new DepthClockPreference.Listener() {
            @Override
            public void onEntryPicked(int entry) {
                pickEntry(entry);
            }

            @Override
            public void onLayerPicked(boolean inFront) {
                put(getContext().getContentResolver(), DepthClient.FRAMING,
                        inFront ? DepthClockFace.FRAMING_IN_FRONT : DepthClockFace.FRAMING_BEHIND);
                updateLook();
            }
        });
        mAdjust.setOnPreferenceClickListener(preference -> {
            startActivity(new Intent(getContext(), DepthClockActivity.class));
            return true;
        });
        mParallax.setOnPicked(this::updateLook);
        mFade.setShowSliderValue(true);
        mFade.setLabelFormater(value -> getString(R.string.depth_dp,
                Math.round(value * FADE_DP)));
        // Rows share slider holders, so a bind sets this listener's slider to another row's
        // value: only a drag counts. The summaries wait for the save, as a rebind mid-drag
        // would put the slider back.
        mFade.setExtraChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                mFadeValue = Math.round(value);
                pushLook();
            }
        });
        mOpacity.setShowSliderValue(true);
        mOpacity.setLabelFormater(value -> getString(R.string.depth_percent, Math.round(value)));
        mOpacity.setExtraChangeListener((slider, value, fromUser) -> {
            if (fromUser) {
                mOpacityValue = Math.round(value);
                pushLook();
            }
        });
        mEdit.setOnPreferenceClickListener(preference -> {
            startActivity(new Intent(getContext(), SubjectStudioActivity.class));
            return true;
        });
        mRemove.setOnPreferenceClickListener(preference -> {
            confirmRemove();
            return true;
        });
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        // The stage stays on screen while the options scroll under it.
        final View header = setPinnedHeaderView(R.layout.remixer_depth_stage);
        // Settings themes turn clipChildren off, which lets rows draw over the stage.
        final ViewGroup list = view.findViewById(android.R.id.list_container);
        if (list != null) {
            list.setClipChildren(true);
        }
        final Context context = getContext();
        mUi = new DepthUi(context);
        mExecutor = Executors.newSingleThreadExecutor();

        final View stage = header.findViewById(R.id.depth_stage);
        stage.setBackground(mUi.stage());
        stage.setClipToOutline(true);
        mClock = new DepthClockView(context);
        mClock.setAccent(mUi.sceneAccent);
        mClock.refreshTime();
        mStage = header.findViewById(R.id.depth_stage_view);
        mStage.setClock(mClock);
        mStage.setContentDescription(getString(R.string.depth_stage_description));
        mStage.setOnClickListener(v -> playWake());
        final Point frame = new Point();
        DepthScene.frame(context, null, frame);
        mFaces = new DepthFaces(context, Math.round(DepthStageView.screenHeightPx(context)
                * frame.x / (float) frame.y));
        mFaces.setListener(this::onFace);
        mClockCard.setFaces(mFaces);
        mClockCard.setScene(null, mClock);
        mAdjust.setIcon(icon(R.drawable.depth_ic_move, mUi.accent));
        mTilt = new DepthTilt(context, (x, y) -> {
            if (mStage != null) {
                mStage.setTilt(x, y);
            }
        });

        mStageFraming = header.findViewById(R.id.depth_stage_framing);
        stageChip(mStageFraming);
        mStageSize = header.findViewById(R.id.depth_stage_size);
        stageChip(mStageSize);
        mLive = header.findViewById(R.id.depth_stage_live);
        stageChip(mLive);
        final GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(mUi.sceneAccent);
        dot.setSize(mUi.dp(7), mUi.dp(7));
        mLive.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null);

        final ViewGroup legend = header.findViewById(R.id.depth_legend);
        mLegendClock = legendRow(legend, R.string.depth_legend_clock, true);
        legendRow(legend, R.string.depth_legend_subject, false).setText("0");
        legendRow(legend, R.string.depth_legend_wall, false).setText("0");
        final TextView unit = new TextView(context);
        unit.setText(R.string.depth_legend_unit);
        unit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        unit.setTextColor(STAGE_MUTED);
        final LinearLayout.LayoutParams unitLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        unitLp.topMargin = mUi.dp(2);
        legend.addView(unit, unitLp);

        final TextView remix = header.findViewById(R.id.depth_remix);
        mUi.accentPill(remix, 40);
        remix.setCompoundDrawablesRelative(icon(R.drawable.remixer_ic_shuffle, mUi.onAccent),
                null, null, null);
        remix.setOnClickListener(v -> remix());
        final TextView wake = header.findViewById(R.id.depth_wake);
        wake.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        wake.setTextColor(mUi.text);
        mUi.setPillBackground(wake, ColorStateList.valueOf(mUi.tile), null, 40, mUi.ripple);
        wake.setCompoundDrawablesRelative(icon(R.drawable.depth_ic_replay, mUi.text), null, null,
                null);
        wake.setOnClickListener(v -> playWake());

        final View stepper = header.findViewById(R.id.depth_tilt_stepper);
        final GradientDrawable stepperBg = new GradientDrawable();
        stepperBg.setColor(mUi.tile);
        stepperBg.setCornerRadius(20 * mUi.density);
        stepper.setBackground(stepperBg);
        mTiltLabel = header.findViewById(R.id.depth_tilt_label);
        mTiltLabel.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        mTiltLabel.setTextColor(mUi.text);
        mTiltLess = header.findViewById(R.id.depth_tilt_less);
        mTiltMore = header.findViewById(R.id.depth_tilt_more);
        for (TextView step : new TextView[] {mTiltLess, mTiltMore}) {
            step.setTextColor(DepthUi.enabled(mUi.text, mUi.text & 0x61FFFFFF));
            mUi.setPillBackground(step, ColorStateList.valueOf(0), null, 40, mUi.ripple);
        }
        mTiltLess.setOnClickListener(v -> stepTilt(-1));
        mTiltMore.setOnClickListener(v -> stepTilt(1));
        updateLook();
    }

    @Override
    public void onStart() {
        super.onStart();
        final Context context = getContext();
        final ContentResolver resolver = context.getContentResolver();
        for (String key : LOOK_KEYS) {
            resolver.registerContentObserver(Settings.System.getUriFor(key), false,
                    mLookObserver, UserHandle.USER_CURRENT);
        }
        resolver.registerContentObserver(Settings.Secure.getUriFor(
                Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_STYLE), false, mLookObserver,
                UserHandle.USER_CURRENT);
        resolver.registerContentObserver(Settings.System.getUriFor(DepthClient.SUBJECT_ID),
                false, mSubjectObserver, UserHandle.USER_CURRENT);
        context.registerReceiver(mWallpaperReceiver,
                new IntentFilter(Intent.ACTION_WALLPAPER_CHANGED), Context.RECEIVER_EXPORTED);
        final IntentFilter time = new IntentFilter(Intent.ACTION_TIME_TICK);
        time.addAction(Intent.ACTION_TIME_CHANGED);
        time.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        context.registerReceiver(mTimeReceiver, time, Context.RECEIVER_EXPORTED);
        final WallpaperManager wallpapers = context.getSystemService(WallpaperManager.class);
        if (wallpapers != null) {
            wallpapers.addOnColorsChangedListener(mColorsListener, mHandler);
        }
        if (mShown && mFaces != null) {
            // Back from elsewhere, maybe the Clock faces page: draw the faces again.
            mFaces.refresh();
            mClockCard.rebind();
        }
        mShown = true;
        tick();
        updateLook();
        reload();
    }

    @Override
    public void onResume() {
        super.onResume();
        mResumed = true;
        updateTilt();
        // Entries launched from XML get no title from SubSettingLauncher.
        getActivity().setTitle(R.string.depth_title);
    }

    @Override
    public void onPause() {
        mResumed = false;
        updateTilt();
        super.onPause();
    }

    @Override
    public void onStop() {
        final Context context = getContext();
        context.getContentResolver().unregisterContentObserver(mLookObserver);
        context.getContentResolver().unregisterContentObserver(mSubjectObserver);
        context.unregisterReceiver(mWallpaperReceiver);
        context.unregisterReceiver(mTimeReceiver);
        final WallpaperManager wallpapers = context.getSystemService(WallpaperManager.class);
        if (wallpapers != null) {
            wallpapers.removeOnColorsChangedListener(mColorsListener);
        }
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        // Loads still running finish into nothing and recycle what they decoded.
        mGeneration++;
        if (mExecutor != null) {
            mExecutor.shutdown();
            mExecutor = null;
        }
        if (mTilt != null) {
            mTilt.stop();
            mTilt = null;
        }
        if (mFaces != null) {
            mFaces.close();
            mFaces = null;
        }
        mPendingStyle = NO_PICK;
        mShown = false;
        mClockCard.setFaces(null);
        mClockCard.setScene(null, null);
        mEdit.setIcon(null);
        if (mStage != null) {
            mStage.setScene(null);
            mStage.setClock(null);
            mStage = null;
        }
        if (mScene != null) {
            mScene.recycleExcept(null);
            mScene = null;
        }
        mClock = null;
        mLoaded = false;
        super.onDestroyView();
    }

    /** Asks System UI for its state, and decodes the wallpaper and subject if they changed. */
    private void reload() {
        if (mExecutor == null || getContext() == null) {
            return;
        }
        final int generation = ++mGeneration;
        final Context app = getContext().getApplicationContext();
        final DepthScene current = mScene;
        final int screen = DepthStageView.screenHeightPx(app);
        final int thumb = mUi.dp(THUMB_DP);
        final float density = mUi.density;
        mExecutor.execute(() -> {
            final DepthScene.Loaded loaded = DepthScene.load(app, current, screen, thumb,
                    density);
            mHandler.post(() -> apply(generation, loaded));
        });
    }

    private void apply(int generation, DepthScene.Loaded loaded) {
        if (generation != mGeneration || mStage == null) {
            loaded.recycle();
            return;
        }
        final DepthScene old = mScene;
        final DepthScene scene = DepthScene.from(old, loaded);
        mScene = scene;
        mStage.setScene(scene);
        mClockCard.setScene(scene, mClock);
        // A new subject plays the wake once, so the change is seen.
        final boolean newSubject = mLoaded && scene.subject != null
                && (old == null || old.subjectId != scene.subjectId);
        mLoaded = true;
        updateState();
        if (old != null) {
            old.recycleExcept(scene);
        }
        if (newSubject) {
            playWake();
        }
    }

    /** The notice, the main switch and the subject rows, from what System UI holds. */
    private void updateState() {
        final Context context = getContext();
        final DepthScene scene = mScene;
        final DepthClient.State state = scene != null ? scene.state : null;
        final Runnable studio = () -> startActivity(new Intent(context,
                SubjectStudioActivity.class));
        if (state == null) {
            mNotice.show(getString(R.string.depth_notice_service_title),
                    getString(R.string.depth_error_service), getString(R.string.depth_retry),
                    this::reload);
        } else if (!state.supported) {
            mNotice.show(getString(R.string.depth_notice_unsupported_title),
                    getString(R.string.depth_error_unsupported), null, null);
        } else if (state.hasSubject && state.stale) {
            mNotice.show(getString(R.string.depth_notice_stale_title),
                    getString(R.string.depth_notice_stale), getString(R.string.depth_studio_title),
                    studio);
        } else if (!state.hasSubject) {
            mNotice.show(getString(R.string.depth_notice_none_title),
                    getString(R.string.depth_notice_none), getString(R.string.depth_studio_title),
                    studio);
        } else {
            mNotice.hide();
        }
        updateSwitch();
        mEdit.setEnabled(state != null && state.supported);
        mEdit.setSummary(state != null && state.hasSubject
                ? (state.stale ? R.string.depth_subject_stale : R.string.depth_subject_ready)
                : R.string.depth_subject_none);
        final Drawable thumb;
        if (scene != null && scene.thumb != null) {
            thumb = new BitmapDrawable(getResources(), scene.thumb);
        } else {
            thumb = icon(R.drawable.depth_ic_upload, mUi.muted);
        }
        mEdit.setIcon(thumb);
        mRemove.setVisible(state != null && state.hasSubject);
        mAdjust.setEnabled(state != null && state.supported);
    }

    /** Reads the saved options into the rows, the stage and the deck. */
    private void updateLook() {
        if (mStage == null) {
            return;
        }
        final ContentResolver resolver = getContext().getContentResolver();
        final int framing = get(resolver, DepthClient.FRAMING, DepthClient.DEFAULT_FRAMING);
        mFramingValue = framing >= DepthClockFace.FRAMING_BEHIND
                && framing <= DepthClockFace.FRAMING_IN_FRONT ? framing
                : DepthClient.DEFAULT_FRAMING;
        final int style = DepthFaces.current(getContext());
        mStyle = mFaces != null && style > 0 && style < mFaces.count() ? style
                : DepthFaces.SYSTEM;
        mClockSize = DepthClockAdjust.clampSize(get(resolver, DepthClient.CLOCK_SIZE,
                DepthClockAdjust.DEFAULT_SIZE));
        mClockX = DepthClockAdjust.clampX(get(resolver, DepthClient.CLOCK_X, 0));
        mClockY = DepthClockAdjust.clampY(get(resolver, DepthClient.CLOCK_Y, 0));
        mParallaxValue = DepthSegmentsPreference.value(getContext());
        mFadeValue = clamp(get(resolver, DepthClient.FADE, DepthClient.DEFAULT_FADE), 0, 100);
        mOpacityValue = clamp(get(resolver, DepthClient.OPACITY, DepthClient.DEFAULT_OPACITY),
                MIN_OPACITY, 100);
        mClockCard.setState(mFramingValue, mStyle, mClockSize, mClockX, mClockY);
        updateStageFace();
        mParallax.refresh();
        if (mFade.getValue() != mFadeValue) {
            mFade.setValue(mFadeValue);
        }
        if (mOpacity.getValue() != mOpacityValue) {
            mOpacity.setValue(mOpacityValue);
        }
        final boolean enabled = get(resolver, DepthClient.ENABLED, 0) != 0;
        if (mEnabled.isChecked() != enabled) {
            mEnabled.setChecked(enabled);
        }
        updateSwitch();
        showSliders();
        pushLook();
        final String level = getString(DepthSegmentsPreference.NAMES[mParallaxValue]);
        mTiltLabel.setText(getString(R.string.depth_tilt_stepper, level));
        mTiltLess.setEnabled(mParallaxValue > 0);
        mTiltMore.setEnabled(mParallaxValue < DepthSegmentsPreference.NAMES.length - 1);
        final int shift = DepthSegmentsPreference.SHIFT_DP[mParallaxValue];
        mLegendClock.setText(shift > 0 ? getString(R.string.depth_legend_shift, shift) : "0");
        mStageFraming.setText(stageName());
        mStageSize.setText(getString(R.string.depth_percent, mClockSize));
        mAdjust.setSummary(adjustHint());
        updateTilt();
    }

    /** The lock screen's own face on the stage, when the depth layout doesn't draw one. */
    private void updateStageFace() {
        final boolean face = mStyle > 0 && mFaces != null
                && mFramingValue != DepthClockFace.FRAMING_STACKED
                && mFramingValue != DepthClockFace.FRAMING_FRAMED;
        if (face) {
            mFaces.request(mStyle);
        }
        mStage.setFace(face ? mFaces.get(mStyle) : null);
        mStage.setAdjust(mClockSize, mClockX, mClockY);
    }

    private void onFace(int style) {
        if (mStage == null) {
            return;
        }
        mClockCard.onFace(style);
        if (style == mStyle) {
            updateStageFace();
        }
        if (style == mPendingStyle) {
            mPendingStyle = NO_PICK;
            saveEntry(style, mPendingFraming, mPendingRestart);
        }
    }

    /** A card in the Clock deck: a depth layout, or a lock screen face behind or in front. */
    private void pickEntry(int entry) {
        final Context context = getContext();
        final ContentResolver resolver = context.getContentResolver();
        mPendingStyle = NO_PICK;
        if (entry == DepthFaces.STACKED || entry == DepthFaces.FRAMED) {
            put(resolver, DepthClient.FRAMING, entry == DepthFaces.STACKED
                    ? DepthClockFace.FRAMING_STACKED : DepthClockFace.FRAMING_FRAMED);
            putAdjust(resolver, new int[] {DepthClockAdjust.DEFAULT_SIZE, 0, 0});
            updateLook();
            return;
        }
        final int framing = mFramingValue == DepthClockFace.FRAMING_IN_FRONT
                ? DepthClockFace.FRAMING_IN_FRONT : DepthClockFace.FRAMING_BEHIND;
        final int current = DepthFaces.current(context);
        if (entry != current && (current == DepthFaces.SYSTEM) != (entry == DepthFaces.SYSTEM)) {
            // The lock screen sets custom faces up when System UI starts.
            dialog()
                    .setTitle(R.string.clock_faces_restart_title)
                    .setMessage(R.string.clock_faces_restart_message)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.clock_faces_restart,
                            (dialog, which) -> pickFace(entry, framing, true))
                    .show();
        } else {
            pickFace(entry, framing, false);
        }
    }

    /** Saves a face once its picture is in, so it can be fitted to the subject. */
    private void pickFace(int style, int framing, boolean restart) {
        if (mFaces != null && style > 0 && mFaces.get(style) == null && !mFaces.missing(style)) {
            mPendingStyle = style;
            mPendingFraming = framing;
            mPendingRestart = restart;
            mFaces.request(style);
            return;
        }
        saveEntry(style, framing, restart);
    }

    private void saveEntry(int style, int framing, boolean restart) {
        final Context context = getContext();
        final ContentResolver resolver = context.getContentResolver();
        put(resolver, DepthClient.FRAMING, framing);
        putAdjust(resolver, fit(style));
        if (style != DepthFaces.current(context)) {
            DepthFaces.put(context, style);
        }
        if (restart) {
            Utils.restartSystemUI();
        }
        updateLook();
    }

    /** Fit to subject for {@code style}; the face as it is without a picture or a subject. */
    private int[] fit(int style) {
        final DepthFaces.Art art = mFaces != null ? mFaces.get(style) : null;
        final Point frame = new Point();
        DepthScene.frame(getContext(), mScene, frame);
        return DepthClockFit.fit(art, mScene != null ? mScene.wide : -1f,
                frame.y / (float) frame.x);
    }

    private static void putAdjust(ContentResolver resolver, int[] adjust) {
        put(resolver, DepthClient.CLOCK_SIZE, adjust[0]);
        put(resolver, DepthClient.CLOCK_X, adjust[1]);
        put(resolver, DepthClient.CLOCK_Y, adjust[2]);
    }

    /** The stage's name chip: the face, and where it sits when that isn't behind. */
    private CharSequence stageName() {
        final int entry = mClockCard.selectedEntry();
        final CharSequence name = mFaces != null ? mFaces.name(entry) : "";
        return mFramingValue == DepthClockFace.FRAMING_IN_FRONT
                ? getString(R.string.depth_stage_in_front, name) : name;
    }

    /** The Adjust clock row's summary: the size, and how far the clock moved in dp. */
    private CharSequence adjustHint() {
        if (DepthClockAdjust.isIdentity(mClockSize, mClockX, mClockY)) {
            return getString(R.string.depth_adjust_none);
        }
        final Point frame = new Point();
        DepthScene.frame(getContext(), mScene, frame);
        final float widthDp = frame.x / mUi.density;
        final int down = Math.round(mClockY * widthDp / 1000f);
        final int right = Math.round(mClockX * widthDp / 1000f);
        final List<String> parts = new ArrayList<>();
        parts.add(getString(R.string.depth_percent, mClockSize));
        if (down != 0) {
            parts.add(getString(down > 0 ? R.string.depth_adjust_down : R.string.depth_adjust_up,
                    Math.abs(down)));
        }
        if (right != 0) {
            parts.add(getString(right > 0 ? R.string.depth_adjust_right
                    : R.string.depth_adjust_left, Math.abs(right)));
        }
        return String.join(getString(R.string.depth_adjust_separator), parts);
    }

    /** It can always be turned off; on only with a subject cut for this wallpaper. */
    private void updateSwitch() {
        final DepthClient.State state = mScene != null ? mScene.state : null;
        mEnabled.setEnabled(mEnabled.isChecked() || (state != null && state.usable()));
    }

    private void pushLook() {
        if (mStage == null) {
            return;
        }
        mStage.setLook(mFramingValue, mFadeValue, mOpacityValue);
        mStage.setParallax(mParallaxValue);
        mClockCard.setLook(mFadeValue, mOpacityValue);
    }

    private void showSliders() {
        mFade.setSummary(mFadeValue > 0
                ? getString(R.string.depth_fade_summary, Math.round(mFadeValue * FADE_DP))
                : getString(R.string.depth_fade_off));
        mOpacity.setSummary(getString(R.string.depth_opacity_summary, mOpacityValue));
    }

    /** Runs the gyro only while the page shows, tilt is on, and motion is allowed. */
    private void updateTilt() {
        if (mTilt == null) {
            return;
        }
        final PowerManager power = getContext().getSystemService(PowerManager.class);
        final boolean run = mResumed && mParallaxValue > 0 && mTilt.isAvailable()
                && ValueAnimator.areAnimatorsEnabled()
                && (power == null || !power.isPowerSaveMode());
        if (run) {
            mTilt.start();
        } else {
            mTilt.stop();
        }
        mLive.setVisibility(mTilt.isRunning() ? View.VISIBLE : View.GONE);
    }

    private void tick() {
        if (mClock == null) {
            return;
        }
        mClock.refreshTime();
        mStage.invalidate();
        mClockCard.invalidateThumbs();
    }

    private void playWake() {
        if (mStage != null) {
            mStage.playWake(get(getContext().getContentResolver(), DepthClient.AOD_REVEAL, 1)
                    != 0);
        }
    }

    /**
     * A random framing, never In front, with a random tilt and fade. The clock is fitted again:
     * the depth layouts sit where they're drawn, the user's face fits the subject.
     */
    private void remix() {
        int framing;
        int parallax;
        int fade;
        do {
            framing = mRandom.nextInt(3);
            parallax = mRandom.nextInt(DepthSegmentsPreference.NAMES.length);
            fade = 10 + 5 * mRandom.nextInt(11);
        } while (framing == mFramingValue && parallax == mParallaxValue && fade == mFadeValue);
        final ContentResolver resolver = getContext().getContentResolver();
        put(resolver, DepthClient.FRAMING, framing);
        put(resolver, DepthClient.PARALLAX, parallax);
        put(resolver, DepthClient.FADE, fade);
        putAdjust(resolver, framing == DepthClockFace.FRAMING_BEHIND ? fit(mStyle)
                : new int[] {DepthClockAdjust.DEFAULT_SIZE, 0, 0});
        updateLook();
    }

    private void stepTilt(int step) {
        DepthSegmentsPreference.put(getContext(), mParallaxValue + step);
        updateLook();
    }

    /** Settings' theme has none of Material 3's colours, so the dialog brings its own. */
    private MaterialAlertDialogBuilder dialog() {
        return new MaterialAlertDialogBuilder(new ContextThemeWrapper(getContext(),
                com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight),
                R.style.ThemeOverlay_Remixer_AlertDialog);
    }

    private void confirmRemove() {
        dialog()
                .setTitle(R.string.depth_remove_title)
                .setMessage(R.string.depth_remove_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.depth_remove, (dialog, which) -> removeSubject())
                .show();
    }

    private void removeSubject() {
        if (mExecutor == null) {
            return;
        }
        final Context app = getContext().getApplicationContext();
        put(app.getContentResolver(), DepthClient.ENABLED, 0);
        mExecutor.execute(() -> {
            final DepthClient.State state = DepthClient.clear(app);
            mHandler.post(() -> {
                if (mStage == null) {
                    return;
                }
                if (state == null) {
                    Toast.makeText(app, R.string.depth_error_service, Toast.LENGTH_SHORT).show();
                }
                reload();
            });
        });
    }

    /** A dark pill over the stage's photo. */
    private void stageChip(TextView chip) {
        chip.setTypeface(Typeface.create(Typeface.DEFAULT, 700, false));
        chip.setTextColor(STAGE_TEXT);
        mUi.setPillBackground(chip, ColorStateList.valueOf(STAGE_CHIP), null, 28, STAGE_RIPPLE);
    }

    /** A legend row: an accent dot, the layer's name and how far it moves. */
    private TextView legendRow(ViewGroup legend, int label, boolean accent) {
        final Context context = getContext();
        final LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final TextView name = new TextView(context);
        name.setText(label);
        name.setAllCaps(true);
        name.setLetterSpacing(0.08f);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        name.setTypeface(Typeface.create(Typeface.DEFAULT, 700, false));
        name.setTextColor(STAGE_TEXT);
        final GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(accent ? mUi.sceneAccent : (mUi.sceneAccent & 0x00FFFFFF) | 0x80000000);
        dot.setSize(mUi.dp(6), mUi.dp(6));
        name.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null);
        name.setCompoundDrawablePadding(mUi.dp(6));
        row.addView(name, new LinearLayout.LayoutParams(mUi.dp(60),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        final TextView value = new TextView(context);
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        value.setTypeface(Typeface.create(Typeface.DEFAULT, 700, false));
        value.setTextColor(STAGE_TEXT);
        value.setGravity(Gravity.END);
        value.setMinWidth(mUi.dp(20));
        row.addView(value, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        legend.addView(row);
        return value;
    }

    private Drawable icon(int res, int color) {
        final Drawable icon = getContext().getDrawable(res).mutate();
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

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    @Override
    public int getMetricsCategory() {
        return MetricsEvent.VIEW_UNKNOWN;
    }
}
