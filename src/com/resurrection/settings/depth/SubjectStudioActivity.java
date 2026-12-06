/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.graphics.ColorUtils;
import androidx.fragment.app.FragmentActivity;

import com.android.settings.R;
import com.android.settingslib.core.lifecycle.HideNonSystemOverlayMixin;
import com.google.android.material.slider.Slider;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * The subject studio: a cut-out image placed over the lock wallpaper, refined with Add, Erase and
 * Softness, and saved through System UI's depth provider. Auto cut finds the subject with the
 * models of Google's Magic Portrait app, when that is installed as a system app.
 */
public class SubjectStudioActivity extends FragmentActivity
        implements SubjectCanvasView.Listener {

    private static final int[] TOOL_ICONS = {R.drawable.depth_ic_spark, R.drawable.depth_ic_add,
            R.drawable.depth_ic_erase, R.drawable.depth_ic_soft, R.drawable.depth_ic_move,
            R.drawable.depth_ic_undo};
    private static final int[] TOOL_LABELS = {R.string.depth_tool_auto, R.string.depth_tool_add,
            R.string.depth_tool_erase, R.string.depth_tool_soft, R.string.depth_tool_move,
            R.string.depth_tool_undo};
    /** The canvas tool for each button; -1 for Auto cut and Undo, which are actions. */
    private static final int[] TOOLS = {-1, SubjectCanvasView.TOOL_ADD,
            SubjectCanvasView.TOOL_ERASE, SubjectCanvasView.TOOL_SOFT,
            SubjectCanvasView.TOOL_MOVE, -1};
    private static final int AUTO = 0;
    private static final int UNDO = 5;

    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final View[] mTools = new View[TOOL_ICONS.length];

    private DepthUi mUi;
    private SubjectCanvasView mCanvas;
    private TextView mSubtitle;
    private TextView mReset;
    private View mMessageBox;
    private TextView mMessage;
    private View mProgress;
    private View mMoveRow;
    private TextView mMoveTitle;
    private TextView mMoveDetail;
    private View mStepper;
    private TextView mScale;
    private View mSliderRow;
    private TextView mSliderLabel;
    private Slider mSlider;
    private TextView mSliderValue;
    private View mImport;
    private TextView mImportSummary;
    private TextView mImportAction;
    private TextView mApply;
    private ActivityResultLauncher<Intent> mPicker;

    private File mWallFile;
    private DepthClient.Frame mFrame;
    private String mSourceName;
    private boolean mSourceAuto;
    private boolean mReady;
    private boolean mLoading;
    private boolean mSaving;
    private boolean mSliderIsSoftness;
    /** Magic Portrait's models can be read. */
    private boolean mAutoCut;
    /** The auto cut that runs, or null. */
    private PortraitSegmenter mSegmenter;

    /** A cut-out read from an image, or why it can't be one. */
    private static final class Source {
        Bitmap bitmap;
        final Rect bounds = new Rect();
        String name;
        /** Cut by Auto cut, not read from an image. */
        boolean auto;
        int error;

        static Source failed(int error) {
            final Source source = new Source();
            source.error = error;
            return source;
        }
    }

    /** What the studio needs before it can show anything. */
    private static final class Loaded {
        int error;
        File wallFile;
        DepthClient.Frame frame;
        Bitmap preview;
        Source source;
        boolean autoCut;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Shared images can open this from any app: keep other apps' overlays off it
        getLifecycle().addObserver(new HideNonSystemOverlayMixin(this));
        setContentView(R.layout.remixer_depth_studio);
        mUi = new DepthUi(this);
        mPicker = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    final Intent data = result.getData();
                    if (result.getResultCode() == RESULT_OK && data != null
                            && data.getData() != null) {
                        importImage(data.getData());
                    }
                });
        bindViews();
        load(sharedUri(getIntent()));
    }

    /**
     * The image another app shared as the subject, or null. The manifest makes the sharing app
     * prove it can read the image itself, so the studio is no way around a provider's rules.
     */
    private static Uri sharedUri(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) {
            return null;
        }
        final ClipData clip = intent.getClipData();
        if (clip != null && clip.getItemCount() > 0 && clip.getItemAt(0).getUri() != null) {
            return clip.getItemAt(0).getUri();
        }
        return intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
    }

    @Override
    protected void onDestroy() {
        if (mSegmenter != null) {
            mSegmenter.cancel();
        }
        mExecutor.shutdown();
        mCanvas.release();
        if (!mSaving) {
            DepthImages.delete(mWallFile);
        }
        super.onDestroy();
    }

    private void bindViews() {
        final View root = findViewById(R.id.depth_studio_root);
        getWindow().setDecorFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            final Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsets.CONSUMED;
        });

        final ImageView close = findViewById(R.id.depth_studio_close);
        close.setImageTintList(ColorStateList.valueOf(mUi.text));
        close.setOnClickListener(v -> finish());
        final TextView title = findViewById(R.id.depth_studio_title);
        title.setTypeface(Typeface.create(Typeface.DEFAULT, 700, false));
        title.setTextColor(mUi.text);
        mSubtitle = findViewById(R.id.depth_studio_subtitle);
        mSubtitle.setTextColor(mUi.muted);
        mReset = findViewById(R.id.depth_studio_reset);
        mReset.setTypeface(Typeface.create(Typeface.DEFAULT, 700, false));
        mReset.setTextColor(DepthUi.enabled(mUi.accent, mUi.text & 0x61FFFFFF));
        mReset.setOnClickListener(v -> mCanvas.reset());

        mCanvas = findViewById(R.id.depth_studio_canvas);
        mCanvas.setListener(this);
        mCanvas.setLook(get(DepthClient.FRAMING, DepthClient.DEFAULT_FRAMING),
                get(DepthClient.FADE, DepthClient.DEFAULT_FADE),
                get(DepthClient.OPACITY, DepthClient.DEFAULT_OPACITY));
        mMessageBox = findViewById(R.id.depth_studio_message_box);
        mMessage = findViewById(R.id.depth_studio_message);
        mMessage.setTextColor(Color.WHITE);
        mProgress = findViewById(R.id.depth_studio_progress);
        final GradientDrawable messageBg = new GradientDrawable();
        messageBg.setColor(0x99000000);
        messageBg.setCornerRadius(16 * mUi.density);
        mMessageBox.setBackground(messageBg);

        final LinearLayout tools = findViewById(R.id.depth_studio_tools);
        final GradientDrawable bar = new GradientDrawable();
        bar.setColor(ColorUtils.setAlphaComponent(mUi.tile, 0xE6));
        bar.setCornerRadius(24 * mUi.density);
        bar.setStroke(Math.round(mUi.density), 0x26FFFFFF);
        tools.setBackground(bar);
        for (int i = 0; i < TOOL_ICONS.length; i++) {
            mTools[i] = tool(i);
            tools.addView(mTools[i], new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }

        final View ctx = findViewById(R.id.depth_studio_ctx);
        ctx.setBackground(mUi.tile(20, false));
        mMoveRow = findViewById(R.id.depth_studio_ctx_move);
        final ImageView moveIcon = findViewById(R.id.depth_studio_move_icon);
        moveIcon.setImageTintList(ColorStateList.valueOf(mUi.accent));
        final GradientDrawable moveIconBg = new GradientDrawable();
        moveIconBg.setColor(ColorUtils.setAlphaComponent(mUi.accent, 0x2E));
        moveIconBg.setCornerRadius(10 * mUi.density);
        moveIcon.setBackground(moveIconBg);
        mMoveTitle = findViewById(R.id.depth_studio_move_title);
        mMoveTitle.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        mMoveTitle.setTextColor(mUi.text);
        mMoveDetail = findViewById(R.id.depth_studio_move_detail);
        mMoveDetail.setTextColor(mUi.muted);
        mStepper = findViewById(R.id.depth_studio_stepper);
        final GradientDrawable stepperBg = new GradientDrawable();
        stepperBg.setColor(mUi.track);
        stepperBg.setCornerRadius(20 * mUi.density);
        mStepper.setBackground(stepperBg);
        mScale = findViewById(R.id.depth_studio_scale);
        mScale.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        mScale.setTextColor(mUi.text);
        final TextView smaller = findViewById(R.id.depth_studio_smaller);
        final TextView bigger = findViewById(R.id.depth_studio_bigger);
        for (TextView step : new TextView[] {smaller, bigger}) {
            step.setTextColor(DepthUi.enabled(mUi.text, mUi.text & 0x61FFFFFF));
            mUi.setPillBackground(step, ColorStateList.valueOf(Color.TRANSPARENT), null, 36,
                    mUi.ripple);
        }
        smaller.setOnClickListener(v -> mCanvas.stepScale(-1));
        bigger.setOnClickListener(v -> mCanvas.stepScale(1));

        mSliderRow = findViewById(R.id.depth_studio_ctx_slider);
        mSliderLabel = findViewById(R.id.depth_studio_slider_label);
        mSliderLabel.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        mSliderLabel.setTextColor(mUi.text);
        mSliderValue = findViewById(R.id.depth_studio_slider_value);
        mSliderValue.setTextColor(mUi.muted);
        mSlider = findViewById(R.id.depth_studio_slider);
        mSlider.addOnChangeListener((slider, value, fromUser) -> {
            if (!fromUser) {
                return;
            }
            if (mSliderIsSoftness) {
                mCanvas.setSoftDp(value);
            } else {
                mCanvas.setBrushDp(value);
            }
            mSliderValue.setText(getString(R.string.depth_dp, Math.round(value)));
        });
        mSlider.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(Slider slider) {
                if (mSliderIsSoftness) {
                    mCanvas.beginSoftness();
                }
            }

            @Override
            public void onStopTrackingTouch(Slider slider) {
                if (mSliderIsSoftness) {
                    mCanvas.endSoftness();
                }
            }
        });

        mImport = findViewById(R.id.depth_studio_import);
        mImport.setBackground(mUi.tile(20, true));
        mImport.setOnClickListener(v -> pickImage());
        final ImageView importIcon = findViewById(R.id.depth_studio_import_icon);
        importIcon.setImageTintList(ColorStateList.valueOf(mUi.text));
        importIcon.setBackground(new CheckerDrawable(mUi.density));
        importIcon.setClipToOutline(true);
        final TextView importTitle = findViewById(R.id.depth_studio_import_title);
        importTitle.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        importTitle.setTextColor(mUi.text);
        mImportSummary = findViewById(R.id.depth_studio_import_summary);
        mImportSummary.setTextColor(mUi.muted);
        mImportAction = findViewById(R.id.depth_studio_import_action);
        mImportAction.setTypeface(Typeface.create(Typeface.DEFAULT, 700, false));
        mImportAction.setTextColor(mUi.accent);

        mApply = findViewById(R.id.depth_studio_apply);
        mUi.accentPill(mApply, 56);
        mApply.setOnClickListener(v -> apply());
        update();
    }

    /** One toolbar button: the icon on a pill that fills with the accent when chosen. */
    private View tool(int index) {
        final float d = mUi.density;
        final LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER);
        final FrameLayout iconBox = new FrameLayout(this);
        final ImageView icon = new ImageView(this);
        icon.setImageResource(TOOL_ICONS[index]);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setPadding(Math.round(9 * d), Math.round(5 * d), Math.round(9 * d),
                Math.round(5 * d));
        icon.setImageTintList(DepthUi.selected(mUi.onAccent, Color.WHITE));
        final GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(15 * d);
        pill.setColor(DepthUi.selected(mUi.accent, Color.TRANSPARENT));
        icon.setBackground(pill);
        icon.setDuplicateParentStateEnabled(true);
        iconBox.addView(icon, new FrameLayout.LayoutParams(Math.round(44 * d),
                Math.round(30 * d)));
        column.addView(iconBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final TextView label = new TextView(this);
        label.setText(TOOL_LABELS[index]);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        label.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        label.setTextColor(Color.WHITE);
        label.setSingleLine(true);
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        final LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelLp.topMargin = Math.round(3 * d);
        column.addView(label, labelLp);
        column.setContentDescription(getString(TOOL_LABELS[index]));
        final GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(18 * d);
        column.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(0x33FFFFFF), null, mask));
        if (index == AUTO) {
            // Hidden until the studio knows Magic Portrait's models are there.
            column.setVisibility(View.GONE);
            column.setOnClickListener(v -> autoCut());
        } else if (index == UNDO) {
            column.setOnClickListener(v -> mCanvas.undo());
        } else {
            final int tool = TOOLS[index];
            column.setAccessibilityDelegate(DepthUi.RADIO);
            column.setOnClickListener(v -> mCanvas.setTool(tool));
        }
        return column;
    }

    @Override
    public void onEditChanged() {
        update();
    }

    /** Brings every control in line with the canvas and the studio's state. */
    private void update() {
        final boolean ready = mReady && !mSaving && !isCutting() && mCanvas.isReady();
        final int tool = mCanvas.getTool();
        for (int i = 0; i < mTools.length; i++) {
            final View view = mTools[i];
            final boolean enabled = ready && (i != UNDO || mCanvas.canUndo());
            view.setEnabled(enabled);
            if (i == AUTO) {
                // Lit while it runs.
                view.setVisibility(mAutoCut ? View.VISIBLE : View.GONE);
                view.setAlpha(enabled || isCutting() ? 1f : 0.45f);
                view.setSelected(isCutting());
                continue;
            }
            view.setAlpha(enabled ? 1f : 0.45f);
            view.setSelected(TOOLS[i] >= 0 && TOOLS[i] == tool);
        }
        mCanvas.setEnabled(!isCutting());
        mReset.setEnabled(ready && (mCanvas.canUndo() || !mCanvas.isLinedUp()));

        final boolean slider = tool == SubjectCanvasView.TOOL_ADD
                || tool == SubjectCanvasView.TOOL_ERASE || tool == SubjectCanvasView.TOOL_SOFT;
        mMoveRow.setVisibility(slider ? View.GONE : View.VISIBLE);
        mSliderRow.setVisibility(slider ? View.VISIBLE : View.GONE);
        if (slider) {
            mSliderIsSoftness = tool == SubjectCanvasView.TOOL_SOFT;
            final float value;
            if (mSliderIsSoftness) {
                mSliderLabel.setText(R.string.depth_softness);
                mSlider.setValueFrom(0f);
                mSlider.setValueTo(SubjectEdit.MAX_SOFT_DP);
                value = mCanvas.getSoftDp();
            } else {
                mSliderLabel.setText(tool == SubjectCanvasView.TOOL_ADD
                        ? R.string.depth_add_brush : R.string.depth_erase_brush);
                mSlider.setValueFrom(SubjectEdit.MIN_BRUSH_DP);
                mSlider.setValueTo(SubjectEdit.MAX_BRUSH_DP);
                value = mCanvas.getBrushDp();
            }
            mSlider.setValue(Math.round(value));
            mSlider.setEnabled(ready);
            mSliderValue.setText(getString(R.string.depth_dp, Math.round(value)));
        } else {
            final boolean placed = mCanvas.hasSource();
            mMoveTitle.setText(placed && mCanvas.isLinedUp() ? R.string.depth_lined_up
                    : R.string.depth_move_hint);
            mMoveDetail.setText(placed ? getString(R.string.depth_move_detail,
                    mCanvas.getOffsetXDp(), mCanvas.getOffsetYDp())
                    : getString(R.string.depth_move_empty));
            mScale.setText(getString(R.string.depth_percent,
                    Math.round(mCanvas.getScale() * 100f)));
            mStepper.setAlpha(placed && ready ? 1f : 0.45f);
            mStepper.findViewById(R.id.depth_studio_smaller).setEnabled(placed && ready);
            mStepper.findViewById(R.id.depth_studio_bigger).setEnabled(placed && ready);
        }

        mImport.setEnabled(ready);
        mImport.setAlpha(ready ? 1f : 0.6f);
        // An auto cut is no image of the user's: the row still offers one.
        final boolean imported = mSourceName != null && !mSourceAuto;
        mImportSummary.setText(imported
                ? getString(R.string.depth_import_found, mSourceName)
                : getString(R.string.depth_import_none));
        mImportAction.setText(imported ? R.string.depth_replace : R.string.depth_pick);
        mSubtitle.setText(mSourceName);
        mSubtitle.setVisibility(mSourceName != null ? View.VISIBLE : View.GONE);

        mApply.setEnabled(ready && mCanvas.hasContent());
        mApply.setText(mSaving ? R.string.depth_saving : R.string.depth_apply);
        if (mReady && !mLoading && !isCutting() && mMessageBox.getVisibility() == View.VISIBLE
                && mCanvas.hasContent()) {
            mMessageBox.setVisibility(View.GONE);
        }
    }

    private void showMessage(int text) {
        mMessage.setText(text);
        mProgress.setVisibility(View.GONE);
        mMessageBox.setVisibility(View.VISIBLE);
    }

    /** A message with a spinner, while something runs. */
    private void showProgress(int text) {
        showMessage(text);
        mProgress.setVisibility(View.VISIBLE);
    }

    /** What the empty canvas suggests. */
    private int emptyMessage() {
        return mAutoCut ? R.string.depth_canvas_empty_auto : R.string.depth_canvas_empty;
    }

    private int get(String key, int def) {
        return Settings.System.getIntForUser(getContentResolver(), key, def,
                UserHandle.USER_CURRENT);
    }

    /** Loads the wallpaper and the cut-out to start from: {@code shared}, or the stored one. */
    private void load(Uri shared) {
        mLoading = true;
        showProgress(R.string.depth_loading);
        final Context app = getApplicationContext();
        try {
            mExecutor.execute(() -> {
                final Loaded loaded = loadInBackground(app, shared);
                mHandler.post(() -> onLoaded(loaded));
            });
        } catch (RejectedExecutionException e) {
            // Finishing.
        }
    }

    private static Loaded loadInBackground(Context context, Uri shared) {
        final Loaded loaded = new Loaded();
        final DepthClient.State state = DepthClient.state(context);
        if (state == null) {
            loaded.error = R.string.depth_error_service;
            return loaded;
        }
        if (!state.supported) {
            loaded.error = R.string.depth_error_unsupported;
            return loaded;
        }
        File wall = null;
        try {
            wall = DepthClient.temp(context, "depth-wall");
            final DepthClient.Frame frame = DepthClient.wallpaper(context, wall);
            if (frame == null) {
                loaded.error = R.string.depth_error_service;
                DepthImages.delete(wall);
                return loaded;
            }
            final Point size = SubjectCanvasView.previewSize(frame.width, frame.height);
            final Bitmap preview = DepthImages.decode(wall, size.x, size.y, false);
            if (preview == null) {
                loaded.error = R.string.depth_error_service;
                DepthImages.delete(wall);
                return loaded;
            }
            loaded.wallFile = wall;
            loaded.frame = frame;
            loaded.preview = preview;
            loaded.autoCut = PortraitSegmenter.isAvailable(context);
        } catch (IOException e) {
            loaded.error = R.string.depth_error_service;
            DepthImages.delete(wall);
            return loaded;
        }
        if (shared != null) {
            loaded.source = readSource(context, shared, loaded.frame);
        } else if (state.usable()) {
            loaded.source = readStored(context, loaded.frame);
        }
        return loaded;
    }

    private void onLoaded(Loaded loaded) {
        mLoading = false;
        if (isDestroyed()) {
            if (loaded.preview != null) {
                loaded.preview.recycle();
            }
            if (loaded.source != null && loaded.source.bitmap != null) {
                loaded.source.bitmap.recycle();
            }
            DepthImages.delete(loaded.wallFile);
            return;
        }
        if (loaded.error != 0) {
            showMessage(loaded.error);
            update();
            return;
        }
        mWallFile = loaded.wallFile;
        mFrame = loaded.frame;
        mCanvas.setFrame(loaded.preview, mFrame.width, mFrame.height);
        mReady = true;
        mAutoCut = loaded.autoCut;
        mMessageBox.setVisibility(View.GONE);
        if (loaded.source != null) {
            onSource(loaded.source);
        } else {
            showMessage(emptyMessage());
        }
        update();
    }

    private void onSource(Source source) {
        if (source.error != 0 || source.bitmap == null) {
            Toast.makeText(this, source.error != 0 ? source.error : R.string.depth_bad_image,
                    Toast.LENGTH_LONG).show();
            if (!mCanvas.hasSource()) {
                showMessage(emptyMessage());
            }
            return;
        }
        mSourceName = source.name;
        mSourceAuto = source.auto;
        mCanvas.setTool(SubjectCanvasView.TOOL_MOVE);
        mCanvas.setSource(source.bitmap, source.bounds);
        mMessageBox.setVisibility(View.GONE);
        update();
    }

    /** The stored subject, full frame, to keep refining it. */
    private static Source readStored(Context context, DepthClient.Frame frame) {
        File file = null;
        try {
            file = DepthClient.temp(context, "depth-subject");
            final DepthClient.State state = DepthClient.subject(context, file);
            if (state == null) {
                return null;
            }
            final Source source = new Source();
            source.bitmap = DepthImages.decode(file, frame.width, frame.height, false);
            if (source.bitmap == null) {
                return null;
            }
            final DepthImages.Alpha alpha = DepthImages.scan(source.bitmap);
            source.bounds.set(alpha.bounds);
            source.name = context.getString(R.string.depth_import_current);
            return source;
        } catch (IOException e) {
            return null;
        } finally {
            DepthImages.delete(file);
        }
    }

    /**
     * Reads a cut-out from {@code uri}: at most what covers the frame, and only with real
     * transparency. Only content from this user's providers is read.
     */
    static Source readSource(Context context, Uri uri, DepthClient.Frame frame) {
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())
                || ContentProvider.getUserIdFromUri(uri, UserHandle.myUserId())
                        != UserHandle.myUserId()) {
            return Source.failed(R.string.depth_bad_image);
        }
        final ContentResolver resolver = context.getContentResolver();
        final BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = resolver.openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, bounds);
        } catch (IOException | RuntimeException e) {
            return Source.failed(R.string.depth_bad_image);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return Source.failed(R.string.depth_bad_image);
        }
        if ("image/jpeg".equals(bounds.outMimeType)) {
            return Source.failed(R.string.depth_no_alpha);
        }
        // Never more than what covers the frame, nor twice its pixels for a very long image.
        final float cover = Math.max(frame.width / (float) bounds.outWidth,
                frame.height / (float) bounds.outHeight);
        int width = bounds.outWidth;
        int height = bounds.outHeight;
        if (cover < 1f) {
            width = Math.max(1, Math.round(width * cover));
            height = Math.max(1, Math.round(height * cover));
        }
        final double cap = 2d * frame.width * frame.height;
        if ((double) width * height > cap) {
            final double shrink = Math.sqrt(cap / ((double) width * height));
            width = Math.max(1, (int) (width * shrink));
            height = Math.max(1, (int) (height * shrink));
        }
        final BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = DepthImages.sample(bounds.outWidth, bounds.outHeight, width,
                height);
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bitmap;
        try (InputStream in = resolver.openInputStream(uri)) {
            bitmap = BitmapFactory.decodeStream(in, null, options);
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            return Source.failed(R.string.depth_bad_image);
        }
        if (bitmap == null) {
            return Source.failed(R.string.depth_bad_image);
        }
        if (!bitmap.hasAlpha()) {
            bitmap.recycle();
            return Source.failed(R.string.depth_no_alpha);
        }
        bitmap = DepthImages.scaleDown(bitmap, width, height, false);
        final DepthImages.Alpha alpha = DepthImages.scan(bitmap);
        if (!alpha.isCutOut()) {
            bitmap.recycle();
            return Source.failed(alpha.solid == 0 ? R.string.depth_empty_image
                    : R.string.depth_no_alpha);
        }
        final Source source = new Source();
        source.bitmap = bitmap;
        source.bounds.set(alpha.bounds);
        source.name = displayName(context, resolver, uri);
        return source;
    }

    private static String displayName(Context context, ContentResolver resolver, Uri uri) {
        try (Cursor cursor = resolver.query(uri, new String[] {OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getString(0);
            }
        } catch (RuntimeException e) {
            // Unnamed.
        }
        return context.getString(R.string.depth_import_image);
    }

    private boolean isCutting() {
        return mSegmenter != null;
    }

    /**
     * Auto cut: Magic Portrait's models find the subject in the wallpaper, and its alpha starts
     * the edit like an imported cut-out. Closing the studio cancels it.
     */
    private void autoCut() {
        if (!mAutoCut || !mReady || mSaving || isCutting() || mWallFile == null
                || mFrame == null) {
            return;
        }
        final PortraitSegmenter segmenter = new PortraitSegmenter(getApplicationContext());
        final File wallFile = mWallFile;
        final DepthClient.Frame frame = mFrame;
        final String name = getString(R.string.depth_tool_auto);
        try {
            mExecutor.execute(() -> {
                final Source source = autoCutInBackground(segmenter, wallFile, frame, name);
                mHandler.post(() -> onAutoCut(segmenter, source));
            });
        } catch (RejectedExecutionException e) {
            // Finishing.
            return;
        }
        mSegmenter = segmenter;
        showProgress(R.string.depth_auto_working);
        update();
    }

    /**
     * The models see the wallpaper the studio edits, at their own size; only their alpha is scaled
     * up, over the frame-size wallpaper. Null when cancelled.
     */
    private static Source autoCutInBackground(PortraitSegmenter segmenter, File wallFile,
            DepthClient.Frame frame, String name) {
        Bitmap input = null;
        Bitmap alpha = null;
        Bitmap cut = null;
        try {
            // Both sides at least the largest model input; the models squeeze it from there.
            final float scale = Math.min(1f, Math.max(
                    PortraitSegmenter.SOURCE_EDGE / (float) frame.width,
                    PortraitSegmenter.SOURCE_EDGE / (float) frame.height));
            input = DepthImages.decode(wallFile, Math.max(1, Math.round(frame.width * scale)),
                    Math.max(1, Math.round(frame.height * scale)), false);
            if (input == null) {
                return segmenter.isCancelled() ? null : Source.failed(R.string.depth_auto_failed);
            }
            alpha = segmenter.segment(input);
            input.recycle();
            input = null;
            if (segmenter.isCancelled()) {
                return null;
            }
            if (alpha == null) {
                return Source.failed(R.string.depth_auto_none);
            }
            cut = DepthImages.decode(wallFile, frame.width, frame.height, true);
            if (cut == null) {
                return Source.failed(R.string.depth_auto_failed);
            }
            SubjectEdit.cut(cut, alpha);
            alpha.recycle();
            alpha = null;
            final DepthImages.Alpha found = DepthImages.scan(cut);
            if (!found.isCutOut()) {
                return Source.failed(R.string.depth_auto_none);
            }
            final Source source = new Source();
            source.bitmap = cut;
            cut = null;
            source.bounds.set(found.bounds);
            source.name = name;
            source.auto = true;
            return source;
        } catch (IOException | RuntimeException | LinkageError | OutOfMemoryError e) {
            return segmenter.isCancelled() ? null : Source.failed(R.string.depth_auto_failed);
        } finally {
            for (Bitmap bitmap : new Bitmap[] {input, alpha, cut}) {
                if (bitmap != null) {
                    bitmap.recycle();
                }
            }
        }
    }

    private void onAutoCut(PortraitSegmenter segmenter, Source source) {
        if (mSegmenter == segmenter) {
            mSegmenter = null;
        }
        if (isDestroyed() || source == null) {
            if (source != null && source.bitmap != null) {
                source.bitmap.recycle();
            }
            return;
        }
        mMessageBox.setVisibility(View.GONE);
        onSource(source);
        update();
    }

    /** The photo picker, or the files app where there is none. */
    private void pickImage() {
        if (!mReady || mSaving) {
            return;
        }
        Intent intent = new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*");
        if (intent.resolveActivity(getPackageManager()) == null) {
            intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("image/*");
        }
        try {
            mPicker.launch(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.missing_app, Toast.LENGTH_SHORT).show();
        }
    }

    private void importImage(Uri uri) {
        if (!mReady || mFrame == null) {
            return;
        }
        final Context app = getApplicationContext();
        final DepthClient.Frame frame = mFrame;
        try {
            mExecutor.execute(() -> {
                final Source source = readSource(app, uri, frame);
                mHandler.post(() -> {
                    if (isDestroyed()) {
                        if (source.bitmap != null) {
                            source.bitmap.recycle();
                        }
                        return;
                    }
                    onSource(source);
                });
            });
        } catch (RejectedExecutionException e) {
            // Finishing.
        }
    }

    /**
     * Saves the subject: the full-size wallpaper cut by the edit, written as a PNG and handed to
     * System UI with the wallpaper's id, so a wallpaper changed meanwhile is refused.
     */
    private void apply() {
        if (!mReady || mSaving || !mCanvas.hasContent() || mFrame == null) {
            return;
        }
        // The save reads its own copy: Close or a new import recycles the canvas's meanwhile.
        final Bitmap live = mCanvas.source();
        final Bitmap source = live != null ? live.copy(Bitmap.Config.ARGB_8888, false) : null;
        if (live != null && source == null) {
            Toast.makeText(this, R.string.depth_error_invalid, Toast.LENGTH_LONG).show();
            return;
        }
        mSaving = true;
        update();
        final Context app = getApplicationContext();
        final SubjectEdit.State state = mCanvas.state();
        final File wallFile = mWallFile;
        final DepthClient.Frame frame = mFrame;
        final float density = mUi.density;
        try {
            mExecutor.execute(() -> {
                final int message = save(app, wallFile, frame, source, state, density);
                mHandler.post(() -> onSaved(message, wallFile));
            });
        } catch (RejectedExecutionException e) {
            mSaving = false;
            if (source != null) {
                source.recycle();
            }
        }
    }

    private static int save(Context context, File wallFile, DepthClient.Frame frame,
            Bitmap source, SubjectEdit.State state, float density) {
        File out = null;
        Bitmap cut = null;
        try {
            cut = DepthImages.decode(wallFile, frame.width, frame.height, true);
            if (cut == null) {
                return R.string.depth_error_invalid;
            }
            if (!SubjectEdit.compose(cut, source, state, density)) {
                return R.string.depth_error_empty;
            }
            out = DepthClient.temp(context, "depth-cut");
            try (OutputStream stream = new BufferedOutputStream(new FileOutputStream(out),
                    1 << 16)) {
                if (!cut.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                    return R.string.depth_error_invalid;
                }
            }
            cut.recycle();
            cut = null;
            return errorText(DepthClient.setSubject(context, out, frame.wallpaperId));
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            return R.string.depth_error_invalid;
        } finally {
            if (cut != null) {
                cut.recycle();
            }
            if (source != null) {
                source.recycle();
            }
            DepthImages.delete(out);
        }
    }

    private static int errorText(DepthClient.State result) {
        if (result == null) {
            return R.string.depth_error_service;
        }
        if (result.error == null) {
            return 0;
        }
        switch (result.error) {
            case DepthClient.ERROR_EMPTY:
                return R.string.depth_error_empty;
            case DepthClient.ERROR_STALE:
                return R.string.depth_error_stale;
            case DepthClient.ERROR_UNSUPPORTED:
                return R.string.depth_error_unsupported;
            default:
                return R.string.depth_error_invalid;
        }
    }

    private void onSaved(int message, File wallFile) {
        mSaving = false;
        if (isDestroyed()) {
            DepthImages.delete(wallFile);
            return;
        }
        if (message == 0) {
            Toast.makeText(this, R.string.depth_saved, Toast.LENGTH_SHORT).show();
            setResult(RESULT_OK);
            finish();
            return;
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        update();
    }
}
