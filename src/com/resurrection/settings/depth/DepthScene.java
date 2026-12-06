/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.WindowManager;

import com.android.systemui.rr.depth.render.DepthEdge;

import java.io.File;
import java.io.IOException;

/**
 * What the depth page shows: System UI's state, and the lock wallpaper and subject decoded for
 * the stage. The bitmaps are software ARGB at stage size, shared by the stage and the framing
 * deck, and recycled when the page's view goes or a newer scene replaces them.
 */
final class DepthScene {
    /** The rim the wake's light sweeps along, in the phone's dp. */
    private static final float EDGE_DP = 2.5f;

    /** Null when System UI didn't answer. */
    final DepthClient.State state;
    final Bitmap wallpaper;
    final int wallpaperId;
    /** The subject over the whole frame; null without a usable one. */
    final Bitmap subject;
    final int subjectId;
    /** The subject's outline, for the wake's rim sweep. */
    final DepthEdge edge;
    /** The cut-out on a checkerboard, for the Edit subject row. */
    final Bitmap thumb;
    /** Where the subject gets wide, as a share of the frame's height; -1 without one. */
    final float wide;

    private DepthScene(DepthClient.State state, Bitmap wallpaper, int wallpaperId, Bitmap subject,
            int subjectId, DepthEdge edge, Bitmap thumb, float wide) {
        this.state = state;
        this.wallpaper = wallpaper;
        this.wallpaperId = wallpaperId;
        this.subject = subject;
        this.subjectId = subjectId;
        this.edge = edge;
        this.thumb = thumb;
        this.wide = wide;
    }

    /** The lock screen frame {@code scene} is drawn for: System UI's, else this display's. */
    static void frame(Context context, DepthScene scene, Point out) {
        final DepthClient.State state = scene != null ? scene.state : null;
        if (state != null && state.width > 0 && state.height > 0) {
            out.set(state.width, state.height);
            return;
        }
        final Rect bounds = context.getSystemService(WindowManager.class)
                .getMaximumWindowMetrics().getBounds();
        out.set(Math.max(1, Math.min(bounds.width(), bounds.height())),
                Math.max(1, Math.max(bounds.width(), bounds.height())));
    }

    /** A background load: what changed since the scene it started from. */
    static final class Loaded {
        DepthClient.State state;
        Bitmap wallpaper;
        int wallpaperId = Integer.MIN_VALUE;
        boolean keepWallpaper;
        Bitmap subject;
        int subjectId = Integer.MIN_VALUE;
        DepthEdge edge;
        Bitmap thumb;
        float wide = -1f;
        boolean keepSubject;

        void recycle() {
            recycleBitmap(wallpaper);
            recycleBitmap(subject);
            if (edge != null) {
                edge.recycle();
            }
        }
    }

    /**
     * Asks System UI what it holds and decodes only what changed: a wallpaper or subject with
     * the id {@code current} already has is kept. Blocks; run it off the main thread.
     */
    static Loaded load(Context context, DepthScene current, int screenHeight, int thumbPx,
            float density) {
        return load(context, current, screenHeight, thumbPx, density, true);
    }

    /** As above; {@code withEdge} off skips the wake's rim, and a 0 thumbnail size skips it. */
    static Loaded load(Context context, DepthScene current, int screenHeight, int thumbPx,
            float density, boolean withEdge) {
        final Loaded loaded = new Loaded();
        final DepthClient.State state = DepthClient.state(context);
        loaded.state = state;
        if (state == null || !state.supported || state.width <= 0 || state.height <= 0) {
            return loaded;
        }
        final int height = screenHeight;
        final int width = Math.max(1, Math.round(screenHeight * state.width
                / (float) state.height));
        if (current != null && current.wallpaper != null
                && current.wallpaperId == state.wallpaperId) {
            loaded.keepWallpaper = true;
        } else {
            File file = null;
            try {
                file = DepthClient.temp(context, "depth-wall");
                final DepthClient.Frame frame = DepthClient.wallpaper(context, file);
                if (frame != null) {
                    loaded.wallpaper = DepthImages.decode(file, width, height, false);
                    loaded.wallpaperId = frame.wallpaperId;
                }
            } catch (IOException e) {
                // No wallpaper on the stage this time.
            } finally {
                DepthImages.delete(file);
            }
        }
        if (!state.usable()) {
            return loaded;
        }
        if (current != null && current.subject != null && current.subjectId == state.subjectId) {
            loaded.keepSubject = true;
            return loaded;
        }
        File file = null;
        try {
            file = DepthClient.temp(context, "depth-subject");
            final DepthClient.State stored = DepthClient.subject(context, file);
            if (stored == null) {
                return loaded;
            }
            final Bitmap subject = DepthImages.decode(file, width, height, false);
            if (subject == null) {
                return loaded;
            }
            loaded.subject = subject;
            loaded.subjectId = stored.subjectId;
            loaded.wide = DepthClockFit.wideRow(subject);
            final int w = subject.getWidth();
            final int h = subject.getHeight();
            final float edgePx = Math.max(1.5f, EDGE_DP * density * w / (float) state.width);
            try {
                loaded.edge = withEdge ? DepthEdge.build(subject, new Rect(0, 0, w, h),
                        new Point(w, h), edgePx) : null;
            } catch (RuntimeException | OutOfMemoryError e) {
                loaded.edge = null;
            }
            loaded.thumb = thumb(subject, stored.bounds, stored.width, stored.height, thumbPx,
                    density);
        } catch (IOException e) {
            // Shown without a subject.
        } finally {
            DepthImages.delete(file);
        }
        return loaded;
    }

    /** The cut-out fitted into a square on the see-through checkerboard. */
    private static Bitmap thumb(Bitmap subject, Rect bounds, int frameWidth, int frameHeight,
            int size, float density) {
        if (bounds.isEmpty() || frameWidth <= 0 || frameHeight <= 0 || size <= 0) {
            return null;
        }
        final float sx = subject.getWidth() / (float) frameWidth;
        final float sy = subject.getHeight() / (float) frameHeight;
        final Rect src = new Rect(Math.round(bounds.left * sx), Math.round(bounds.top * sy),
                Math.round(bounds.right * sx), Math.round(bounds.bottom * sy));
        if (!src.intersect(0, 0, subject.getWidth(), subject.getHeight()) || src.isEmpty()) {
            return null;
        }
        final Bitmap thumb = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(thumb);
        final CheckerDrawable checker = new CheckerDrawable(density);
        checker.setBounds(0, 0, size, size);
        checker.draw(canvas);
        final float pad = size * 0.08f;
        final float scale = Math.min((size - 2 * pad) / src.width(),
                (size - 2 * pad) / src.height());
        final float w = src.width() * scale;
        final float h = src.height() * scale;
        canvas.drawBitmap(subject, src, new RectF((size - w) / 2f, (size - h) / 2f,
                (size + w) / 2f, (size + h) / 2f), new Paint(Paint.FILTER_BITMAP_FLAG));
        return thumb;
    }

    /** The scene a load leads to from {@code current}; the caller recycles what it dropped. */
    static DepthScene from(DepthScene current, Loaded loaded) {
        final boolean keepWall = loaded.keepWallpaper && current != null;
        final boolean keepSubject = loaded.keepSubject && current != null;
        return new DepthScene(loaded.state,
                keepWall ? current.wallpaper : loaded.wallpaper,
                keepWall ? current.wallpaperId : loaded.wallpaperId,
                keepSubject ? current.subject : loaded.subject,
                keepSubject ? current.subjectId : loaded.subjectId,
                keepSubject ? current.edge : loaded.edge,
                keepSubject ? current.thumb : loaded.thumb,
                keepSubject ? current.wide : loaded.wide);
    }

    /** Recycles what this scene holds and {@code next} doesn't. */
    void recycleExcept(DepthScene next) {
        if (next == null || next.wallpaper != wallpaper) {
            recycleBitmap(wallpaper);
        }
        if (next == null || next.subject != subject) {
            recycleBitmap(subject);
        }
        // The thumbnail is left to the GC: a row may hold it until the list rebinds.
        if (edge != null && (next == null || next.edge != edge)) {
            edge.recycle();
        }
    }

    private static void recycleBitmap(Bitmap bitmap) {
        if (bitmap != null && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
    }
}
