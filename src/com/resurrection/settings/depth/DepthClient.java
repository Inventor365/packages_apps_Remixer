/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.content.Context;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.IOException;

/**
 * Remixer's side of System UI's depth provider, which owns the lock wallpaper copy and the stored
 * cut-out. Every call blocks on System UI: run them off the main thread. Files go through
 * descriptors on temp files in the cache, never through a shared path.
 */
final class DepthClient {
    static final String ENABLED = "rr_depth_enabled";
    /** Bumped by System UI for each new or removed subject. Remixer only watches it. */
    static final String SUBJECT_ID = "rr_depth_subject_id";
    static final String FRAMING = "rr_depth_framing";
    static final String PARALLAX = "rr_depth_parallax";
    static final String FADE = "rr_depth_fade";
    static final String OPACITY = "rr_depth_opacity";
    static final String AOD_REVEAL = "rr_depth_aod_reveal";
    static final String UNLOCK_LIFT = "rr_depth_unlock_lift";
    /** The clock's size and place over a depth wallpaper; see DepthClockAdjust. */
    static final String CLOCK_SIZE = "rr_depth_clock_size";
    static final String CLOCK_X = "rr_depth_clock_x";
    static final String CLOCK_Y = "rr_depth_clock_y";

    static final int DEFAULT_FRAMING = 0;
    static final int DEFAULT_PARALLAX = 1;
    static final int DEFAULT_FADE = 30;
    static final int DEFAULT_OPACITY = 100;

    static final String ERROR_INVALID = "invalid";
    static final String ERROR_EMPTY = "empty";
    static final String ERROR_STALE = "stale";
    static final String ERROR_UNSUPPORTED = "unsupported";

    private static final Uri URI = Uri.parse("content://com.android.systemui.depth");
    private static final String EXTRA_FD = "fd";
    private static final String EXTRA_WALLPAPER_ID = "wallpaper_id";
    private static final int WRITE = ParcelFileDescriptor.MODE_WRITE_ONLY
            | ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE;

    private DepthClient() {}

    /** What System UI holds: the lock wallpaper and the subject cut for it. */
    static final class State {
        final boolean supported;
        final int wallpaperId;
        final int width;
        final int height;
        final int subjectId;
        final boolean hasSubject;
        final boolean stale;
        /** The subject's bounds in display px; empty without a subject. */
        final Rect bounds;
        /** Set when a write stored nothing. */
        final String error;

        private State(Bundle b) {
            supported = b.getBoolean("supported");
            wallpaperId = b.getInt(EXTRA_WALLPAPER_ID, -1);
            width = b.getInt("width");
            height = b.getInt("height");
            subjectId = b.getInt("subject_id");
            hasSubject = b.getBoolean("has_subject");
            stale = b.getBoolean("stale");
            final Rect rect = b.getParcelable("bounds", Rect.class);
            bounds = rect != null ? rect : new Rect();
            error = b.getString("error");
        }

        static State of(Bundle bundle) {
            return bundle != null ? new State(bundle) : null;
        }

        /** A subject System UI shows: there, and cut for this wallpaper. */
        boolean usable() {
            return supported && hasSubject && !stale;
        }
    }

    /** The lock wallpaper's frame: the display size it is drawn at, and its id. */
    static final class Frame {
        final int width;
        final int height;
        final int wallpaperId;

        Frame(int width, int height, int wallpaperId) {
            this.width = width;
            this.height = height;
            this.wallpaperId = wallpaperId;
        }
    }

    static State state(Context context) {
        return State.of(call(context, "state", new Bundle()));
    }

    /** Writes the lock wallpaper, as the lock screen draws it, to {@code png}. */
    static Frame wallpaper(Context context, File png) {
        final Bundle result = withFile(context, "wallpaper", png, WRITE, new Bundle());
        if (result == null || result.getInt("width") <= 0 || result.getInt("height") <= 0) {
            return null;
        }
        return new Frame(result.getInt("width"), result.getInt("height"),
                result.getInt(EXTRA_WALLPAPER_ID, -1));
    }

    /** Writes the stored cut-out, full frame, to {@code png}; null without one. */
    static State subject(Context context, File png) {
        return State.of(withFile(context, "subject", png, WRITE, new Bundle()));
    }

    /** Stores {@code png}, a full-frame cut-out with alpha, for this wallpaper. */
    static State setSubject(Context context, File png, int wallpaperId) {
        final Bundle extras = new Bundle();
        extras.putInt(EXTRA_WALLPAPER_ID, wallpaperId);
        return State.of(withFile(context, "setSubject", png,
                ParcelFileDescriptor.MODE_READ_ONLY, extras));
    }

    static State clear(Context context) {
        return State.of(call(context, "clear", new Bundle()));
    }

    /** A fresh temp file in the cache for one transfer; the caller deletes it. */
    static File temp(Context context, String prefix) throws IOException {
        return File.createTempFile(prefix, ".png", context.getCacheDir());
    }

    private static Bundle withFile(Context context, String method, File file, int mode,
            Bundle extras) {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, mode)) {
            extras.putParcelable(EXTRA_FD, fd);
            return call(context, method, extras);
        } catch (IOException e) {
            return null;
        }
    }

    private static Bundle call(Context context, String method, Bundle extras) {
        try {
            return context.getContentResolver().call(URI, method, null, extras);
        } catch (RuntimeException e) {
            // No provider (an older System UI), or it refused us.
            return null;
        }
    }
}
