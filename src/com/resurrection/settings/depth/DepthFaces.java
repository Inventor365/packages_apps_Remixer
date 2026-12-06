/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.LruCache;

import com.android.settings.R;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The lock screen's clock faces for the depth page: their names, the one in use, and pictures of
 * them drawn by System UI's preview provider, the Clock faces page's own renderer. Pictures load
 * one at a time off the main thread, the latest asked for first, and stay in a small cache.
 */
final class DepthFaces {
    /** Deck entries that aren't ClockStyle faces; style 0 is the system clock. */
    static final int STACKED = -1;
    static final int FRAMED = -2;
    static final int SYSTEM = 0;

    private static final String AUTHORITY = "com.android.systemui.clockfaces";
    private static final String METHOD_RENDER = "render";
    private static final String EXTRA_STYLE = "style";
    private static final String EXTRA_WIDTH = "width";
    private static final String EXTRA_HEIGHT_FRACTION = "height_fraction";
    private static final String EXTRA_PNG = "png";
    private static final String KEY_STYLE = Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_STYLE;
    /** A pixel this opaque belongs to the face. */
    private static final int SOLID = 24;
    private static final int CACHE_BYTES = 24 * 1024 * 1024;

    /** A face cropped to its pixels, which sit at {@link #bounds} of a frame this wide. */
    static final class Art {
        final Bitmap bitmap;
        final RectF bounds;
        final int frameWidth;
        final int generation;

        Art(Bitmap bitmap, RectF bounds, int frameWidth, int generation) {
            this.bitmap = bitmap;
            this.bounds = bounds;
            this.frameWidth = frameWidth;
            this.generation = generation;
        }
    }

    interface Listener {
        /** A picture of {@code style} came in, or couldn't be drawn. */
        void onFace(int style);
    }

    private final Context mContext;
    private final int mWidth;
    private final String[] mNames;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    /** Styles waiting to be drawn, the newest last; guarded by itself. */
    private final ArrayList<Integer> mPending = new ArrayList<>();
    /** Asked for and not delivered yet; main thread. */
    private final Set<Integer> mLoading = new HashSet<>();
    private final Set<Integer> mMissing = new HashSet<>();
    private final LruCache<Integer, Art> mArts = new LruCache<>(CACHE_BYTES) {
        @Override
        protected int sizeOf(Integer style, Art art) {
            return art.bitmap.getAllocationByteCount();
        }
    };
    private Listener mListener;
    private volatile int mGeneration;
    private boolean mClosed;

    /** Pictures {@code width} px wide, the width of the frame they're drawn on. */
    DepthFaces(Context context, int width) {
        mContext = context.getApplicationContext();
        mWidth = Math.max(16, width);
        mNames = context.getResources().getStringArray(R.array.clock_face_names);
    }

    void setListener(Listener listener) {
        mListener = listener;
    }

    /** The styles there are: 0, the system clock, to {@code count() - 1}. */
    int count() {
        return mNames.length;
    }

    CharSequence name(int entry) {
        return name(mContext, mNames, entry);
    }

    static CharSequence name(Context context, int entry) {
        return name(context, context.getResources().getStringArray(R.array.clock_face_names),
                entry);
    }

    private static CharSequence name(Context context, String[] names, int entry) {
        if (entry == STACKED) {
            return context.getString(R.string.depth_framing_stacked);
        }
        if (entry == FRAMED) {
            return context.getString(R.string.depth_framing_framed);
        }
        return entry > 0 && entry < names.length ? names[entry] : names[0];
    }

    static int current(Context context) {
        return Settings.Secure.getIntForUser(context.getContentResolver(), KEY_STYLE, SYSTEM,
                UserHandle.USER_CURRENT);
    }

    static boolean put(Context context, int style) {
        return Settings.Secure.putIntForUser(context.getContentResolver(), KEY_STYLE, style,
                UserHandle.USER_CURRENT);
    }

    /** The newest picture of {@code style}, maybe from before {@link #refresh}; null if none. */
    Art get(int style) {
        return style > 0 ? mArts.get(style) : null;
    }

    /** System UI couldn't draw {@code style}. */
    boolean missing(int style) {
        return mMissing.contains(style);
    }

    /** Draws {@code style} unless a current picture is there, ahead of earlier asks. */
    void request(int style) {
        if (style <= 0 || mClosed || mMissing.contains(style)) {
            return;
        }
        final Art art = mArts.get(style);
        if (art != null && art.generation == mGeneration) {
            return;
        }
        synchronized (mPending) {
            // Still waiting: to the front of the line.
            if (mPending.remove((Integer) style)) {
                mPending.add(style);
                return;
            }
        }
        if (mLoading.contains(style)) {
            // Being drawn now.
            return;
        }
        mLoading.add(style);
        synchronized (mPending) {
            mPending.add(style);
        }
        mExecutor.execute(this::drawNext);
    }

    /** Drops an ask that hasn't started. */
    void cancel(int style) {
        synchronized (mPending) {
            if (mPending.remove((Integer) style)) {
                mLoading.remove(style);
            }
        }
    }

    /**
     * The look may have changed on the Clock faces page: pictures stay until new ones replace
     * them, and asks draw them again.
     */
    void refresh() {
        mGeneration++;
        mMissing.clear();
    }

    void close() {
        mClosed = true;
        synchronized (mPending) {
            mPending.clear();
        }
        mExecutor.shutdown();
        mListener = null;
    }

    private void drawNext() {
        final int style;
        synchronized (mPending) {
            if (mPending.isEmpty()) {
                return;
            }
            style = mPending.remove(mPending.size() - 1);
        }
        final Art art = render(mContext, style, mWidth, mGeneration);
        mHandler.post(() -> deliver(style, art));
    }

    private void deliver(int style, Art art) {
        mLoading.remove(style);
        if (mClosed) {
            return;
        }
        if (art != null) {
            mArts.put(style, art);
        } else {
            mMissing.add(style);
        }
        if (mListener != null) {
            mListener.onFace(style);
        }
    }

    /**
     * {@code style} drawn on a frame {@code width} px wide, cropped to its pixels; null when
     * System UI couldn't draw it. Blocks on System UI.
     */
    static Art render(Context context, int style, int width, int generation) {
        final Bundle extras = new Bundle();
        extras.putInt(EXTRA_STYLE, style);
        extras.putInt(EXTRA_WIDTH, width);
        extras.putFloat(EXTRA_HEIGHT_FRACTION, 1f);
        final byte[] png;
        try {
            final Bundle result = context.getContentResolver().call(AUTHORITY, METHOD_RENDER,
                    null, extras);
            png = result != null ? result.getByteArray(EXTRA_PNG) : null;
        } catch (RuntimeException e) {
            // A System UI without the provider.
            return null;
        }
        if (png == null) {
            return null;
        }
        final Bitmap full = BitmapFactory.decodeByteArray(png, 0, png.length);
        if (full == null) {
            return null;
        }
        final int frameWidth = full.getWidth();
        final Rect box = solidBounds(full);
        if (box == null) {
            full.recycle();
            return null;
        }
        final Bitmap crop = Bitmap.createBitmap(full, box.left, box.top, box.width(),
                box.height());
        if (crop != full) {
            full.recycle();
        }
        return new Art(crop, new RectF(box), frameWidth, generation);
    }

    /** The box of {@code bitmap}'s pixels that are part of the face; null when there are none. */
    static Rect solidBounds(Bitmap bitmap) {
        final int w = bitmap.getWidth();
        final int h = bitmap.getHeight();
        final int[] row = new int[w];
        int left = w;
        int top = -1;
        int right = -1;
        int bottom = -1;
        for (int y = 0; y < h; y++) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1);
            int first = -1;
            int last = -1;
            for (int x = 0; x < w; x++) {
                if ((row[x] >>> 24) >= SOLID) {
                    if (first < 0) {
                        first = x;
                    }
                    last = x;
                }
            }
            if (first < 0) {
                continue;
            }
            if (top < 0) {
                top = y;
            }
            bottom = y;
            left = Math.min(left, first);
            right = Math.max(right, last);
        }
        return top < 0 ? null : new Rect(left, top, right + 1, bottom + 1);
    }
}
