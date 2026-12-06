package com.resurrection.settings;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.AmbientDisplayConfiguration;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.graphics.ColorUtils;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceGroup;
import androidx.preference.TwoStatePreference;

import com.android.internal.logging.nano.MetricsProto.MetricsEvent;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;
import com.android.settings.display.CustomizableLockScreenUtils;
import com.android.settingslib.utils.ThreadUtils;
import com.android.settingslib.widget.LayoutPreference;
import com.resurrection.settings.aod.AodSettings;
import com.resurrection.settings.charging.ChargingAnimationActivity;
import com.resurrection.settings.charging.ChargingEffectsActivity;
import com.resurrection.settings.haptics.HapticRemixActivity;
import com.resurrection.settings.homepage.HomepageStyle;
import com.resurrection.settings.volume.VolumePanelActivity;

import lineageos.hardware.LineageHardwareManager;
import lineageos.hardware.TouchscreenGesture;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * One Remixer section, picked by the "section" extra of its hub entry: a banner in the
 * section's homepage colors, then its entries.
 */
public class RemixerSection extends SettingsPreferenceFragment {

    private enum Section {
        STATUSBAR(R.xml.remixer_statusbar, R.string.remixer_statusbar,
                R.string.remixer_statusbar_summary, HubPreviewView.STATUS_BAR, 0),
        QS(R.xml.remixer_qs, R.string.remixer_qs, R.string.remixer_qs_summary,
                HubPreviewView.QUICK_SETTINGS, 32),
        NOTIFICATIONS(R.xml.remixer_notifications, R.string.remixer_notifications,
                R.string.remixer_notifications_summary, HubPreviewView.NOTIFICATIONS, -32),
        THEME(R.xml.remixer_theme, R.string.remixer_theme, R.string.remixer_theme_summary,
                HubPreviewView.THEME, 64),
        LOCKSCREEN(R.xml.remixer_lockscreen, R.string.remixer_lockscreen,
                R.string.remixer_lockscreen_summary, HubPreviewView.LOCK_SCREEN, -64),
        NAVIGATION(R.xml.remixer_navigation, R.string.remixer_navigation,
                R.string.remixer_navigation_summary, HubPreviewView.NAVIGATION, 96),
        NAVBAR(R.xml.remixer_navbar, R.string.remixer_navbar_category,
                R.string.remixer_navbar_summary, HubPreviewView.NAVIGATION, 96),
        WEATHER(R.xml.remixer_weather, R.string.remixer_weather,
                R.string.remixer_weather_page_summary, HubPreviewView.LOCK_SCREEN, -64),
        MISC(R.xml.remixer_misc, R.string.remixer_misc, R.string.remixer_misc_summary,
                HubPreviewView.MISC, 128);

        final int xml;
        final int title;
        final int summary;
        final int kind;
        // Same offsets as the hub cards, so a page keeps the color of the card that opened it.
        final int hueOffset;

        Section(int xml, int title, int summary, int kind, int hueOffset) {
            this.xml = xml;
            this.title = title;
            this.summary = summary;
            this.kind = kind;
            this.hueOffset = hueOffset;
        }
    }

    private Section section() {
        return Section.valueOf(requireArguments().getString("section").toUpperCase(Locale.ROOT));
    }

    @Override
    protected int getPreferenceScreenResId() {
        return section().xml;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final Section section = section();
        final Context context = getPrefContext();
        final LayoutPreference banner =
                new LayoutPreference(context, R.layout.remixer_section_header);
        banner.setKey("remixer_section_header");
        banner.setOrder(-1);
        banner.setSelectable(false);
        bindStage(banner, section, context);
        getPreferenceScreen().addPreference(banner);

        removeUnless("misc_launcher",
                com.resurrection.settings.quickswitch.QuickSwitchSettings.isAvailable());
        removeUnless("remixer_udfps_icon", UdfpsActivity.hasIcons(context));
        removeUnless("remixer_udfps_animation", UdfpsActivity.hasAnimations(context));
        removeUnless("pocket_judge", context.getResources().getBoolean(
                com.android.internal.R.bool.config_pocketModeSupported));
        removeUnless("remixer_quick_launch", QuickLaunchActivity.isSupported(context));
        removeUnless("remixer_aod", AodSettings.isAvailable(context));
        removeUnless("doze_tap_gesture_ambient", tapAmbientAvailable(context));
        bindTapAmbient();
        removeUnless("misc_flash_call", context.getPackageManager()
                .hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH));
        bindFlashOnCall();

        bindVisibility("status_bar_clock_date_display", value -> !"0".equals(value),
                "status_bar_clock_date_position", "status_bar_clock_date_style",
                "status_bar_clock_date_format");
        bindVisibility("status_bar_weather", value -> !"0".equals(value),
                "status_bar_weather_position");
        bindVisibility("statusbar_clock_chip", "13"::equals,
                "statusbar_clock_chip_gradient_start_color",
                "statusbar_clock_chip_gradient_end_color",
                "statusbar_clock_chip_gradient_angle",
                "statusbar_clock_chip_gradient_mask_text");

        final Preference halfPulldown = findPreference("rr_qs_half_pulldown");
        if (halfPulldown != null && context.getResources().getConfiguration()
                .getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) {
            halfPulldown.setSummary(R.string.remixer_qs_half_pulldown_summary_rtl);
        }
    }

    /** Shows the dependent entries only while the list's value passes the test. */
    private void bindVisibility(String listKey, Predicate<String> test, String... keys) {
        final ListPreference list = findPreference(listKey);
        if (list == null) {
            return;
        }
        final Consumer<String> apply = value -> {
            final boolean visible = test.test(value != null ? value : "0");
            for (String key : keys) {
                final Preference preference = findPreference(key);
                if (preference != null) {
                    preference.setVisible(visible);
                }
            }
        };
        apply.accept(list.getValue());
        list.setOnPreferenceChangeListener((preference, value) -> {
            apply.accept((String) value);
            return true;
        });
    }

    private void bindFlashOnCall() {
        final ListPreference mode = findPreference("flashlight_on_call");
        final Preference dnd = findPreference("flashlight_on_call_ignore_dnd");
        final Preference rate = findPreference("flashlight_on_call_rate");
        if (mode == null || dnd == null || rate == null) {
            return;
        }
        final Consumer<String> apply = value -> {
            int level = 0;
            try {
                level = Integer.parseInt(value);
            } catch (NumberFormatException ignored) {
            }
            rate.setVisible(level > 0);
            // An audible ringer is already silenced by Do Not Disturb.
            dnd.setVisible(level > 1);
        };
        apply.accept(mode.getValue());
        mode.setOnPreferenceChangeListener((preference, value) -> {
            apply.accept((String) value);
            return true;
        });
    }

    private void removeUnless(String key, boolean keep) {
        final Preference preference = findPreference(key);
        if (preference == null || keep) {
            return;
        }
        final PreferenceGroup parent = preference.getParent();
        if (parent == null) {
            return;
        }
        parent.removePreference(preference);
        // A category left with nothing in it would show a bare header.
        if (parent instanceof PreferenceCategory && parent.getPreferenceCount() == 0
                && parent.getParent() != null) {
            parent.getParent().removePreference(parent);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        final Preference quickSwitch = findPreference("quick_switch_page");
        if (quickSwitch != null) {
            quickSwitch.setSummary(com.resurrection.settings.quickswitch.QuickSwitchSettings
                    .currentName(getContext()));
        }
        final Preference qsStyle = findPreference("remixer_qs_style");
        if (qsStyle != null) {
            qsStyle.setSummary(QsStyleActivity.currentName(getContext()));
        }
        final TwoStatePreference tapAmbient = findPreference("doze_tap_gesture_ambient");
        if (tapAmbient != null) {
            tapAmbient.setChecked(Settings.Secure.getInt(getContext().getContentResolver(),
                    Settings.Secure.DOZE_TAP_GESTURE_AMBIENT, 0) != 0);
        }
        final Preference qsMotion = findPreference("remixer_qs_motion");
        if (qsMotion != null) {
            qsMotion.setSummary(com.resurrection.settings.qsmotion.QsMotionActivity
                    .currentName(getContext()));
        }
        final Preference bootAnimation = findPreference("remixer_boot_animation");
        if (bootAnimation != null) {
            bootAnimation.setSummary(BootAnimationActivity.currentName(getContext()));
        }
        final Preference clockFaces = findPreference("remixer_clock_faces");
        if (clockFaces != null) {
            clockFaces.setSummary(ClockFaceActivity.currentName(getContext()));
        }
        final Preference aod = findPreference("remixer_aod");
        if (aod != null) {
            aod.setSummary(AodSettings.summary(getContext()));
        }
        final Preference quickLaunch = findPreference("remixer_quick_launch");
        if (quickLaunch != null) {
            quickLaunch.setSummary(QuickLaunchActivity.summary(getContext()));
        }
        final Preference shortcuts = findPreference("remixer_lockscreen_shortcuts");
        if (shortcuts != null) {
            final Context context = getContext();
            ThreadUtils.postOnBackgroundThread(() -> {
                final boolean enabled = CustomizableLockScreenUtils.isFeatureEnabled(context);
                final CharSequence summary = enabled
                        ? CustomizableLockScreenUtils.getQuickAffordanceSummary(context) : null;
                ThreadUtils.postOnMainThread(() -> {
                    shortcuts.setVisible(enabled);
                    shortcuts.setSummary(summary);
                });
            });
        }
        final Preference lockMedia = findPreference("remixer_lock_media_style");
        if (lockMedia != null) {
            lockMedia.setSummary(QsStyleActivity.currentLockMediaName(getContext()));
        }
        final Preference settingsStyle = findPreference("remixer_settings_style");
        if (settingsStyle != null) {
            settingsStyle.setSummary(SettingsStyleActivity.currentName(getContext()));
        }
        final Preference signalIcon = findPreference("remixer_signal_icon");
        if (signalIcon != null) {
            signalIcon.setSummary(IconStyleActivity.currentName(getContext(),
                    IconStyleActivity.KIND_SIGNAL));
        }
        final Preference chargingAnimation = findPreference("remixer_charging_animation");
        if (chargingAnimation != null) {
            chargingAnimation.setSummary(ChargingAnimationActivity.currentName(getContext()));
        }
        final Preference volumePage = findPreference("volume_page");
        if (volumePage != null) {
            volumePage.setSummary(VolumePanelActivity.currentName(getContext()));
        }
        final Preference chargingEffects = findPreference("remixer_charging_effects");
        if (chargingEffects != null) {
            chargingEffects.setSummary(ChargingEffectsActivity.summary(getContext()));
        }
        final Preference wifiIcon = findPreference("remixer_wifi_icon");
        if (wifiIcon != null) {
            wifiIcon.setSummary(IconStyleActivity.currentName(getContext(),
                    IconStyleActivity.KIND_WIFI));
        }
        // Entries launched from XML get no title from SubSettingLauncher.
        getActivity().setTitle(getPreferenceScreen().getTitle());
    }

    @Override
    public int getMetricsCategory() {
        return MetricsEvent.VIEW_UNKNOWN;
    }

    @Override
    public boolean onPreferenceTreeClick(Preference preference) {
        final Intent intent = intentFor(preference.getKey());
        if (intent == null) {
            return super.onPreferenceTreeClick(preference);
        }
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(getContext(), R.string.missing_app, Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    /** The live stage: a glow in the hub card's hue under the section's own scene. */
    private static void bindStage(LayoutPreference banner, Section section, Context context) {
        float[] hsl = new float[3];
        ColorUtils.colorToHSL(context.getColor(android.R.color.system_accent1_500), hsl);
        float hue = hsl[0] + section.hueOffset;
        // A grey accent keeps the stage grey, like the hub cards.
        float sat = hsl[1] < 0.12f ? 0 : 1;
        float density = context.getResources().getDisplayMetrics().density;
        GradientDrawable glow = new GradientDrawable();
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow.setGradientCenter(0.5f, 1.1f);
        glow.setGradientRadius(300 * density);
        glow.setColors(new int[] {RemixerHubView.hsl(hue, 0.75f * sat, 0.38f),
                RemixerHubView.hsl(hue, 0.4f * sat, 0.09f)}, new float[] {0f, 0.7f});
        glow.setCornerRadius(26 * density);
        View card = banner.findViewById(R.id.remixer_section_card);
        card.setBackground(glow);
        card.setClipToOutline(true);
        HubPreviewView scene = banner.findViewById(R.id.remixer_section_stage);
        scene.setBackdrop(false);
        scene.setKind(section.kind);
        scene.setColors(RemixerHubView.hsl(hue, 0.95f * sat, 0.74f),
                RemixerHubView.hsl(hue, 0.8f * sat, 0.52f),
                RemixerHubView.hsl(hue, 0.7f * sat, 0.14f));
        ((TextView) banner.findViewById(R.id.remixer_section_title)).setText(section.title);
        ((TextView) banner.findViewById(R.id.remixer_section_summary)).setText(section.summary);
    }

    /**
     * Tap-to-ambient is the doze setting. Phones with a doze tap sensor
     * honor it in SystemUI. OnePlus reports the tap as a touchscreen gesture instead, so
     * the switch stays available when that gesture exists.
     */
    public static boolean tapAmbientAvailable(Context context) {
        if (new AmbientDisplayConfiguration(context).tapSensorAvailable()) {
            return true;
        }
        try {
            final LineageHardwareManager hardware = LineageHardwareManager.getInstance(context);
            if (!hardware.isSupported(LineageHardwareManager.FEATURE_TOUCHSCREEN_GESTURES)) {
                return false;
            }
            final TouchscreenGesture[] gestures = hardware.getTouchscreenGestures();
            if (gestures == null) {
                return false;
            }
            for (TouchscreenGesture gesture : gestures) {
                if ("Single tap".equals(gesture.name)) {
                    return true;
                }
            }
        } catch (RuntimeException ignored) {
        }
        return false;
    }

    private void bindTapAmbient() {
        final Preference tap = findPreference("doze_tap_gesture_ambient");
        if (tap == null) {
            return;
        }
        tap.setOnPreferenceChangeListener((preference, value) -> {
            if (Boolean.TRUE.equals(value)) {
                // The doze path only pulses when tap-to-check and doze itself are on.
                Settings.Secure.putInt(getContext().getContentResolver(),
                        Settings.Secure.DOZE_TAP_SCREEN_GESTURE, 1);
                Settings.Secure.putInt(getContext().getContentResolver(),
                        Settings.Secure.DOZE_ENABLED, 1);
            }
            return true;
        });
    }

    private Intent intentFor(String key) {
        if (key == null) {
            return null;
        }
        switch (key) {
            case "remixer_fonts":
                return new Intent(getContext(), FontActivity.class);
            case "remixer_haptics":
                return new Intent(getContext(), HapticRemixActivity.class);
            case "remixer_wallpapers":
                return new Intent(getContext(), WallpaperActivity.class);
            case "remixer_accents":
                return new Intent(getContext(), AccentActivity.class);
            case "remixer_pulse":
                return new Intent(getContext(), PulseActivity.class);
            case "remixer_settings_style":
                return new Intent(getContext(), SettingsStyleActivity.class);
            case "remixer_qs_style":
                return new Intent(getContext(), QsStyleActivity.class);
            case "remixer_qs_motion":
                return new Intent(getContext(),
                        com.resurrection.settings.qsmotion.QsMotionActivity.class);
            case "remixer_workbench":
                return new Intent(getContext(),
                        com.resurrection.settings.workbench.WorkbenchActivity.class);
            case "remixer_lock_media_style":
                return QsStyleActivity.lockMediaIntent(getContext());
            case "remixer_signal_icon":
                return IconStyleActivity.intent(getContext(), IconStyleActivity.KIND_SIGNAL);
            case "remixer_wifi_icon":
                return IconStyleActivity.intent(getContext(), IconStyleActivity.KIND_WIFI);
            case "remixer_headers":
                return new Intent(getContext(), HeaderActivity.class);
            case "remixer_boot_animation":
                return new Intent(getContext(), BootAnimationActivity.class);
            case "remixer_clock_faces":
                return new Intent(getContext(), ClockFaceActivity.class);
            case "remixer_looks":
                return new Intent(getContext(), LooksActivity.class);
            case "remixer_quick_launch":
                return new Intent(getContext(), QuickLaunchActivity.class);
            case "remixer_lockscreen_shortcuts":
                return shortcutsIntent();
            case "remixer_charging_animation":
                return new Intent(getContext(), ChargingAnimationActivity.class);
            case "remixer_charging_effects":
                return new Intent(getContext(), ChargingEffectsActivity.class);
            case "volume_page":
                return new Intent(getContext(), VolumePanelActivity.class);
            case "remixer_udfps_icon":
                return UdfpsActivity.intent(getContext(), UdfpsActivity.KIND_ICON);
            case "remixer_udfps_animation":
                return UdfpsActivity.intent(getContext(), UdfpsActivity.KIND_ANIMATION);
            case "remixer_weather_service":
                return external("org.omnirom.omnijaws", "org.omnirom.omnijaws.SettingsActivity");
            default:
                return null;
        }
    }

    private Intent shortcutsIntent() {
        final Intent intent = CustomizableLockScreenUtils.newIntent()
                .putExtra("destination", "quick_affordances");
        final String picker = getString(R.string.config_wallpaper_picker_package);
        return picker.isEmpty() ? intent : intent.setPackage(picker);
    }

    private static Intent external(String pkg, String cls) {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.setClassName(pkg, cls);
        return intent;
    }
}
