/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.depth;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.android.internal.policy.SystemBarUtils;
import com.android.settings.R;
import com.android.systemui.rr.depth.render.DepthClockAdjust;
import com.android.systemui.rr.depth.render.DepthClockFace;
import com.android.systemui.rr.depth.render.DepthClockView;
import com.android.systemui.rr.depth.render.DepthStageDrawer;

import java.util.ArrayList;
import java.util.List;

/**
 * The Clock card: the depth layouts, the face in use, the system clock and every other lock
 * screen face, each drawn small over the user's own lock screen and fitted to the subject; then
 * whether a face sits behind the subject or in front. The page saves what's picked.
 */
public class DepthClockPreference extends Preference {
    interface Listener {
        void onEntryPicked(int entry);

        void onLayerPicked(boolean inFront);
    }

    private static final int CARD_DP = 74;
    private static final int GAP_DP = 10;
    private static final int[] LAYERS = {R.string.depth_clock_behind,
            R.string.depth_framing_in_front};

    private final DeckAdapter mAdapter = new DeckAdapter();
    private final Point mFrame = new Point();
    private DepthUi mUi;
    private DepthFaces mFaces;
    private DepthScene mScene;
    private DepthClockView mClock;
    private Listener mListener;
    private int[] mEntries = new int[0];
    private int mFade = DepthClient.DEFAULT_FADE;
    private int mOpacity = DepthClient.DEFAULT_OPACITY;
    private int mFraming = DepthClient.DEFAULT_FRAMING;
    private int mStyle = DepthFaces.SYSTEM;
    private int mSize = DepthClockAdjust.DEFAULT_SIZE;
    private int mX;
    private int mY;
    private RecyclerView mDeck;
    private TextView[] mLayers = new TextView[0];
    private boolean mScrolled;

    public DepthClockPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.remixer_depth_clock);
        setSelectable(false);
        setPersistent(false);
        DepthScene.frame(context, null, mFrame);
    }

    void setListener(Listener listener) {
        mListener = listener;
    }

    /** The faces' pictures. The deck puts the face in use right after the depth layouts. */
    void setFaces(DepthFaces faces) {
        mFaces = faces;
        mEntries = faces != null ? order(faces.count(), DepthFaces.current(getContext()))
                : new int[0];
        mScrolled = false;
        mAdapter.notifyDataSetChanged();
    }

    void setScene(DepthScene scene, DepthClockView clock) {
        mScene = scene;
        mClock = clock;
        DepthScene.frame(getContext(), scene, mFrame);
        mAdapter.notifyDataSetChanged();
    }

    void setLook(int fade, int opacity) {
        if (fade != mFade || opacity != mOpacity) {
            mFade = fade;
            mOpacity = opacity;
            invalidateThumbs();
        }
    }

    /** What's saved: the framing, the face in use, and the clock's size and place. */
    void setState(int framing, int style, int size, int x, int y) {
        if (framing == mFraming && style == mStyle && size == mSize && x == mX && y == mY) {
            return;
        }
        mFraming = framing;
        mStyle = style;
        mSize = size;
        mX = x;
        mY = y;
        updateLayers();
        markSelected();
        invalidateThumbs();
        scrollToSelected();
    }

    /** The deck entry the lock screen shows now. */
    int selectedEntry() {
        if (mFraming == DepthClockFace.FRAMING_STACKED) {
            return DepthFaces.STACKED;
        }
        if (mFraming == DepthClockFace.FRAMING_FRAMED) {
            return DepthFaces.FRAMED;
        }
        return mStyle > 0 && mFaces != null && mStyle < mFaces.count() ? mStyle
                : DepthFaces.SYSTEM;
    }

    /** A picture of {@code style} came in. */
    void onFace(int style) {
        invalidateThumbs();
    }

    /** The minute changed, or pictures did: the cards draw again. */
    void invalidateThumbs() {
        if (mDeck == null) {
            return;
        }
        for (int i = 0; i < mDeck.getChildCount(); i++) {
            final RecyclerView.ViewHolder holder = mDeck.getChildViewHolder(mDeck.getChildAt(i));
            if (holder instanceof CardHolder card) {
                card.thumb.invalidate();
            }
        }
    }

    /** Asks again for the pictures on screen, after the faces were refreshed. */
    void rebind() {
        mAdapter.notifyDataSetChanged();
    }

    private static int[] order(int count, int yours) {
        final List<Integer> entries = new ArrayList<>();
        entries.add(DepthFaces.STACKED);
        entries.add(DepthFaces.FRAMED);
        if (yours > 0 && yours < count) {
            entries.add(yours);
        }
        entries.add(DepthFaces.SYSTEM);
        for (int style = 1; style < count; style++) {
            if (style != yours) {
                entries.add(style);
            }
        }
        final int[] out = new int[entries.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = entries.get(i);
        }
        return out;
    }

    private int indexOf(int entry) {
        for (int i = 0; i < mEntries.length; i++) {
            if (mEntries[i] == entry) {
                return i;
            }
        }
        return -1;
    }

    /** Behind or in front, for a face that isn't a depth layout. */
    private int layer() {
        return mFraming == DepthClockFace.FRAMING_IN_FRONT ? DepthClockFace.FRAMING_IN_FRONT
                : DepthClockFace.FRAMING_BEHIND;
    }

    private boolean ownLayout() {
        return mFraming == DepthClockFace.FRAMING_STACKED
                || mFraming == DepthClockFace.FRAMING_FRAMED;
    }

    /** The size and place a card shows: what's saved for the chosen one, else its fit. */
    private int[] adjustFor(int entry, DepthFaces.Art art) {
        if (entry == selectedEntry()) {
            return new int[] {mSize, mX, mY};
        }
        if (art != null && mScene != null) {
            return DepthClockFit.fit(art, mScene.wide, mFrame.y / (float) mFrame.x);
        }
        return new int[] {DepthClockAdjust.DEFAULT_SIZE, 0, 0};
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        final Context context = getContext();
        mUi = new DepthUi(context);
        final boolean enabled = isEnabled();
        final RecyclerView deck = (RecyclerView) holder.findViewById(R.id.depth_faces);
        if (deck != mDeck) {
            mDeck = deck;
            deck.setLayoutManager(new LinearLayoutManager(context, RecyclerView.HORIZONTAL,
                    false));
            deck.setItemAnimator(null);
            if (deck.getItemDecorationCount() == 0) {
                final int gap = mUi.dp(GAP_DP);
                deck.addItemDecoration(new RecyclerView.ItemDecoration() {
                    @Override
                    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view,
                            @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
                        outRect.set(parent.getChildAdapterPosition(view) > 0 ? gap : 0, 0, 0,
                                0);
                    }
                });
            }
            deck.setAdapter(mAdapter);
            mScrolled = false;
        }
        deck.setAlpha(enabled ? 1f : 0.5f);

        final LinearLayout track = (LinearLayout) holder.findViewById(R.id.depth_layers);
        final GradientDrawable shape = new GradientDrawable();
        shape.setColor(mUi.track);
        shape.setStroke(Math.round(mUi.density), mUi.outline);
        shape.setCornerRadius(23 * mUi.density);
        track.setBackground(shape);
        track.setAlpha(enabled ? 1f : 0.5f);
        track.removeAllViews();
        mLayers = new TextView[LAYERS.length];
        for (int i = 0; i < LAYERS.length; i++) {
            final boolean inFront = i == 1;
            final TextView segment = mUi.pill(context, context.getString(LAYERS[i]),
                    DepthUi.selected(mUi.accent, Color.TRANSPARENT), null,
                    DepthUi.selected(mUi.onAccent, mUi.muted), 38, 700);
            final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    mUi.dp(38), 1f);
            lp.setMarginStart(i == 0 ? 0 : mUi.dp(4));
            segment.setPadding(0, 0, 0, 0);
            segment.setOnClickListener(v -> {
                if (mListener != null) {
                    mListener.onLayerPicked(inFront);
                }
            });
            segment.setAccessibilityDelegate(DepthUi.RADIO);
            track.addView(segment, lp);
            mLayers[i] = segment;
        }
        updateLayers();
        scrollToSelected();
    }

    private void updateLayers() {
        final boolean own = ownLayout();
        for (int i = 0; i < mLayers.length; i++) {
            mLayers[i].setEnabled(isEnabled() && !own);
            mLayers[i].setSelected(!own && (i == 1) == (layer()
                    == DepthClockFace.FRAMING_IN_FRONT));
        }
    }

    private void markSelected() {
        if (mDeck == null) {
            return;
        }
        final int selected = selectedEntry();
        for (int i = 0; i < mDeck.getChildCount(); i++) {
            final RecyclerView.ViewHolder holder = mDeck.getChildViewHolder(mDeck.getChildAt(i));
            if (holder instanceof CardHolder card) {
                card.itemView.setSelected(card.entry == selected);
            }
        }
    }

    /** Once per page: brings the chosen card into view if the deck starts without it. */
    private void scrollToSelected() {
        if (mScrolled || mDeck == null || mEntries.length == 0) {
            return;
        }
        mScrolled = true;
        final int position = indexOf(selectedEntry());
        if (position > 2) {
            ((LinearLayoutManager) mDeck.getLayoutManager()).scrollToPositionWithOffset(
                    position - 1, 0);
        }
    }

    private final class DeckAdapter extends RecyclerView.Adapter<CardHolder> {
        @NonNull
        @Override
        public CardHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new CardHolder(parent.getContext());
        }

        @Override
        public void onBindViewHolder(@NonNull CardHolder holder, int position) {
            holder.bind(mEntries[position]);
        }

        @Override
        public int getItemCount() {
            return mEntries.length;
        }

        @Override
        public void onViewRecycled(@NonNull CardHolder holder) {
            if (mFaces != null) {
                mFaces.cancel(holder.entry);
            }
        }
    }

    /** A face's thumbnail and name; the whole card is the button. */
    private final class CardHolder extends RecyclerView.ViewHolder {
        final FaceThumb thumb;
        final TextView name;
        int entry;

        CardHolder(Context context) {
            super(new LinearLayout(context));
            final DepthUi ui = mUi != null ? mUi : new DepthUi(context);
            final LinearLayout card = (LinearLayout) itemView;
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setLayoutParams(new RecyclerView.LayoutParams(ui.dp(CARD_DP),
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            final GradientDrawable mask = new GradientDrawable();
            mask.setColor(Color.WHITE);
            mask.setCornerRadius(14 * ui.density);
            card.setBackground(new RippleDrawable(ColorStateList.valueOf(ui.ripple), null,
                    mask));
            card.setAccessibilityDelegate(DepthUi.RADIO);
            thumb = new FaceThumb(context, ui);
            card.addView(thumb, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            name = new TextView(context);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            name.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
            name.setTextColor(ui.text);
            name.setGravity(Gravity.CENTER_HORIZONTAL);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            final LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nameLp.topMargin = ui.dp(4);
            nameLp.bottomMargin = ui.dp(4);
            card.addView(name, nameLp);
            card.setOnClickListener(v -> {
                if (isEnabled() && mListener != null && entry != selectedEntry()) {
                    mListener.onEntryPicked(entry);
                }
            });
        }

        void bind(int entry) {
            this.entry = entry;
            final CharSequence label = mFaces != null ? mFaces.name(entry) : "";
            name.setText(label);
            itemView.setContentDescription(label);
            itemView.setSelected(entry == selectedEntry());
            thumb.entry = entry;
            if (entry > 0 && mFaces != null) {
                mFaces.request(entry);
            }
            thumb.invalidate();
        }
    }

    /**
     * One entry drawn small over the user's lock screen, ringed in the accent while it is the
     * chosen one, and tagged when it's a depth layout or the face in use.
     */
    private final class FaceThumb extends View {
        private final DepthUi mThumbUi;
        private final DepthStageDrawer mDrawer = new DepthStageDrawer();
        private final Paint mRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mEmpty = new Paint();
        private final Paint mTag = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mTagText = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mClip = new Path();
        private final RectF mBox = new RectF();
        private final RectF mRingBox = new RectF();
        private final RectF mTagBox = new RectF();
        private final int mStatusBar;
        private final String mDepthTag;
        private final String mYoursTag;
        int entry;

        FaceThumb(Context context, DepthUi ui) {
            super(context);
            mThumbUi = ui;
            mRing.setStyle(Paint.Style.STROKE);
            mRing.setStrokeWidth(2.5f * ui.density);
            mRing.setColor(ui.accent);
            mTagText.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 9.5f,
                    getResources().getDisplayMetrics()));
            mTagText.setTypeface(Typeface.create(Typeface.DEFAULT, 800, false));
            mStatusBar = SystemBarUtils.getStatusBarHeight(context);
            mDepthTag = context.getString(R.string.depth_tag_depth);
            mYoursTag = context.getString(R.string.depth_tag_yours);
            // The card passes its selected state down, which draws the ring.
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            final int width = MeasureSpec.getSize(widthMeasureSpec);
            final float ring = 4 * mThumbUi.density;
            final int height = Math.round((width - 2 * ring) * mFrame.y / (float) mFrame.x
                    + 2 * ring);
            setMeasuredDimension(width, height);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            final float d = mThumbUi.density;
            final float ring = 4 * d;
            mBox.set(ring, ring, getWidth() - ring, getHeight() - ring);
            final int w = Math.round(mBox.width());
            final int h = Math.round(mBox.height());
            if (w <= 0 || h <= 0) {
                return;
            }
            final float radius = 10 * d;
            mClip.rewind();
            mClip.addRoundRect(mBox, radius, radius, Path.Direction.CW);
            final int save = canvas.save();
            canvas.clipPath(mClip);
            canvas.translate(ring, ring);
            final DepthScene scene = mScene;
            if (scene == null || scene.wallpaper == null) {
                mEmpty.setShader(new LinearGradient(0, 0, 0, h, mThumbUi.hsl(0.35f, 0.16f),
                        mThumbUi.hsl(0.3f, 0.06f), Shader.TileMode.CLAMP));
                canvas.drawRect(0, 0, w, h, mEmpty);
            }
            mDrawer.setWallpaper(scene != null ? scene.wallpaper : null);
            mDrawer.setSubject(scene != null ? scene.subject : null);
            mDrawer.setFade(mFade);
            mDrawer.setOpacity(mOpacity);
            final DepthFaces.Art art = entry > 0 && mFaces != null ? mFaces.get(entry) : null;
            if (entry == DepthFaces.STACKED) {
                mDrawer.setFraming(DepthClockFace.FRAMING_STACKED);
            } else if (entry == DepthFaces.FRAMED) {
                mDrawer.setFraming(DepthClockFace.FRAMING_FRAMED);
            } else {
                mDrawer.setFraming(layer());
            }
            if (entry > 0) {
                mDrawer.setClock(null);
                if (art != null) {
                    mDrawer.setClockFace(art.bitmap, art.bounds.left, art.bounds.top,
                            art.frameWidth);
                } else {
                    mDrawer.setClockFace(null, 0f, 0f, 0f);
                }
            } else {
                mDrawer.setClock(mClock);
                mDrawer.setClockFace(null, 0f, 0f, 0f);
                if (mClock != null) {
                    mClock.getFace().setTopInset(mStatusBar * w / (float) mFrame.x);
                }
            }
            final int[] adjust = adjustFor(entry, art);
            mDrawer.setClockAdjust(adjust[0], adjust[1], adjust[2]);
            mDrawer.draw(canvas, w, h);
            canvas.restoreToCount(save);

            final boolean depth = entry == DepthFaces.STACKED || entry == DepthFaces.FRAMED;
            final String tag = depth ? mDepthTag : entry == mStyle ? mYoursTag : null;
            if (tag != null) {
                final float pad = 6 * d;
                final float tagHeight = 16 * d;
                final float left = ring + 5 * d;
                final float top = ring + 5 * d;
                mTagBox.set(left, top, left + mTagText.measureText(tag) + 2 * pad,
                        top + tagHeight);
                mTag.setColor(depth ? mThumbUi.accent : 0x8C000000);
                mTagText.setColor(depth ? mThumbUi.onAccent : Color.WHITE);
                canvas.drawRoundRect(mTagBox, tagHeight / 2f, tagHeight / 2f, mTag);
                final Paint.FontMetrics metrics = mTagText.getFontMetrics();
                canvas.drawText(tag, left + pad,
                        mTagBox.centerY() - (metrics.ascent + metrics.descent) / 2f, mTagText);
            }
            if (entry == selectedEntry()) {
                mRingBox.set(mBox);
                mRingBox.inset(-1.5f * d, -1.5f * d);
                canvas.drawRoundRect(mRingBox, radius + 1.5f * d, radius + 1.5f * d, mRing);
            }
        }
    }
}
