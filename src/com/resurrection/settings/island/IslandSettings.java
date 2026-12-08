/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.resurrection.settings.island;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupMenu;
import android.widget.TextView;

import com.android.internal.logging.nano.MetricsProto.MetricsEvent;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.android.systemui.rr.island.render.IslandPreviewView;

import java.util.Random;

/** RR Island's page: the real island on a stage, and the options System UI and Launcher3 read. */
public class IslandSettings extends SettingsPreferenceFragment {
    static final String LOOK = "rr_island_look";
    static final String RIM = "rr_island_rim";
    private static final String ENABLED = "rr_island";
    private static final String DUO = "rr_island_duo";
    private static final String CALM_BARS = "rr_island_calm_bars";
    private static final String PHOTO_FIRST = "rr_island_photo_first";
    private static final String PILL = "rr_island_pill";
    private static final String LENS = "rr_island_lens";
    private static final String[] STAGE_KEYS = {
            ENABLED, LOOK, RIM, DUO, CALM_BARS, PHOTO_FIRST, PILL, LENS};
    /** The sample menu's first id, for all of them; each sample follows in order. */
    private static final int MENU_ALL = 1;
    private static final int STAGE_RIPPLE = 0x33FFFFFF;

    private final Random mRandom = new Random();
    private final ContentObserver mObserver = new ContentObserver(
            new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean selfChange) {
            mLook.refresh();
            updateStage();
        }
    };
    private IslandLookPreference mLook;
    private IslandPreviewView mPreview;
    private TextView mSample;
    private String[] mSampleNames;
    private int mFixed = IslandPreviewView.SAMPLE_LOOP;

    @Override
    public void onCreate(Bundle icicle) {
        super.onCreate(icicle);
        addPreferencesFromResource(R.xml.remixer_island);
        mLook = findPreference("island_look");
        mLook.setOnPicked(this::updateStage);
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        // The stage stays on screen while the options scroll under it.
        final View header = setPinnedHeaderView(R.layout.remixer_island_stage);
        // Settings themes turn clipChildren off, which lets rows draw over the stage.
        final ViewGroup list = view.findViewById(android.R.id.list_container);
        if (list != null) {
            list.setClipChildren(true);
        }
        final Context context = getContext();
        final IslandUi ui = new IslandUi(context);
        final View stage = header.findViewById(R.id.island_stage);
        stage.setBackground(ui.stage());
        stage.setClipToOutline(true);

        mPreview = header.findViewById(R.id.island_preview);
        mPreview.setAccent(context.getColor(android.R.color.system_accent1_400));
        mSampleNames = getResources().getStringArray(R.array.island_samples);
        mPreview.setOnSampleChangeListener(this::showSample);

        final TextView remix = header.findViewById(R.id.island_remix);
        remix.setTypeface(Typeface.create(Typeface.DEFAULT, 700, false));
        remix.setTextColor(ui.onAccent);
        ui.setPillBackground(remix, ColorStateList.valueOf(ui.accent), null, 40, STAGE_RIPPLE);
        final Drawable shuffle = context.getDrawable(R.drawable.remixer_ic_shuffle).mutate();
        final int icon = Math.round(16 * ui.density);
        shuffle.setBounds(0, 0, icon, icon);
        shuffle.setTint(ui.onAccent);
        remix.setCompoundDrawablesRelative(shuffle, null, null, null);
        remix.setOnClickListener(v -> mLook.remix(mRandom));

        mSample = header.findViewById(R.id.island_sample);
        mSample.setTypeface(Typeface.create(Typeface.DEFAULT, 700, false));
        ui.setPillBackground(mSample, ColorStateList.valueOf(0x73000000), null, 40, STAGE_RIPPLE);
        mSample.setOnClickListener(this::pickSample);
        // As wide as its longest label, so the pills hold still while the samples change.
        float widest = 0;
        for (String name : mSampleNames) {
            widest = Math.max(widest, mSample.getPaint().measureText(
                    getString(R.string.island_preview, name)));
        }
        mSample.setMinWidth(Math.round(widest) + mSample.getPaddingStart()
                + mSample.getPaddingEnd());
        showSample(mPreview.getSample());
        updateStage();
    }

    @Override
    public void onStart() {
        super.onStart();
        final ContentResolver resolver = getContentResolver();
        for (String key : STAGE_KEYS) {
            resolver.registerContentObserver(Settings.System.getUriFor(key), false, mObserver);
        }
        mLook.refresh();
        updateStage();
    }

    @Override
    public void onStop() {
        getContentResolver().unregisterContentObserver(mObserver);
        super.onStop();
    }

    /** Plays the picked look and rim, and the switches that change what the island does. */
    private void updateStage() {
        if (mPreview == null) {
            return;
        }
        mPreview.setLook(mLook.getLook());
        mPreview.setRim(mLook.getRim());
        mPreview.setDuo(get(DUO, 1) != 0);
        mPreview.setCalmBars(get(CALM_BARS, 0) != 0);
        mPreview.setPhotoFirst(get(PHOTO_FIRST, 1) != 0);
        mPreview.setSize(get(PILL, 100), get(LENS, 100));
        mPreview.setAlpha(get(ENABLED, 1) != 0 ? 1f : 0.4f);
    }

    private int get(String key, int def) {
        return Settings.System.getIntForUser(getContentResolver(), key, def,
                UserHandle.USER_CURRENT);
    }

    private void showSample(int sample) {
        if (sample >= 0 && sample < mSampleNames.length) {
            // The preview can still tick while the page closes, after the fragment detaches.
            mSample.setText(mSample.getContext().getString(R.string.island_preview,
                    mSampleNames[sample]));
        }
    }

    private void pickSample(View anchor) {
        final PopupMenu popup = new PopupMenu(getContext(), anchor);
        final Menu menu = popup.getMenu();
        menu.add(0, MENU_ALL, 0, R.string.island_preview_all);
        final int count = Math.min(mSampleNames.length, mPreview.getSampleCount());
        for (int i = 0; i < count; i++) {
            menu.add(0, menuId(i), i + 1, mSampleNames[i]);
        }
        menu.setGroupCheckable(0, true, true);
        menu.findItem(menuId(mFixed)).setChecked(true);
        popup.setOnMenuItemClickListener(item -> {
            mFixed = item.getItemId() == MENU_ALL ? IslandPreviewView.SAMPLE_LOOP
                    : item.getItemId() - MENU_ALL - 1;
            mPreview.setSample(mFixed);
            showSample(mPreview.getSample());
            return true;
        });
        popup.show();
    }

    private static int menuId(int sample) {
        return sample == IslandPreviewView.SAMPLE_LOOP ? MENU_ALL : MENU_ALL + 1 + sample;
    }

    @Override
    public int getMetricsCategory() {
        return MetricsEvent.VIEW_UNKNOWN;
    }
}
