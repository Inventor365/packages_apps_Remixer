/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.resurrection.settings;

import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.InputFilter;
import android.util.LruCache;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.android.internal.util.rr.Utils;
import com.android.settings.R;
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;

import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.FormatStyle;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Lock screen clock faces: a stage showing the picked face on the lock screen wallpaper, a strip
 * of every face, and the look settings. SystemUI's ClockStyle reads the same Settings.Secure
 * names and its ClockFacePreviewProvider draws the previews.
 */
public class ClockFaceActivity extends CollapsingToolbarBaseActivity {
    private static final String AUTHORITY = "com.android.systemui.clockfaces";
    private static final String METHOD_RENDER = "render";
    private static final String EXTRA_STYLE = "style";
    private static final String EXTRA_WIDTH = "width";
    private static final String EXTRA_HEIGHT_FRACTION = "height_fraction";
    private static final String EXTRA_DOZING = "dozing";
    private static final String EXTRA_GIVE_WAY = "give_way";
    private static final String EXTRA_PNG = "png";
    private static final String EXTRA_AOD = "aod";
    private static final String STATE_SELECTED = "selected";

    // Part of the lock screen shown, from the top: the clock and what sits under it.
    private static final float REGION = 0.62f;
    private static final float GRID_DEPTH_IN_WIDTHS = 1.82f;
    /** The stage's width against the screen's, and while the options scroll. */
    private static final float STAGE_SCALE = 0.72f;
    private static final float STAGE_COMPACT = 0.42f;

    private static final String KEY_STYLE = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_STYLE;
    private static final String KEY_AOD_STYLE = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_AOD_STYLE;
    private static final String KEY_COLOR_MODE = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_COLOR_MODE;
    private static final String KEY_CUSTOM_COLOR =
            Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_CUSTOM_COLOR;
    private static final String KEY_OPACITY = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_OPACITY;
    private static final String KEY_TOP = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_MARGIN_TOP;
    private static final String KEY_START = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_MARGIN_START;
    private static final String KEY_SIZE = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_SIZE;
    private static final String KEY_GRID = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_GRID;
    private static final String KEY_GIVE_WAY = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_GIVE_WAY;
    private static final String KEY_GIVE_WAY_SIZE =
            Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_GIVE_WAY_SIZE;
    private static final String KEY_AOD_ANIM = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_AOD_ANIM;
    private static final String KEY_ALBUM_ART =
            Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_ALBUM_ART_COLOR;
    private static final String KEY_WOBBLE =
            Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_WOBBLE_ON_CHARGE;
    private static final String KEY_GRADIENT =
            Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_GRADIENT_ENABLED;
    private static final String KEY_GRADIENT_START =
            Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_GRADIENT_COLOR_START;
    private static final String KEY_GRADIENT_END =
            Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_GRADIENT_COLOR_END;
    private static final String KEY_HUE = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_HUE;
    private static final String KEY_HUE_BRIGHTNESS =
            Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_HUE_BRIGHTNESS;
    private static final String KEY_WEIGHT = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_WEIGHT;
    private static final String KEY_INFO = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_INFO_MODE;
    private static final String KEY_INFO_TEXT = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_INFO_TEXT;
    private static final String KEY_INFO_LABEL =
            Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_INFO_LABEL;
    private static final String KEY_INFO_DATE = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_INFO_DATE;

    // ClockStyle's color modes.
    private static final String MODE_DEFAULT = "default";
    private static final String MODE_ACCENT = "accent";
    private static final String MODE_CUSTOM = "custom";
    private static final String MODE_HUE = "hue";

    private static final int COLOR_DEFAULT = 0;
    private static final int COLOR_ACCENT = 1;
    private static final int COLOR_CUSTOM = 2;
    private static final int COLOR_ALBUM = 3;
    private static final int COLOR_GRADIENT = 4;
    private static final int COLOR_HUE = 5;
    private static final int[] COLOR_CHIPS = {R.id.clock_color_default, R.id.clock_color_accent,
            R.id.clock_color_custom, R.id.clock_color_album, R.id.clock_color_gradient,
            R.id.clock_color_hue};

    private static final int[] HUES = {360, 330, 300, 270, 240, 210, 180, 150, 120, 90, 60, 30};
    private static final int DEFAULT_HUE = 210;
    private static final int DEFAULT_BRIGHTNESS = 50;
    static final int DEFAULT_GIVE_WAY_SIZE = 75;

    private static final int INFO_OFF = 0;
    private static final int INFO_OWN = 1;
    private static final int INFO_COUNTDOWN = 2;
    private static final int[] INFO_CHIPS = {R.id.clock_info_off, R.id.clock_info_own,
            R.id.clock_info_countdown};
    private static final int INFO_MAX_LENGTH = 40;

    private static final int[] SWATCHES = {0xFFE02437, 0xFFFF7A1A, 0xFF3DDC84, 0xFF1EC8C8,
            0xFF3D8BFF, 0xFF8C5CFF, 0xFFFF4FA3, 0xFFFFFFFF};
    // Start and end of each gradient preset; the first is ClockStyle's default.
    private static final int[][] GRADIENTS = {{0xFF00E5FF, 0xFFFF2DAA},
            {0xFFE02437, 0xFFFF9A3D}, {0xFFFF5F6D, 0xFFFFC371}, {0xFF3D8BFF, 0xFF8C5CFF},
            {0xFF3DDC84, 0xFF1EC8C8}, {0xFFFFFFFF, 0xFF9AA0A6}};

    // Faces that ignore the color settings or the horizontal offset, as in ClockStyle.
    private static final Set<Integer> NO_COLOR = Set.of(1, 2, 25, 26);
    private static final Set<Integer> NO_HORIZONTAL = Set.of(45, 73, 74);

    private static final String GRID_SIZE = "size";
    private static final String GRID_COLUMN = "col";
    private static final String GRID_TYPEFACE = "face";
    private static final int GRID_COLUMNS = 4;
    private static final String[] TYPEFACES = {"sans", "rounded", "stencil", "serif", "slab",
            "playfair", "bodoni", "round", "square"};
    private static final String[] STRETCH = {"round", "square"};
    private static final String[] CLASSIC = {"sans", "rounded", "stencil", "serif", "slab"};
    private static final String[] CONTRAST = {"playfair", "bodoni"};
    private static final String[] WIDE_SIZES = {"4x2", "4x3", "4x4", "4x5", "4x6", "3x2", "3x3",
            "3x4"};
    private static final String[] TALL_SIZES = {"2x4", "2x5", "2x6", "3x5", "3x6", "4x5", "4x6"};

    private record GridFace(int style, String id, int description, String[] sizes, String size,
            int column, String[] typefaces, String typeface) {
    }

    private static final GridFace[] GRID_FACES = {
            new GridFace(104, "tower", R.string.clock_faces_grid_tower, WIDE_SIZES, "4x4", 0,
                    STRETCH, "round"),
            new GridFace(105, "pillar", R.string.clock_faces_grid_pillar, TALL_SIZES, "2x4", 0,
                    STRETCH, "round"),
            new GridFace(106, "stagger", R.string.clock_faces_grid_stagger, TALL_SIZES, "2x5", 0,
                    STRETCH, "round"),
            new GridFace(107, "block", R.string.clock_faces_grid_block, WIDE_SIZES, "4x4", 0,
                    STRETCH, "square"),
            new GridFace(97, "gala", R.string.clock_faces_grid_gala,
                    new String[] {"4x4", "4x5", "4x6"}, "4x4", 0, CONTRAST, "playfair"),
            new GridFace(98, "column", R.string.clock_faces_grid_column,
                    new String[] {"2x4", "2x5", "2x6"}, "2x6", 1, CONTRAST, "playfair"),
            new GridFace(99, "marquee", R.string.clock_faces_grid_marquee,
                    new String[] {"4x2"}, "4x2", 0, CLASSIC, "sans"),
            new GridFace(100, "ledger", R.string.clock_faces_grid_ledger,
                    new String[] {"3x2"}, "3x2", 0, CLASSIC, "sans"),
            new GridFace(101, "stack", R.string.clock_faces_grid_stack,
                    new String[] {"2x3"}, "2x3", 0, CLASSIC, "sans"),
            new GridFace(102, "ticker", R.string.clock_faces_grid_ticker,
                    new String[] {"4x1"}, "4x1", 0, CLASSIC, "stencil"),
            new GridFace(103, "card", R.string.clock_faces_grid_card,
                    new String[] {"2x2"}, "2x2", 0, CLASSIC, "stencil"),
    };

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private final LruCache<Integer, Bitmap> mThumbs = new LruCache<>(24 * 1024 * 1024) {
        @Override
        protected int sizeOf(Integer key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private final Set<Integer> mWantedThumbs = new HashSet<>();
    private final Set<Integer> mLoadingThumbs = new HashSet<>();
    private final Runnable mLookChanged = this::onLookChanged;
    private final Runnable mPreviewGiveWay = this::previewGiveWay;

    private String[] mNames;
    private boolean mAod;
    private int mLockStyle;
    private int mApplied;
    private int mSelected;
    private int mStageGeneration;
    private float mStageScale = 1f;
    private float mStageTarget = 1f;
    private ValueAnimator mStageAnimator;
    private int mThumbGeneration;
    private boolean mGuard;
    private boolean mTracking;
    private boolean mGiveWayTouched;
    private volatile boolean mPreviewFailed;
    private int mScreenWidth;
    private int mScreenHeight;
    private int mRegionHeight;
    private float mGridRegion;
    private Bitmap mWallpaper;
    private Bitmap mGridWallpaper;
    private int[] mFaces;

    private MaterialCardView mStageCard;
    private FrameLayout mStage;
    private ImageView mStageWallpaper;
    private ImageView mStageFace;
    private TextView mStageMessage;
    private ProgressBar mStageProgress;
    private TextView mName;
    private TextView mPosition;
    private MaterialButton mApply;
    private FaceAdapter mAdapter;
    private FaceAdapter mGridAdapter;
    private RecyclerView mStrip;
    private RecyclerView mGridStrip;
    private View mLook;
    private ChipGroup mColorGroup;
    private TextView mColorHint;
    private LinearLayout mSwatches;
    private View mHue;
    private LinearLayout[] mHueRows;
    private TextView mBrightnessLabel;
    private TextView mWeightLabel;
    private View mWeightHint;
    private TextView mSizeLabel;
    private TextView mTopLabel;
    private TextView mStartLabel;
    private TextView mOpacityLabel;
    private Slider mSizeSlider;
    private Slider mStartSlider;
    private View mGiveWaySizeRow;
    private TextView mGiveWaySizeLabel;
    private Slider mGiveWaySize;
    private View mGiveWayGrid;
    private View mGridTypeface;
    private ChipGroup mGridTypefaces;
    private View mGridSize;
    private ChipGroup mGridSizes;
    private View mGridPositionLabel;
    private ChipGroup mGridPositions;
    private View mInfoTextRow;
    private View mInfoLabelRow;
    private View mInfoDateRow;

    /** Name of the applied face, for the Remixer entry summary. */
    public static String currentName(Context context) {
        String[] names = context.getResources().getStringArray(R.array.clock_face_names);
        int style = Settings.Secure.getIntForUser(context.getContentResolver(), KEY_STYLE, 0,
                UserHandle.USER_CURRENT);
        return style >= 0 && style < names.length ? names[style] : names[0];
    }

    public static Intent aodIntent(Context context) {
        return new Intent(context, ClockFaceActivity.class).putExtra(EXTRA_AOD, true);
    }

    public static String currentAodName(Context context) {
        String[] names = context.getResources().getStringArray(R.array.clock_face_names);
        int lock = Settings.Secure.getIntForUser(context.getContentResolver(), KEY_STYLE, 0,
                UserHandle.USER_CURRENT);
        if (lock == 0) {
            return context.getString(R.string.clock_faces_aod_system);
        }
        int aod = Settings.Secure.getIntForUser(context.getContentResolver(), KEY_AOD_STYLE, 0,
                UserHandle.USER_CURRENT);
        return aod > 0 && aod < names.length ? names[aod]
                : context.getString(R.string.clock_faces_aod_same);
    }

    static int hueColor(Context context) {
        int hue = Settings.Secure.getIntForUser(context.getContentResolver(), KEY_HUE,
                DEFAULT_HUE, UserHandle.USER_CURRENT);
        int brightness = Settings.Secure.getIntForUser(context.getContentResolver(),
                KEY_HUE_BRIGHTNESS, DEFAULT_BRIGHTNESS, UserHandle.USER_CURRENT);
        float lightness = Math.max(0, Math.min(100, brightness)) / 100f;
        return ColorUtils.HSLToColor(new float[] {Math.max(0, Math.min(360, hue)),
                0.7f + 0.3f * lightness, lightness});
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mAod = getIntent().getBooleanExtra(EXTRA_AOD, false);
        setContentView(R.layout.remixer_clock_faces);
        setTitle(mAod ? R.string.clock_faces_aod_title : R.string.remixer_clock_faces);
        mNames = getResources().getStringArray(R.array.clock_face_names);
        mLockStyle = clampStyle(getInt(KEY_STYLE, 0));
        mApplied = clampStyle(getInt(mAod ? KEY_AOD_STYLE : KEY_STYLE, 0));
        mSelected = savedInstanceState != null
                ? clampStyle(savedInstanceState.getInt(STATE_SELECTED, mApplied)) : mApplied;

        Rect bounds = getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
        mScreenWidth = bounds.width();
        mScreenHeight = bounds.height();
        mRegionHeight = Math.round(bounds.height() * REGION);
        mGridRegion = Math.min(1f, GRID_DEPTH_IN_WIDTHS * bounds.width() / bounds.height());
        mFaces = new int[mNames.length - GRID_FACES.length];
        for (int style = 0, i = 0; style < mNames.length; style++) {
            if (gridFace(style) == null) {
                mFaces[i++] = style;
            }
        }

        mStageCard = findViewById(R.id.clock_stage_card);
        mStage = findViewById(R.id.clock_stage);
        mStageWallpaper = findViewById(R.id.clock_stage_wallpaper);
        mStageFace = findViewById(R.id.clock_stage_face);
        mStageMessage = findViewById(R.id.clock_stage_message);
        mStageProgress = findViewById(R.id.clock_stage_progress);
        mName = findViewById(R.id.clock_face_name);
        mPosition = findViewById(R.id.clock_face_position);
        mApply = findViewById(R.id.clock_face_apply);
        mStrip = findViewById(R.id.clock_face_strip);
        mGridStrip = findViewById(R.id.clock_grid_strip);
        mLook = findViewById(R.id.clock_look);
        mColorGroup = findViewById(R.id.clock_color_mode);
        mColorHint = findViewById(R.id.clock_color_hint);
        mSwatches = findViewById(R.id.clock_swatches);
        mHue = findViewById(R.id.clock_hue);
        mHueRows = new LinearLayout[] {findViewById(R.id.clock_hue_swatches),
                findViewById(R.id.clock_hue_swatches_more)};
        mBrightnessLabel = findViewById(R.id.clock_brightness_label);
        mWeightLabel = findViewById(R.id.clock_weight_label);
        mWeightHint = findViewById(R.id.clock_weight_hint);
        mSizeLabel = findViewById(R.id.clock_size_label);
        mTopLabel = findViewById(R.id.clock_top_label);
        mStartLabel = findViewById(R.id.clock_start_label);
        mOpacityLabel = findViewById(R.id.clock_opacity_label);
        mSizeSlider = findViewById(R.id.clock_size);
        mStartSlider = findViewById(R.id.clock_start);
        mGiveWaySizeRow = findViewById(R.id.clock_give_way_size_row);
        mGiveWaySizeLabel = findViewById(R.id.clock_give_way_size_label);
        mGiveWaySize = findViewById(R.id.clock_give_way_size);
        mGiveWayGrid = findViewById(R.id.clock_give_way_grid);
        mGridTypeface = findViewById(R.id.clock_grid_typeface);
        mGridTypefaces = findViewById(R.id.clock_grid_typefaces);
        mGridSize = findViewById(R.id.clock_grid_size);
        mGridSizes = findViewById(R.id.clock_grid_sizes);
        mGridPositionLabel = findViewById(R.id.clock_grid_position_label);
        mGridPositions = findViewById(R.id.clock_grid_positions);
        mInfoTextRow = findViewById(R.id.clock_info_text_row);
        mInfoLabelRow = findViewById(R.id.clock_info_label_row);
        mInfoDateRow = findViewById(R.id.clock_info_date_row);

        // The stage keeps the lock screen's proportions.
        mStageCard.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int height = Math.round((r - l) * (float) mRegionHeight / mScreenWidth);
            ViewGroup.LayoutParams lp = mStage.getLayoutParams();
            if (r > l && lp.height != height) {
                lp.height = height;
                mStage.post(() -> mStage.setLayoutParams(lp));
            }
        });

        // The stage starts smaller than the screen and shrinks further while the options scroll.
        findViewById(R.id.clock_root).post(() -> {
            mStageTarget = STAGE_SCALE;
            applyStageScale(STAGE_SCALE);
        });
        ((NestedScrollView) findViewById(R.id.clock_scroll)).setOnScrollChangeListener(
                (NestedScrollView.OnScrollChangeListener) (v, x, y, oldX, oldY) -> {
                    if (y > dp(24)) {
                        animateStage(STAGE_COMPACT);
                    } else if (y == 0) {
                        animateStage(STAGE_SCALE);
                    }
                });

        mApply.setOnClickListener(v -> apply());

        mAdapter = new FaceAdapter(mFaces, false);
        mStrip.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL,
                false));
        mStrip.setAdapter(mAdapter);
        int[] grid = new int[GRID_FACES.length];
        for (int i = 0; i < grid.length; i++) {
            grid[i] = GRID_FACES[i].style();
        }
        mGridAdapter = new FaceAdapter(grid, true);
        mGridStrip.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL,
                false));
        mGridStrip.setAdapter(mGridAdapter);
        if (gridFace(mSelected) != null) {
            mGridStrip.scrollToPosition(mGridAdapter.positionOf(mSelected));
        } else {
            mStrip.scrollToPosition(Math.max(0, mAdapter.positionOf(mSelected) - 1));
        }

        mColorGroup.check(COLOR_CHIPS[readColorChoice()]);
        mColorGroup.setOnCheckedStateChangeListener((group, ids) -> {
            if (mGuard || ids.isEmpty()) {
                return;
            }
            int choice = indexOf(COLOR_CHIPS, ids.get(0));
            if (choice != readColorChoice()) {
                writeColorChoice(choice);
            }
            updateColorViews();
            lookChanged();
        });

        bindSlider(mSizeSlider, KEY_SIZE, getInt(KEY_SIZE, 100), value ->
                mSizeLabel.setText(getString(R.string.clock_faces_size_value, value)));
        bindSlider(findViewById(R.id.clock_top), KEY_TOP, getInt(KEY_TOP, 15), value ->
                mTopLabel.setText(getString(R.string.clock_faces_top_value, value)));
        bindSlider(mStartSlider, KEY_START, getInt(KEY_START, 0), this::updateStartLabel);
        bindSlider(findViewById(R.id.clock_opacity), KEY_OPACITY, getInt(KEY_OPACITY, 100),
                value -> mOpacityLabel.setText(getString(R.string.clock_faces_opacity_value,
                        value)));
        resetTo(mSizeLabel, mSizeSlider, KEY_SIZE, 100);
        resetTo(mTopLabel, findViewById(R.id.clock_top), KEY_TOP, 15);
        resetTo(mStartLabel, mStartSlider, KEY_START, 0);
        resetTo(mOpacityLabel, findViewById(R.id.clock_opacity), KEY_OPACITY, 100);
        bindSlider(findViewById(R.id.clock_brightness), KEY_HUE_BRIGHTNESS,
                getInt(KEY_HUE_BRIGHTNESS, DEFAULT_BRIGHTNESS),
                value -> mBrightnessLabel.setText(getString(R.string.clock_faces_brightness_value,
                        value)));
        resetTo(mBrightnessLabel, findViewById(R.id.clock_brightness), KEY_HUE_BRIGHTNESS,
                DEFAULT_BRIGHTNESS);
        bindSlider(findViewById(R.id.clock_weight), KEY_WEIGHT, getInt(KEY_WEIGHT, 0),
                this::updateWeightLabel);
        resetTo(mWeightLabel, findViewById(R.id.clock_weight), KEY_WEIGHT, 0);

        ChipGroup infoGroup = findViewById(R.id.clock_info_mode);
        infoGroup.check(INFO_CHIPS[readInfoMode()]);
        infoGroup.setOnCheckedStateChangeListener((group, ids) -> {
            if (ids.isEmpty()) {
                return;
            }
            int mode = indexOf(INFO_CHIPS, ids.get(0));
            if (mode != readInfoMode() && putInt(KEY_INFO, mode)) {
                lookChanged();
            }
            updateInfoViews();
        });
        bindValueRow(mInfoTextRow, R.string.clock_faces_info_text,
                () -> editInfo(KEY_INFO_TEXT, R.string.clock_faces_info_text));
        bindValueRow(mInfoLabelRow, R.string.clock_faces_info_label,
                () -> editInfo(KEY_INFO_LABEL, R.string.clock_faces_info_label));
        bindValueRow(mInfoDateRow, R.string.clock_faces_info_date, this::pickDate);
        updateInfoViews();

        bindSwitchRow(findViewById(R.id.clock_wobble_row), R.string.clock_faces_wobble,
                R.string.clock_faces_wobble_summary, KEY_WOBBLE, 1, null);
        bindSwitchRow(findViewById(R.id.clock_aod_row), R.string.clock_faces_aod_anim,
                R.string.clock_faces_aod_anim_summary, KEY_AOD_ANIM, 1, null);
        bindSwitchRow(findViewById(R.id.clock_give_way_row), R.string.clock_faces_give_way,
                R.string.clock_faces_give_way_summary, KEY_GIVE_WAY, 0, this::updateGiveWayViews);
        bindSlider(mGiveWaySize, KEY_GIVE_WAY_SIZE,
                getInt(KEY_GIVE_WAY_SIZE, DEFAULT_GIVE_WAY_SIZE), this::onGiveWaySize);
        resetTo(mGiveWaySizeLabel, mGiveWaySize, KEY_GIVE_WAY_SIZE, DEFAULT_GIVE_WAY_SIZE);
        mGiveWaySize.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(@NonNull Slider s) {
                mGiveWayTouched = true;
                previewGiveWay();
            }

            @Override
            public void onStopTrackingTouch(@NonNull Slider s) {
                mGiveWayTouched = false;
                mHandler.removeCallbacks(mPreviewGiveWay);
            }
        });

        if (mAod) {
            mLook.setVisibility(View.GONE);
            ((TextView) findViewById(R.id.clock_note)).setText(R.string.clock_faces_aod_note);
            mStageCard.setCardBackgroundColor(Color.BLACK);
        }
        updateColorViews();
        updateSelection();
        if (!mAod) {
            mExecutor.execute(this::loadWallpaper);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_SELECTED, mSelected);
    }

    @Override
    protected void onDestroy() {
        mHandler.removeCallbacksAndMessages(null);
        mExecutor.shutdownNow();
        super.onDestroy();
    }

    private void select(int style) {
        if (style == mSelected) {
            return;
        }
        int old = mSelected;
        mSelected = style;
        faceChanged(old);
        faceChanged(style);
        updateSelection();
    }

    private void updateSelection() {
        GridFace grid = gridFace(mSelected);
        mName.setText(mAod && mSelected == 0 ? getString(R.string.clock_faces_aod_same)
                : mNames[mSelected]);
        mPosition.setText(mSelected == 0 ? getString(mAod ? R.string.clock_faces_aod_same_desc
                : R.string.clock_faces_system_desc)
                : grid != null ? getString(grid.description())
                : getString(R.string.clock_faces_position, mAdapter.positionOf(mSelected),
                        mFaces.length - 1));
        boolean applied = mSelected == mApplied;
        mApply.setEnabled(!applied);
        mApply.setText(applied ? R.string.clock_faces_applied : R.string.clock_faces_apply);
        setTreeEnabled(mLook, mSelected != 0);
        mLook.setAlpha(mSelected != 0 ? 1f : 0.5f);
        updateColorViews();
        updateStartLabel(Math.round(mStartSlider.getValue()));
        updateGridViews();
        updateGiveWayViews();
        renderStage();
    }

    private void apply() {
        if (mSelected == mApplied) {
            return;
        }
        if (!mAod && (mApplied == 0) != (mSelected == 0)) {
            // The lock screen sets custom faces up when SystemUI starts.
            new AlertDialog.Builder(this)
                    .setTitle(R.string.clock_faces_restart_title)
                    .setMessage(R.string.clock_faces_restart_message)
                    .setPositiveButton(R.string.clock_faces_restart, (d, w) -> {
                        if (writeStyle()) {
                            Utils.restartSystemUI();
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        } else {
            writeStyle();
        }
    }

    private boolean writeStyle() {
        if (!putInt(mAod ? KEY_AOD_STYLE : KEY_STYLE, mSelected)) {
            return false;
        }
        int old = mApplied;
        mApplied = mSelected;
        faceChanged(old);
        faceChanged(mApplied);
        updateSelection();
        return true;
    }

    // Color

    private int readColorChoice() {
        if (getInt(KEY_GRADIENT, 0) != 0) {
            return COLOR_GRADIENT;
        }
        if (getInt(KEY_ALBUM_ART, 0) != 0) {
            return COLOR_ALBUM;
        }
        String mode = readString(KEY_COLOR_MODE);
        if (MODE_ACCENT.equals(mode)) {
            return COLOR_ACCENT;
        }
        if (MODE_HUE.equals(mode)) {
            return COLOR_HUE;
        }
        return MODE_CUSTOM.equals(mode) ? COLOR_CUSTOM : COLOR_DEFAULT;
    }

    private void writeColorChoice(int choice) {
        putInt(KEY_GRADIENT, choice == COLOR_GRADIENT ? 1 : 0);
        putInt(KEY_ALBUM_ART, choice == COLOR_ALBUM ? 1 : 0);
        switch (choice) {
            case COLOR_DEFAULT -> putString(KEY_COLOR_MODE, MODE_DEFAULT);
            case COLOR_ACCENT -> putString(KEY_COLOR_MODE, MODE_ACCENT);
            case COLOR_CUSTOM -> putString(KEY_COLOR_MODE, MODE_CUSTOM);
            case COLOR_HUE -> putString(KEY_COLOR_MODE, MODE_HUE);
            default -> { }
        }
    }

    private void updateColorViews() {
        int choice = readColorChoice();
        if (NO_COLOR.contains(mSelected)) {
            mColorHint.setText(R.string.clock_faces_own_colors);
            mColorHint.setVisibility(View.VISIBLE);
        } else if (choice == COLOR_ALBUM) {
            mColorHint.setText(R.string.clock_faces_album_hint);
            mColorHint.setVisibility(View.VISIBLE);
        } else {
            mColorHint.setVisibility(View.GONE);
        }
        mSwatches.removeAllViews();
        for (LinearLayout row : mHueRows) {
            row.removeAllViews();
        }
        if (choice == COLOR_CUSTOM) {
            String[] names = getResources().getStringArray(R.array.pulse_swatch_names);
            int current = getInt(KEY_CUSTOM_COLOR, Color.WHITE) | 0xFF000000;
            for (int i = 0; i < SWATCHES.length; i++) {
                final int color = SWATCHES[i];
                addSwatch(mSwatches, new int[] {color, color}, names[i], color == current, () -> {
                    putInt(KEY_CUSTOM_COLOR, color);
                    updateColorViews();
                    lookChanged();
                });
            }
        } else if (choice == COLOR_GRADIENT) {
            String[] names = getResources().getStringArray(R.array.clock_faces_gradient_names);
            int start = getInt(KEY_GRADIENT_START, GRADIENTS[0][0]) | 0xFF000000;
            int end = getInt(KEY_GRADIENT_END, GRADIENTS[0][1]) | 0xFF000000;
            for (int i = 0; i < GRADIENTS.length; i++) {
                final int[] pair = GRADIENTS[i];
                addSwatch(mSwatches, pair, names[i], pair[0] == start && pair[1] == end, () -> {
                    putInt(KEY_GRADIENT_START, pair[0]);
                    putInt(KEY_GRADIENT_END, pair[1]);
                    updateColorViews();
                    lookChanged();
                });
            }
        } else if (choice == COLOR_HUE) {
            String[] names = getResources().getStringArray(R.array.clock_faces_hue_names);
            int current = getInt(KEY_HUE, DEFAULT_HUE);
            for (int i = 0; i < HUES.length; i++) {
                final int hue = HUES[i];
                int color = ColorUtils.HSLToColor(new float[] {hue, 1f, 0.75f});
                addSwatch(mHueRows[i * mHueRows.length / HUES.length], new int[] {color, color},
                        names[i], hue == current, () -> {
                            putInt(KEY_HUE, hue);
                            updateColorViews();
                            lookChanged();
                        });
            }
        }
        mSwatches.setVisibility(mSwatches.getChildCount() > 0 ? View.VISIBLE : View.GONE);
        mHue.setVisibility(choice == COLOR_HUE ? View.VISIBLE : View.GONE);
    }

    private void addSwatch(LinearLayout row, int[] colors, String name, boolean selected,
            Runnable onClick) {
        int size = dp(40);
        FrameLayout cell = new FrameLayout(row.getContext());
        ImageView dot = new ImageView(row.getContext());
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        fill.setShape(GradientDrawable.OVAL);
        dot.setBackground(fill);
        dot.setImageResource(R.drawable.remixer_ic_pulse_check);
        dot.setImageTintList(ColorStateList.valueOf(
                Color.luminance(colors[0]) > 0.6f ? Color.BLACK : Color.WHITE));
        dot.setImageAlpha(selected ? 255 : 0);
        dot.setScaleType(ImageView.ScaleType.CENTER);
        dot.setScaleX(selected ? 1.15f : 1f);
        dot.setScaleY(selected ? 1.15f : 1f);
        dot.setSelected(selected);
        dot.setContentDescription(name);
        dot.setOnClickListener(v -> onClick.run());
        cell.addView(dot, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        row.addView(cell, new LinearLayout.LayoutParams(0, dp(48), 1f));
    }

    // Size, position and motion

    private void updateStartLabel(int value) {
        if (NO_HORIZONTAL.contains(mSelected)) {
            mStartLabel.setText(R.string.clock_faces_horizontal_fixed);
        } else if (value == 0) {
            mStartLabel.setText(R.string.clock_faces_horizontal_center);
        } else {
            mStartLabel.setText(getString(value > 0 ? R.string.clock_faces_horizontal_right
                    : R.string.clock_faces_horizontal_left, Math.abs(value)));
        }
    }

    private static GridFace gridFace(int style) {
        for (GridFace face : GRID_FACES) {
            if (face.style() == style) {
                return face;
            }
        }
        return null;
    }

    static String gridName(Context context, int style, JSONObject looks) {
        GridFace face = gridFace(style);
        if (face == null) {
            return null;
        }
        JSONObject look = looks.optJSONObject(face.id());
        if (look == null) {
            look = new JSONObject();
        }
        String size = gridSize(face, look);
        String[] names = context.getResources().getStringArray(R.array.clock_faces_grid_typefaces);
        return context.getString(R.string.clock_faces_grid_size, columnsOf(size), rowsOf(size))
                + " · " + names[Arrays.asList(TYPEFACES).indexOf(gridTypeface(face, look))];
    }

    private void updateGridViews() {
        GridFace face = gridFace(mSelected);
        boolean grid = face != null;
        mGridTypeface.setVisibility(grid ? View.VISIBLE : View.GONE);
        mGridSize.setVisibility(grid ? View.VISIBLE : View.GONE);
        boolean drawn = grid && Arrays.asList(STRETCH).contains(face.typeface());
        mWeightHint.setVisibility(drawn ? View.VISIBLE : View.GONE);
        mSizeLabel.setVisibility(grid ? View.GONE : View.VISIBLE);
        mSizeSlider.setVisibility(grid ? View.GONE : View.VISIBLE);
        mStartLabel.setVisibility(grid ? View.GONE : View.VISIBLE);
        mStartSlider.setVisibility(grid ? View.GONE : View.VISIBLE);
        if (!grid) {
            return;
        }
        JSONObject look = gridLook(face);
        String size = gridSize(face, look);
        String[] sizeLabels = new String[face.sizes().length];
        for (int i = 0; i < sizeLabels.length; i++) {
            sizeLabels[i] = getString(R.string.clock_faces_grid_size,
                    columnsOf(face.sizes()[i]), rowsOf(face.sizes()[i]));
        }
        fillChips(mGridSizes, face.sizes(), sizeLabels, size, value -> {
            writeGridLook(face, GRID_SIZE, value);
            updateGridPositions(face);
        });
        String[] names = getResources().getStringArray(R.array.clock_faces_grid_typefaces);
        String[] typefaceLabels = new String[face.typefaces().length];
        for (int i = 0; i < typefaceLabels.length; i++) {
            typefaceLabels[i] = names[Arrays.asList(TYPEFACES).indexOf(face.typefaces()[i])];
        }
        fillChips(mGridTypefaces, face.typefaces(), typefaceLabels, gridTypeface(face, look),
                value -> writeGridLook(face, GRID_TYPEFACE, value));
        updateGridPositions(face);
    }

    private void updateGridPositions(GridFace face) {
        JSONObject look = gridLook(face);
        String size = gridSize(face, look);
        int last = GRID_COLUMNS - columnsOf(size);
        mGridPositionLabel.setVisibility(last > 0 ? View.VISIBLE : View.GONE);
        mGridPositions.setVisibility(last > 0 ? View.VISIBLE : View.GONE);
        String[] columns = new String[last + 1];
        String[] labels = new String[last + 1];
        for (int i = 0; i <= last; i++) {
            columns[i] = String.valueOf(i);
            labels[i] = getString(i == 0 ? R.string.clock_faces_grid_left : i == last
                    ? R.string.clock_faces_grid_right : R.string.clock_faces_grid_center);
        }
        fillChips(mGridPositions, columns, labels, String.valueOf(gridColumn(face, look, size)),
                value -> writeGridLook(face, GRID_COLUMN, Integer.parseInt(value)));
    }

    private void fillChips(ChipGroup group, String[] values, String[] labels, String checked,
            Consumer<String> onPick) {
        group.setOnCheckedStateChangeListener(null);
        group.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(group.getContext());
        for (int i = 0; i < values.length; i++) {
            Chip chip = (Chip) inflater.inflate(R.layout.remixer_font_chip, group, false);
            chip.setId(View.generateViewId());
            chip.setText(labels[i]);
            chip.setTag(values[i]);
            group.addView(chip);
            if (values[i].equals(checked)) {
                group.check(chip.getId());
            }
        }
        group.setOnCheckedStateChangeListener((g, ids) -> {
            if (!ids.isEmpty()) {
                onPick.accept((String) g.findViewById(ids.get(0)).getTag());
            }
        });
    }

    private JSONObject readGridLooks() {
        String value = readString(KEY_GRID);
        try {
            return value != null ? new JSONObject(value) : new JSONObject();
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private JSONObject gridLook(GridFace face) {
        JSONObject look = readGridLooks().optJSONObject(face.id());
        return look != null ? look : new JSONObject();
    }

    private static String gridSize(GridFace face, JSONObject look) {
        String size = look.optString(GRID_SIZE);
        return Arrays.asList(face.sizes()).contains(size) ? size : face.size();
    }

    private static int gridColumn(GridFace face, JSONObject look, String size) {
        int column = look.opt(GRID_COLUMN) instanceof Number number ? number.intValue()
                : face.column();
        return Math.max(0, Math.min(GRID_COLUMNS - columnsOf(size), column));
    }

    private static String gridTypeface(GridFace face, JSONObject look) {
        String typeface = look.optString(GRID_TYPEFACE);
        return Arrays.asList(face.typefaces()).contains(typeface) ? typeface : face.typeface();
    }

    private void writeGridLook(GridFace face, String field, Object value) {
        JSONObject looks = readGridLooks();
        try {
            JSONObject look = looks.optJSONObject(face.id());
            if (look == null) {
                look = new JSONObject();
                looks.put(face.id(), look);
            }
            look.put(field, value);
        } catch (JSONException e) {
            return;
        }
        if (putString(KEY_GRID, looks.toString())) {
            lookChanged();
        }
    }

    private static int columnsOf(String size) {
        return Character.digit(size.charAt(0), 10);
    }

    private static int rowsOf(String size) {
        return Character.digit(size.charAt(2), 10);
    }

    private void updateWeightLabel(int value) {
        mWeightLabel.setText(value == 0 ? getString(R.string.clock_faces_weight_face)
                : getString(R.string.clock_faces_weight_value, value));
    }

    private void resetTo(TextView label, Slider slider, String key, int def) {
        SliderReset.attach(label, slider, def, () -> {
            putInt(key, def);
            lookChanged();
        });
    }

    private void bindSlider(Slider slider, String key, int initial, IntConsumer onValue) {
        float step = slider.getStepSize();
        float value = Math.max(slider.getValueFrom(), Math.min(slider.getValueTo(), initial));
        if (step > 0) {
            value = slider.getValueFrom()
                    + Math.round((value - slider.getValueFrom()) / step) * step;
        }
        slider.setValue(value);
        onValue.accept(Math.round(value));
        slider.setLabelFormatter(v -> String.valueOf(Math.round(v)));
        slider.addOnChangeListener((s, v, fromUser) -> {
            onValue.accept(Math.round(v));
            if (fromUser && !mTracking) {
                putInt(key, Math.round(v));
                lookChanged();
            }
        });
        slider.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(@NonNull Slider s) {
                mTracking = true;
            }

            @Override
            public void onStopTrackingTouch(@NonNull Slider s) {
                mTracking = false;
                putInt(key, Math.round(s.getValue()));
                lookChanged();
            }
        });
    }

    private void onGiveWaySize(int value) {
        mGiveWaySizeLabel.setText(getString(R.string.clock_faces_give_way_size_value, value));
        if (mGiveWayTouched) {
            mHandler.removeCallbacks(mPreviewGiveWay);
            mHandler.postDelayed(mPreviewGiveWay, 100);
        }
    }

    private void updateGiveWayViews() {
        boolean on = getInt(KEY_GIVE_WAY, 0) != 0;
        boolean grid = gridFace(mSelected) != null;
        mGiveWaySizeRow.setVisibility(on && !grid ? View.VISIBLE : View.GONE);
        mGiveWayGrid.setVisibility(on && grid ? View.VISIBLE : View.GONE);
    }

    private void bindSwitchRow(View row, int title, int summary, String key, int def,
            Runnable onChange) {
        ((TextView) row.findViewById(R.id.clock_row_title)).setText(title);
        ((TextView) row.findViewById(R.id.clock_row_summary)).setText(summary);
        MaterialSwitch toggle = row.findViewById(R.id.clock_row_switch);
        toggle.setChecked(getInt(key, def) != 0);
        toggle.setOnCheckedChangeListener((button, checked) -> {
            if (!putInt(key, checked ? 1 : 0)) {
                button.setChecked(!checked);
            } else if (onChange != null) {
                onChange.run();
            }
        });
        row.setOnClickListener(v -> toggle.toggle());
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Switch.class.getName());
                info.setCheckable(true);
                info.setChecked(toggle.isChecked());
            }
        });
    }

    private void bindValueRow(View row, int title, Runnable onClick) {
        ((TextView) row.findViewById(R.id.clock_row_title)).setText(title);
        row.setOnClickListener(v -> onClick.run());
    }

    private int readInfoMode() {
        int mode = getInt(KEY_INFO, INFO_OFF);
        return mode >= INFO_OFF && mode <= INFO_COUNTDOWN ? mode : INFO_OFF;
    }

    private void updateInfoViews() {
        int mode = readInfoMode();
        mInfoTextRow.setVisibility(mode == INFO_OWN ? View.VISIBLE : View.GONE);
        mInfoLabelRow.setVisibility(mode == INFO_COUNTDOWN ? View.VISIBLE : View.GONE);
        mInfoDateRow.setVisibility(mode == INFO_COUNTDOWN ? View.VISIBLE : View.GONE);
        setSummary(mInfoTextRow, readString(KEY_INFO_TEXT), R.string.clock_faces_info_text_empty);
        setSummary(mInfoLabelRow, readString(KEY_INFO_LABEL),
                R.string.clock_faces_info_label_empty);
        LocalDate date = readDate();
        setSummary(mInfoDateRow, date != null
                ? date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) : null,
                R.string.clock_faces_info_date_empty);
    }

    private void setSummary(View row, String value, int empty) {
        ((TextView) row.findViewById(R.id.clock_row_summary)).setText(
                value == null || value.trim().isEmpty() ? getString(empty) : value.trim());
    }

    private void editInfo(String key, int title) {
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(INFO_MAX_LENGTH)});
        String value = readString(key);
        if (value != null) {
            field.setText(value);
            field.setSelection(field.length());
        }
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(24), dp(8), dp(24), 0);
        box.addView(field);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(box)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    if (putString(key, field.getText().toString().trim())) {
                        updateInfoViews();
                        lookChanged();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();
    }

    private void pickDate() {
        LocalDate date = readDate();
        LocalDate shown = date != null ? date : LocalDate.now();
        new DatePickerDialog(this, (picker, year, month, day) -> {
            if (putString(KEY_INFO_DATE, LocalDate.of(year, month + 1, day).toString())) {
                updateInfoViews();
                lookChanged();
            }
        }, shown.getYear(), shown.getMonthValue() - 1, shown.getDayOfMonth()).show();
    }

    private LocalDate readDate() {
        String value = readString(KEY_INFO_DATE);
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    // Previews

    private void lookChanged() {
        mHandler.removeCallbacks(mLookChanged);
        mHandler.postDelayed(mLookChanged, 150);
    }

    private void onLookChanged() {
        mThumbGeneration++;
        mThumbs.evictAll();
        mLoadingThumbs.clear();
        facesChanged();
        renderStage();
    }

    private void faceChanged(int style) {
        mAdapter.notifyStyleChanged(style);
        mGridAdapter.notifyStyleChanged(style);
    }

    private void facesChanged() {
        mAdapter.notifyItemRangeChanged(0, mAdapter.getItemCount());
        mGridAdapter.notifyItemRangeChanged(0, mGridAdapter.getItemCount());
    }

    private void loadWallpaper() {
        Bitmap region = null;
        Bitmap gridRegion = null;
        try {
            WallpaperManager wm = WallpaperManager.getInstance(this);
            Drawable drawable = wm.getDrawable(WallpaperManager.FLAG_LOCK);
            if (drawable == null) {
                drawable = wm.getDrawable(WallpaperManager.FLAG_SYSTEM);
            }
            if (drawable != null) {
                region = lockScreenRegion(drawable, REGION);
                gridRegion = lockScreenRegion(drawable, mGridRegion);
            }
        } catch (RuntimeException e) {
            // Falls back to the plain stage.
        }
        final Bitmap result = region;
        final Bitmap gridResult = gridRegion;
        mHandler.post(() -> {
            mWallpaper = result;
            mGridWallpaper = gridResult;
            showStageWallpaper();
            facesChanged();
        });
    }

    /** The wallpaper as the lock screen crops it, cut to the stage's part of the screen. */
    private Bitmap lockScreenRegion(Drawable drawable, float region) {
        int width = Math.min(mScreenWidth, 1080);
        float scale = (float) width / mScreenWidth;
        int screenHeight = Math.round(mScreenHeight * scale);
        int height = Math.round(mScreenHeight * region * scale);
        int dw = Math.max(1, drawable.getIntrinsicWidth());
        int dh = Math.max(1, drawable.getIntrinsicHeight());
        float fill = Math.max((float) width / dw, (float) screenHeight / dh);
        int left = Math.round((width - dw * fill) / 2f);
        int top = Math.round((screenHeight - dh * fill) / 2f);
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        drawable.setBounds(left, top, left + Math.round(dw * fill), top + Math.round(dh * fill));
        drawable.draw(new Canvas(bitmap));
        return bitmap;
    }

    private void showStageWallpaper() {
        boolean grid = gridFace(stageStyle()) != null;
        mStageWallpaper.setImageBitmap(grid ? mGridWallpaper : mWallpaper);
        mStageWallpaper.setScaleType(grid ? ImageView.ScaleType.FIT_CENTER
                : ImageView.ScaleType.CENTER_CROP);
        mStageFace.setScaleType(grid ? ImageView.ScaleType.FIT_CENTER
                : ImageView.ScaleType.FIT_XY);
    }

    private int stageStyle() {
        return mAod && mSelected == 0 ? mLockStyle : mSelected;
    }

    private void renderStage() {
        final int generation = ++mStageGeneration;
        final int style = stageStyle();
        mStageFace.setImageDrawable(null);
        showStageWallpaper();
        if (style == 0) {
            mStageProgress.setVisibility(View.GONE);
            mStageMessage.setText(mAod ? R.string.clock_faces_aod_system
                    : R.string.clock_faces_system);
            mStageMessage.setVisibility(View.VISIBLE);
            return;
        }
        mStageMessage.setVisibility(View.GONE);
        mStageProgress.setVisibility(View.VISIBLE);
        final int width = Math.max(mStage.getWidth(), dp(320));
        mExecutor.execute(() -> {
            Bitmap face = render(style, width, 0);
            mHandler.post(() -> {
                if (generation != mStageGeneration) {
                    return;
                }
                mStageProgress.setVisibility(View.GONE);
                if (face != null) {
                    mStageFace.setImageBitmap(face);
                    mStageFace.setContentDescription(mNames[style]);
                } else {
                    mStageMessage.setText(R.string.clock_faces_preview_unavailable);
                    mStageMessage.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    private void previewGiveWay() {
        final int generation = ++mStageGeneration;
        final int style = stageStyle();
        if (style == 0) {
            return;
        }
        final int width = Math.max(mStage.getWidth(), dp(320));
        final int size = Math.round(mGiveWaySize.getValue());
        mExecutor.execute(() -> {
            Bitmap face = render(style, width, size);
            mHandler.post(() -> {
                if (generation == mStageGeneration && face != null) {
                    mStageProgress.setVisibility(View.GONE);
                    mStageFace.setImageBitmap(face);
                }
            });
        });
    }

    private void loadThumb(int style, int width) {
        if (mPreviewFailed || mLoadingThumbs.contains(style)) {
            return;
        }
        mLoadingThumbs.add(style);
        final int generation = mThumbGeneration;
        mExecutor.execute(() -> {
            if (!stillWanted(style)) {
                mHandler.post(() -> mLoadingThumbs.remove(style));
                return;
            }
            Bitmap face = render(style, width, 0);
            mHandler.post(() -> {
                if (generation != mThumbGeneration) {
                    return;
                }
                mLoadingThumbs.remove(style);
                if (face != null) {
                    mThumbs.put(style, face);
                    faceChanged(style);
                }
            });
        });
    }

    private void animateStage(float target) {
        if (target == mStageTarget) {
            return;
        }
        mStageTarget = target;
        if (mStageAnimator != null) {
            mStageAnimator.cancel();
        }
        mStageAnimator = ValueAnimator.ofFloat(mStageScale, target);
        mStageAnimator.setDuration(220);
        mStageAnimator.addUpdateListener(a -> applyStageScale((float) a.getAnimatedValue()));
        mStageAnimator.start();
    }

    /** Sets the stage's width; its height follows to keep the lock screen's proportions. */
    private void applyStageScale(float scale) {
        mStageScale = scale;
        int available = findViewById(R.id.clock_root).getWidth() - dp(32);
        if (available <= 0) {
            return;
        }
        ViewGroup.LayoutParams lp = mStageCard.getLayoutParams();
        lp.width = Math.round(available * scale);
        mStageCard.setLayoutParams(lp);
    }

    private boolean stillWanted(int style) {
        synchronized (mWantedThumbs) {
            return mWantedThumbs.contains(style);
        }
    }

    /** Asks SystemUI to draw a face; runs on the executor. */
    private Bitmap render(int style, int width, int giveWaySize) {
        Bundle extras = new Bundle();
        extras.putInt(EXTRA_STYLE, style);
        extras.putInt(EXTRA_WIDTH, width);
        extras.putFloat(EXTRA_HEIGHT_FRACTION, gridFace(style) != null ? mGridRegion : REGION);
        extras.putBoolean(EXTRA_DOZING, mAod);
        if (giveWaySize > 0) {
            extras.putBoolean(EXTRA_GIVE_WAY, true);
            extras.putString(KEY_GIVE_WAY, "1");
            extras.putString(KEY_GIVE_WAY_SIZE, String.valueOf(giveWaySize));
        }
        try {
            Bundle result = getContentResolver().call(AUTHORITY, METHOD_RENDER, null, extras);
            byte[] png = result != null ? result.getByteArray(EXTRA_PNG) : null;
            return png != null ? BitmapFactory.decodeByteArray(png, 0, png.length) : null;
        } catch (RuntimeException e) {
            // SystemUI without the provider.
            mPreviewFailed = true;
            return null;
        }
    }

    private class FaceAdapter extends RecyclerView.Adapter<FaceHolder> {
        private final int[] mStyles;
        private final boolean mGrid;

        FaceAdapter(int[] styles, boolean grid) {
            mStyles = styles;
            mGrid = grid;
        }

        int positionOf(int style) {
            for (int i = 0; i < mStyles.length; i++) {
                if (mStyles[i] == style) {
                    return i;
                }
            }
            return -1;
        }

        void notifyStyleChanged(int style) {
            int position = positionOf(style);
            if (position >= 0) {
                notifyItemChanged(position);
            }
        }

        @NonNull
        @Override
        public FaceHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.remixer_clock_face_item, parent, false);
            if (mGrid) {
                ViewGroup.LayoutParams lp = view.getLayoutParams();
                lp.height = Math.round(lp.width * mGridRegion * mScreenHeight / mScreenWidth);
            }
            return new FaceHolder(view, mGrid);
        }

        @Override
        public void onBindViewHolder(@NonNull FaceHolder holder, int position) {
            holder.bind(mStyles[position]);
        }

        @Override
        public void onViewRecycled(@NonNull FaceHolder holder) {
            synchronized (mWantedThumbs) {
                mWantedThumbs.remove(holder.mStyle);
            }
        }

        @Override
        public int getItemCount() {
            return mStyles.length;
        }
    }

    private class FaceHolder extends RecyclerView.ViewHolder {
        private final MaterialCardView mCard;
        private final ImageView mWallpaperView;
        private final ImageView mFace;
        private final TextView mLabel;
        private final ImageView mAppliedBadge;
        private final boolean mGrid;
        private int mStyle;

        FaceHolder(View view, boolean grid) {
            super(view);
            mGrid = grid;
            mCard = (MaterialCardView) view;
            mWallpaperView = view.findViewById(R.id.clock_thumb_wallpaper);
            mFace = view.findViewById(R.id.clock_thumb_face);
            mLabel = view.findViewById(R.id.clock_thumb_label);
            mAppliedBadge = view.findViewById(R.id.clock_thumb_applied);
            int primary = MaterialColors.getColor(view, androidx.appcompat.R.attr.colorPrimary);
            mAppliedBadge.setBackgroundTintList(ColorStateList.valueOf(primary));
            mAppliedBadge.setImageTintList(ColorStateList.valueOf(MaterialColors.getColor(view,
                    com.google.android.material.R.attr.colorOnPrimary)));
            if (mAod) {
                mCard.setCardBackgroundColor(Color.BLACK);
            }
            view.setOnClickListener(v -> select(mStyle));
        }

        void bind(int style) {
            mStyle = style;
            synchronized (mWantedThumbs) {
                mWantedThumbs.add(style);
            }
            mWallpaperView.setImageBitmap(mGrid ? mGridWallpaper : mWallpaper);
            mCard.setContentDescription(mNames[style]);
            boolean selected = style == mSelected;
            mCard.setStrokeColor(selected ? MaterialColors.getColor(mCard,
                    androidx.appcompat.R.attr.colorPrimary) : Color.TRANSPARENT);
            mCard.setSelected(selected);
            mAppliedBadge.setVisibility(style == mApplied ? View.VISIBLE : View.GONE);
            if (style == 0) {
                mFace.setImageDrawable(null);
                mLabel.setText(mAod ? R.string.clock_faces_aod_same : R.string.clock_faces_system);
                mLabel.setVisibility(View.VISIBLE);
                return;
            }
            Bitmap thumb = mThumbs.get(style);
            mFace.setImageBitmap(thumb);
            mLabel.setVisibility(View.GONE);
            if (thumb == null) {
                loadThumb(style, Math.max(itemView.getLayoutParams().width, dp(76)));
            }
        }
    }

    // Settings

    private int getInt(String key, int def) {
        return Settings.Secure.getIntForUser(getContentResolver(), key, def,
                UserHandle.USER_CURRENT);
    }

    private String readString(String key) {
        return Settings.Secure.getStringForUser(getContentResolver(), key,
                UserHandle.USER_CURRENT);
    }

    private boolean putInt(String key, int value) {
        return put(() -> Settings.Secure.putIntForUser(getContentResolver(), key, value,
                UserHandle.USER_CURRENT));
    }

    private boolean putString(String key, String value) {
        return put(() -> Settings.Secure.putStringForUser(getContentResolver(), key, value,
                UserHandle.USER_CURRENT));
    }

    private boolean put(BooleanSupplier write) {
        try {
            if (write.getAsBoolean()) {
                return true;
            }
        } catch (SecurityException ignored) {
            // Reported below.
        }
        Toast.makeText(this, R.string.clock_faces_failed, Toast.LENGTH_SHORT).show();
        return false;
    }

    private int clampStyle(int style) {
        return style >= 0 && style < mNames.length ? style : 0;
    }

    private static void setTreeEnabled(View view, boolean enabled) {
        view.setEnabled(enabled);
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                setTreeEnabled(group.getChildAt(i), enabled);
            }
        }
    }

    private static int indexOf(int[] ids, int id) {
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] == id) {
                return i;
            }
        }
        return 0;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
