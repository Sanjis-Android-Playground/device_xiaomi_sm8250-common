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
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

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

    private void showChargingDialog() {
        Context themedContext = new ContextThemeWrapper(this,
                com.google.android.material.R.style.Theme_Material3_DynamicColors_DayNight);
        Dialog dialog = new Dialog(themedContext);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View content = LayoutInflater.from(themedContext).inflate(R.layout.dialog_charging_qs, null);
        dialog.setContentView(content);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        TextView subtitle = content.findViewById(R.id.qs_status_subtitle);
        View btnSlow = content.findViewById(R.id.qs_speed_slow);
        View btnFast = content.findViewById(R.id.qs_speed_fast);
        View btnSuper = content.findViewById(R.id.qs_speed_superfast);
        ImageView iconSlow = content.findViewById(R.id.qs_speed_slow_icon);
        ImageView iconFast = content.findViewById(R.id.qs_speed_fast_icon);
        ImageView iconSuper = content.findViewById(R.id.qs_speed_superfast_icon);
        TextView labelSlow = content.findViewById(R.id.qs_speed_slow_label);
        TextView labelFast = content.findViewById(R.id.qs_speed_fast_label);
        TextView labelSuper = content.findViewById(R.id.qs_speed_superfast_label);

        TextView bypassSummary = content.findViewById(R.id.qs_bypass_summary);
        MaterialSwitch switchBypass = content.findViewById(R.id.qs_switch_bypass);
        MaterialSwitch switchNight = content.findViewById(R.id.qs_switch_night);
        View btnSettings = content.findViewById(R.id.qs_btn_settings);
        View btnDone = content.findViewById(R.id.qs_btn_done);

        int inactiveText = ContextCompat.getColor(this, R.color.charging_text_primary);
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

            btnSlow.setBackgroundResource(isSlow ? R.drawable.charging_qs_seg_active_bg : R.drawable.charging_card_bg);
            btnFast.setBackgroundResource(isFast ? R.drawable.charging_qs_seg_active_bg : R.drawable.charging_card_bg);
            btnSuper.setBackgroundResource(isSuper ? R.drawable.charging_qs_seg_active_bg : R.drawable.charging_card_bg);

            iconSlow.setImageTintList(ColorStateList.valueOf(isSlow ? Color.WHITE : inactiveText));
            iconFast.setImageTintList(ColorStateList.valueOf(isFast ? Color.WHITE : inactiveText));
            iconSuper.setImageTintList(ColorStateList.valueOf(isSuper ? Color.WHITE : inactiveText));
            labelSlow.setTextColor(isSlow ? Color.WHITE : inactiveText);
            labelFast.setTextColor(isFast ? Color.WHITE : inactiveText);
            labelSuper.setTextColor(isSuper ? Color.WHITE : inactiveText);

            boolean plugged = t.plugged;
            boolean bypassSupported = ChargingModeUtils.isBypassSupported();
            switchBypass.setEnabled(bypassSupported && plugged);
            switchBypass.setChecked(t.bypassActive);
            bypassSummary.setText(!plugged
                    ? R.string.charging_bypass_summary_unplugged
                    : (t.bypassActive
                    ? R.string.charging_bypass_summary_active
                    : R.string.charging_bypass_summary_ready));

            HealthInterface hi = mUtils.getHealthInterface();
            switchNight.setEnabled(hi != null);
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
            HealthInterface hi = mUtils.getHealthInterface();
            if (hi == null) return;
            try {
                if (isChecked) {
                    hi.setMode(HealthInterface.MODE_AUTO);
                    hi.setEnabled(true);
                } else if (hi.getMode() != HealthInterface.MODE_LIMIT) {
                    hi.setEnabled(false);
                }
            } catch (Throwable t) {
                Log.w(TAG, "Failed to toggle night charging", t);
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
