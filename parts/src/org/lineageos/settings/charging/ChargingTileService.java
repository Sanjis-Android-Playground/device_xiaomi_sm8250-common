/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.lineageos.settings.charging;

import android.app.Dialog;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;

import lineageos.health.HealthInterface;

import org.lineageos.settings.R;

import java.util.Locale;

/**
 * Quick Settings tile for Charging Service.
 * Tapping opens a Material 3 Expressive dialog with Slow / Fast / Superfast
 * selector, Bypass charging toggle, and Night charging toggle.
 */
public class ChargingTileService extends TileService {
    private static final String TAG = "ChargingTileService";

    private ChargingModeUtils mUtils;

    @Override
    public void onCreate() {
        super.onCreate();
        mUtils = new ChargingModeUtils(this);
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        if (mUtils == null) {
            mUtils = new ChargingModeUtils(this);
        }
        showChargingDialog();
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) {
            return;
        }
        if (mUtils == null) {
            mUtils = new ChargingModeUtils(this);
        }

        boolean bypassActive = mUtils.isChargerConnected() && mUtils.isBypassActive();
        String profile = mUtils.getProfile();

        tile.setLabel(getString(R.string.charging_service_title));
        if (bypassActive) {
            tile.setState(Tile.STATE_ACTIVE);
            tile.setSubtitle(getString(R.string.charging_status_bypassing));
        } else {
            tile.setState(ChargingModeUtils.PROFILE_SUPERFAST.equals(profile)
                    ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            if (ChargingModeUtils.PROFILE_SLOW.equals(profile)) {
                tile.setSubtitle(getString(R.string.charging_speed_slow));
            } else if (ChargingModeUtils.PROFILE_FAST.equals(profile)) {
                tile.setSubtitle(getString(R.string.charging_speed_fast));
            } else {
                tile.setSubtitle(getString(R.string.charging_speed_superfast));
            }
        }
        tile.updateTile();
    }

    private GradientDrawable roundedRect(int color, float topDp, float bottomDp) {
        float topPx = dpToPx(topDp);
        float botPx = dpToPx(bottomDp);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(color | 0xFF000000);
        d.setCornerRadii(new float[] {
                topPx, topPx, topPx, topPx,
                botPx, botPx, botPx, botPx
        });
        return d;
    }

    private int dpToPx(float dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, getResources().getDisplayMetrics()));
    }

    private void showChargingDialog() {
        Context themedContext = new ContextThemeWrapper(this,
                com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight);

        int colorSurfaceDialog = MaterialColors.getColor(themedContext,
                com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.DKGRAY);
        int colorSurfaceCard = MaterialColors.getColor(themedContext,
                com.google.android.material.R.attr.colorSurfaceContainerLow, Color.GRAY);
        int colorPrimary = MaterialColors.getColor(themedContext,
                androidx.appcompat.R.attr.colorPrimary, Color.BLUE);
        int colorOnPrimary = MaterialColors.getColor(themedContext,
                com.google.android.material.R.attr.colorOnPrimary, Color.WHITE);
        int colorPrimaryContainer = MaterialColors.getColor(themedContext,
                com.google.android.material.R.attr.colorPrimaryContainer, colorPrimary);
        int colorOnPrimaryContainer = MaterialColors.getColor(themedContext,
                com.google.android.material.R.attr.colorOnPrimaryContainer, colorOnPrimary);
        int colorOnSurface = MaterialColors.getColor(themedContext,
                com.google.android.material.R.attr.colorOnSurface, Color.WHITE);
        int colorOnSurfaceVariant = MaterialColors.getColor(themedContext,
                com.google.android.material.R.attr.colorOnSurfaceVariant, Color.LTGRAY);

        Dialog dialog = new Dialog(themedContext);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View content = LayoutInflater.from(themedContext).inflate(R.layout.dialog_charging_qs, null);
        dialog.setContentView(content);

        // Apply opaque dynamic M3 surface background matching ROM theme
        content.findViewById(R.id.qs_dialog_root)
                .setBackground(roundedRect(colorSurfaceDialog, 28f, 28f));

        View topBadge = content.findViewById(R.id.qs_top_badge);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(colorPrimaryContainer | 0xFF000000);
        topBadge.setBackground(badgeBg);
        ((ImageView) content.findViewById(R.id.qs_top_badge_icon))
                .setImageTintList(ColorStateList.valueOf(colorOnPrimaryContainer));

        ((TextView) content.findViewById(R.id.qs_title)).setTextColor(colorOnSurface);
        TextView subtitle = content.findViewById(R.id.qs_status_subtitle);
        subtitle.setTextColor(colorOnSurfaceVariant);

        content.findViewById(R.id.qs_row_bypass)
                .setBackground(roundedRect(colorSurfaceCard, 22f, 6f));
        content.findViewById(R.id.qs_row_night)
                .setBackground(roundedRect(colorSurfaceCard, 6f, 22f));

        ((ImageView) content.findViewById(R.id.qs_bypass_icon))
                .setImageTintList(ColorStateList.valueOf(colorOnSurface));
        ((ImageView) content.findViewById(R.id.qs_night_icon))
                .setImageTintList(ColorStateList.valueOf(colorOnSurface));
        ((TextView) content.findViewById(R.id.qs_bypass_title)).setTextColor(colorOnSurface);
        ((TextView) content.findViewById(R.id.qs_night_title)).setTextColor(colorOnSurface);
        TextView bypassSummary = content.findViewById(R.id.qs_bypass_summary);
        bypassSummary.setTextColor(colorOnSurfaceVariant);

        TextView btnSettings = content.findViewById(R.id.qs_btn_settings);
        btnSettings.setTextColor(colorPrimary);
        TextView btnDone = content.findViewById(R.id.qs_btn_done);
        btnDone.setBackground(roundedRect(colorPrimary, 24f, 24f));
        btnDone.setTextColor(colorOnPrimary);

        View btnSlow = content.findViewById(R.id.qs_speed_slow);
        View btnFast = content.findViewById(R.id.qs_speed_fast);
        View btnSuper = content.findViewById(R.id.qs_speed_superfast);
        ImageView iconSlow = content.findViewById(R.id.qs_speed_slow_icon);
        ImageView iconFast = content.findViewById(R.id.qs_speed_fast_icon);
        ImageView iconSuper = content.findViewById(R.id.qs_speed_superfast_icon);
        TextView labelSlow = content.findViewById(R.id.qs_speed_slow_label);
        TextView labelFast = content.findViewById(R.id.qs_speed_fast_label);
        TextView labelSuper = content.findViewById(R.id.qs_speed_superfast_label);

        MaterialSwitch switchBypass = content.findViewById(R.id.qs_switch_bypass);
        MaterialSwitch switchNight = content.findViewById(R.id.qs_switch_night);

        final boolean[] updating = {false};

        Runnable refresh = () -> {
            updating[0] = true;
            ChargingModeUtils.Telemetry t = mUtils.readTelemetry();
            String statusText = t.bypassActive
                    ? getString(R.string.charging_status_bypassing)
                    : (t.full ? getString(R.string.charging_status_full)
                    : (t.charging ? getString(R.string.charging_status_charging)
                    : getString(R.string.charging_status_on_battery)));
            subtitle.setText(String.format(Locale.getDefault(), "%d%% · %s", t.capacity, statusText));

            String profile = mUtils.getProfile();
            boolean isSlow = ChargingModeUtils.PROFILE_SLOW.equals(profile);
            boolean isFast = ChargingModeUtils.PROFILE_FAST.equals(profile);
            boolean isSuper = ChargingModeUtils.PROFILE_SUPERFAST.equals(profile);

            btnSlow.setBackground(roundedRect(isSlow ? colorPrimary : colorSurfaceCard,
                    isSlow ? 24f : 18f, isSlow ? 24f : 18f));
            btnFast.setBackground(roundedRect(isFast ? colorPrimary : colorSurfaceCard,
                    isFast ? 24f : 18f, isFast ? 24f : 18f));
            btnSuper.setBackground(roundedRect(isSuper ? colorPrimary : colorSurfaceCard,
                    isSuper ? 24f : 18f, isSuper ? 24f : 18f));

            iconSlow.setImageTintList(ColorStateList.valueOf(isSlow ? colorOnPrimary : colorOnSurface));
            iconFast.setImageTintList(ColorStateList.valueOf(isFast ? colorOnPrimary : colorOnSurface));
            iconSuper.setImageTintList(ColorStateList.valueOf(isSuper ? colorOnPrimary : colorOnSurface));
            labelSlow.setTextColor(isSlow ? colorOnPrimary : colorOnSurface);
            labelFast.setTextColor(isFast ? colorOnPrimary : colorOnSurface);
            labelSuper.setTextColor(isSuper ? colorOnPrimary : colorOnSurface);

            boolean plugged = t.plugged;
            boolean bypassSupported = ChargingModeUtils.isBypassSupported();
            switchBypass.setEnabled(bypassSupported && plugged);
            switchBypass.setChecked(t.bypassActive);
            bypassSummary.setText(!plugged
                    ? R.string.charging_bypass_summary_unplugged
                    : (t.bypassActive
                    ? R.string.charging_bypass_summary_active
                    : R.string.charging_bypass_summary_ready));

            switchNight.setEnabled(mUtils.isChargingControlSupported());
            switchNight.setChecked(mUtils.isNightChargingEnabled());
            updating[0] = false;
        };

        refresh.run();

        btnSlow.setOnClickListener(v -> {
            mUtils.setProfile(ChargingModeUtils.PROFILE_SLOW);
            refresh.run();
            updateTile();
        });
        btnFast.setOnClickListener(v -> {
            mUtils.setProfile(ChargingModeUtils.PROFILE_FAST);
            refresh.run();
            updateTile();
        });
        btnSuper.setOnClickListener(v -> {
            mUtils.setProfile(ChargingModeUtils.PROFILE_SUPERFAST);
            refresh.run();
            updateTile();
        });

        switchBypass.setOnCheckedChangeListener((b, isChecked) -> {
            if (updating[0]) return;
            ChargingModeUtils.SafetyCheckResult res = mUtils.setManualBypassEnabled(isChecked);
            if (!res.safe) {
                Toast.makeText(this, res.reason, Toast.LENGTH_SHORT).show();
            }
            refresh.run();
            updateTile();
        });

        switchNight.setOnCheckedChangeListener((b, isChecked) -> {
            if (updating[0]) return;
            if (isChecked) {
                mUtils.setChargingControlMode(HealthInterface.MODE_AUTO);
                mUtils.setChargingControlEnabled(true);
            } else if (mUtils.getChargingControlMode() != HealthInterface.MODE_LIMIT) {
                mUtils.setChargingControlEnabled(false);
            }
            refresh.run();
        });

        btnSettings.setOnClickListener(v -> {
            dialog.dismiss();
            Intent intent = new Intent(this, ChargingModeActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            PendingIntent pendingIntent = PendingIntent.getActivity(
                    this, 0, intent,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            startActivityAndCollapse(pendingIntent);
        });

        btnDone.setOnClickListener(v -> dialog.dismiss());

        showDialog(dialog);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            DisplayMetrics dm = getResources().getDisplayMetrics();
            int width = Math.min(Math.round(dm.widthPixels * 0.92f), dpToPx(380));
            window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.CENTER);
        }
    }

    public static void requestUpdate(Context context) {
        try {
            requestListeningState(
                    context,
                    new ComponentName(context, ChargingTileService.class));
        } catch (Exception e) {
            Log.w(TAG, "Failed to request tile update", e);
        }
    }
}
