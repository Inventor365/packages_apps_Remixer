/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.aod;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.util.AttributeSet;
import android.view.View;

import com.android.settings.R;

import java.util.Calendar;

public class AodPreviewView extends View {
    private static final String AUTHORITY = "com.android.systemui.clockfaces";
    private static final float SCREEN_RATIO = 19.5f / 9f;
    private static final float REGION = 0.62f;
    private static final float CAPTION_TOP = 0.8f;
    private static final float OFF_ALPHA = 0.35f;
    private static final int RENDER_WIDTH = 720;
    private static final String[] SYSTEM_KEYS = {AodSettings.KEY_MODE, AodSettings.KEY_FROM,
            AodSettings.KEY_TO};
    private static final String[] SECURE_KEYS = {Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_STYLE,
            Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_AOD_STYLE, Settings.Secure.DOZE_ALWAYS_ON};

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mBitmap = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF mRect = new RectF();
    private final RectF mScreen = new RectF();
    private final float mDensity;

    private Bitmap mFace;
    private int mStyle = Integer.MIN_VALUE;
    private int mGeneration;
    private boolean mShowing;
    private String mCaption;

    private final ContentObserver mObserver = new ContentObserver(mHandler) {
        @Override
        public void onChange(boolean selfChange) {
            update(false);
        }
    };

    public AodPreviewView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mDensity = getResources().getDisplayMetrics().density;
        mStroke.setStyle(Paint.Style.STROKE);
        mText.setTextAlign(Paint.Align.CENTER);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ContentResolver cr = getContext().getContentResolver();
        for (String key : SYSTEM_KEYS) {
            cr.registerContentObserver(Settings.System.getUriFor(key), false, mObserver,
                    UserHandle.USER_ALL);
        }
        for (String key : SECURE_KEYS) {
            cr.registerContentObserver(Settings.Secure.getUriFor(key), false, mObserver,
                    UserHandle.USER_ALL);
        }
        update(false);
    }

    @Override
    protected void onDetachedFromWindow() {
        getContext().getContentResolver().unregisterContentObserver(mObserver);
        super.onDetachedFromWindow();
    }

    public void refresh() {
        update(true);
    }

    private void update(boolean reload) {
        Context context = getContext();
        ContentResolver cr = context.getContentResolver();
        int faces = getResources().getStringArray(R.array.clock_face_names).length;
        int lock = Settings.Secure.getIntForUser(cr,
                Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_STYLE, 0, UserHandle.USER_CURRENT);
        int aod = Settings.Secure.getIntForUser(cr,
                Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_AOD_STYLE, 0, UserHandle.USER_CURRENT);
        int style = lock > 0 && aod > 0 && aod < faces ? aod : lock;
        mShowing = AodSettings.showsNow(context);
        mCaption = AodSettings.summary(context);
        if (reload || style != mStyle) {
            mStyle = style;
            render(style);
        }
        invalidate();
    }

    private void render(int style) {
        final int generation = ++mGeneration;
        if (style <= 0) {
            mFace = null;
            return;
        }
        new Thread(() -> {
            Bitmap bitmap = null;
            try {
                Bundle extras = new Bundle();
                extras.putInt("style", style);
                extras.putInt("width", RENDER_WIDTH);
                extras.putFloat("height_fraction", REGION);
                extras.putBoolean("dozing", true);
                Bundle result = getContext().getContentResolver()
                        .call(AUTHORITY, "render", null, extras);
                byte[] png = result != null ? result.getByteArray("png") : null;
                if (png != null) {
                    bitmap = BitmapFactory.decodeByteArray(png, 0, png.length);
                }
            } catch (Exception e) {
                bitmap = null;
            }
            final Bitmap done = bitmap;
            mHandler.post(() -> {
                if (generation != mGeneration) return;
                mFace = done;
                invalidate();
            });
        }, "AodFace").start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float height = getHeight() - getPaddingTop() - getPaddingBottom();
        float width = Math.min(getWidth() - getPaddingStart() - getPaddingEnd(),
                height / SCREEN_RATIO);
        height = width * SCREEN_RATIO;
        float left = (getWidth() - width) / 2f;
        float top = (getHeight() - height) / 2f;
        mScreen.set(left, top, left + width, top + height);
        float radius = 22 * mDensity;
        mFill.setColor(Color.BLACK);
        canvas.drawRoundRect(mScreen, radius, radius, mFill);
        mStroke.setStrokeWidth(mDensity);
        mStroke.setColor(0x33FFFFFF);
        canvas.drawRoundRect(mScreen, radius, radius, mStroke);

        int layer = canvas.saveLayerAlpha(mScreen, Math.round(255 * (mShowing ? 1f : OFF_ALPHA)));
        canvas.clipRect(mScreen);
        if (mFace != null) {
            mRect.set(mScreen.left, mScreen.top, mScreen.right,
                    mScreen.top + width * mFace.getHeight() / mFace.getWidth());
            canvas.drawBitmap(mFace, null, mRect, mBitmap);
        } else if (mStyle <= 0) {
            drawSystemClock(canvas);
        }
        canvas.restoreToCount(layer);
        drawCaption(canvas);
    }

    private void drawSystemClock(Canvas canvas) {
        String time = DateFormat.format(DateFormat.is24HourFormat(getContext()) ? "HH:mm" : "h:mm",
                Calendar.getInstance()).toString();
        mText.setColor(Color.WHITE);
        mText.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        mText.setTextSize(mScreen.width() * 0.3f);
        canvas.drawText(time, mScreen.centerX(),
                mScreen.top + mScreen.height() * 0.12f - mText.ascent(), mText);
    }

    private void drawCaption(Canvas canvas) {
        if (mCaption == null) return;
        mText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        mText.setTextSize(11 * mDensity);
        float room = mScreen.width() - 24 * mDensity;
        float textWidth = mText.measureText(mCaption);
        if (textWidth > room) {
            mText.setTextSize(11 * mDensity * room / textWidth);
            textWidth = room;
        }
        float pad = 8 * mDensity;
        float h = mText.getTextSize() + pad;
        float w = textWidth + pad * 2;
        float x = mScreen.centerX() - w / 2f;
        float y = mScreen.top + mScreen.height() * CAPTION_TOP;
        mRect.set(x, y, x + w, y + h);
        mFill.setColor(0x1FFFFFFF);
        canvas.drawRoundRect(mRect, h / 2f, h / 2f, mFill);
        mText.setColor(mShowing ? Color.WHITE : 0x99FFFFFF);
        canvas.drawText(mCaption, mScreen.centerX(),
                y + h / 2f - (mText.descent() + mText.ascent()) / 2f, mText);
    }
}
