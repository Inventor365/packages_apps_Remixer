/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;

import java.io.File;
import java.nio.ByteBuffer;

/** Decoding and mask helpers for the depth page and studio. All of it runs off the main thread. */
final class DepthImages {
    private DepthImages() {}

    /**
     * Decodes {@code file} about {@code width} x {@code height}: a power-of-two sample that stays
     * at or above the target, then an exact scale down. Software ARGB, so it can be read back.
     */
    static Bitmap decode(File file, int width, int height, boolean mutable) {
        final BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        final BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample(bounds.outWidth, bounds.outHeight, width, height);
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inMutable = mutable;
        final Bitmap bitmap;
        try {
            bitmap = BitmapFactory.decodeFile(file.getPath(), options);
        } catch (OutOfMemoryError e) {
            return null;
        }
        return bitmap != null ? scaleDown(bitmap, width, height, mutable) : null;
    }

    /** The largest power of two that keeps both sides at or above the target. */
    static int sample(int width, int height, int targetWidth, int targetHeight) {
        int sample = 1;
        while (width / (sample * 2) >= targetWidth && height / (sample * 2) >= targetHeight) {
            sample *= 2;
        }
        return sample;
    }

    /** Scales {@code bitmap} down to the target when it is bigger; recycles the original. */
    static Bitmap scaleDown(Bitmap bitmap, int width, int height, boolean mutable) {
        if (bitmap.getWidth() <= width * 1.02f && bitmap.getHeight() <= height * 1.02f) {
            return bitmap;
        }
        Bitmap scaled = Bitmap.createScaledBitmap(bitmap, width, height, true);
        if (mutable && !scaled.isMutable()) {
            final Bitmap copy = scaled.copy(Bitmap.Config.ARGB_8888, true);
            if (scaled != bitmap) {
                scaled.recycle();
            }
            scaled = copy;
        }
        if (scaled != bitmap) {
            bitmap.recycle();
        }
        return scaled;
    }

    /** How much of an image is see-through, and where the rest of it is. */
    static final class Alpha {
        /** Pixels under half alpha. */
        int clear;
        /** Pixels at half alpha or more. */
        int solid;
        /** Where alpha reaches 16, in the image's own px; empty when it never does. */
        final Rect bounds = new Rect();

        /** A cut-out: at least 1% see-through, and something left. */
        boolean isCutOut() {
            final int total = clear + solid;
            return total > 0 && solid > 0 && clear >= total / 100;
        }
    }

    static Alpha scan(Bitmap bitmap) {
        final Alpha alpha = new Alpha();
        final int width = bitmap.getWidth();
        final int height = bitmap.getHeight();
        final int[] row = new int[width];
        int left = width;
        int top = height;
        int right = -1;
        int bottom = -1;
        for (int y = 0; y < height; y++) {
            bitmap.getPixels(row, 0, width, 0, y, width, 1);
            for (int x = 0; x < width; x++) {
                final int a = row[x] >>> 24;
                if (a < 128) {
                    alpha.clear++;
                } else {
                    alpha.solid++;
                }
                if (a >= 16) {
                    if (x < left) left = x;
                    if (x > right) right = x;
                    if (y < top) top = y;
                    bottom = y;
                }
            }
        }
        if (right >= left && bottom >= top) {
            alpha.bounds.set(left, top, right + 1, bottom + 1);
        }
        return alpha;
    }

    /** True when an ALPHA_8 mask has anything at or above {@code min}. */
    static boolean hasAlpha(Bitmap mask, int min) {
        final int height = mask.getHeight();
        final int width = mask.getWidth();
        final int stride = mask.getRowBytes();
        final byte[] bytes = new byte[stride * height];
        mask.copyPixelsToBuffer(ByteBuffer.wrap(bytes));
        for (int y = 0; y < height; y++) {
            final int row = y * stride;
            for (int x = 0; x < width; x++) {
                if ((bytes[row + x] & 0xFF) >= min) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Feathers ALPHA_8 {@code src} into {@code dst} (the same size, or the same bitmap) with three
     * box passes of {@code radius} px, close to a Gaussian. Edges repeat, so a subject cut by the
     * frame stays solid there. A radius under 1 copies.
     */
    static void blurAlpha(Bitmap src, Bitmap dst, int radius) {
        final int width = src.getWidth();
        final int height = src.getHeight();
        final int stride = src.getRowBytes();
        final byte[] a = new byte[stride * height];
        src.copyPixelsToBuffer(ByteBuffer.wrap(a));
        if (radius >= 1) {
            final byte[] b = new byte[stride * height];
            for (int pass = 0; pass < 3; pass++) {
                boxRows(a, b, width, height, stride, radius);
                boxColumns(b, a, width, height, stride, radius);
            }
        } else if (src == dst) {
            return;
        }
        dst.copyPixelsFromBuffer(ByteBuffer.wrap(a));
    }

    private static void boxRows(byte[] src, byte[] dst, int width, int height, int stride,
            int r) {
        final int div = 2 * r + 1;
        for (int y = 0; y < height; y++) {
            final int row = y * stride;
            int sum = 0;
            for (int i = -r; i <= r; i++) {
                sum += src[row + clamp(i, width)] & 0xFF;
            }
            for (int x = 0; x < width; x++) {
                dst[row + x] = (byte) ((sum + r) / div);
                sum += (src[row + clamp(x + r + 1, width)] & 0xFF)
                        - (src[row + clamp(x - r, width)] & 0xFF);
            }
        }
    }

    private static void boxColumns(byte[] src, byte[] dst, int width, int height, int stride,
            int r) {
        final int div = 2 * r + 1;
        for (int x = 0; x < width; x++) {
            int sum = 0;
            for (int i = -r; i <= r; i++) {
                sum += src[clamp(i, height) * stride + x] & 0xFF;
            }
            for (int y = 0; y < height; y++) {
                dst[y * stride + x] = (byte) ((sum + r) / div);
                sum += (src[clamp(y + r + 1, height) * stride + x] & 0xFF)
                        - (src[clamp(y - r, height) * stride + x] & 0xFF);
            }
        }
    }

    private static int clamp(int i, int size) {
        return i < 0 ? 0 : (i >= size ? size - 1 : i);
    }

    static void delete(File file) {
        if (file != null) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }
}
