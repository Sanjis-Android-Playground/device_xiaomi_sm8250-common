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

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.util.Log;

import androidx.preference.PreferenceManager;

import lineageos.health.HealthInterface;
import lineageos.providers.LineageSettings;

import org.lineageos.settings.utils.FileUtils;

import java.util.Locale;

/**
 * Controls charging speed, bypass charging, LineageOS Charging Control
 * integration, temperature capping, and live battery telemetry on
 * POCO F3 / Mi 11X (alioth, PM8150B SMB5, 33W / ~6.0 A max).
 */
public final class ChargingModeUtils {
    private static final String TAG = "ChargingModeUtils";

    // Preference keys
    public static final String KEY_PROFILE = "charging_limiter_profile";
    public static final String KEY_SLOW_LIMIT_MA = "charging_slow_limit_ma";
    public static final String KEY_FAST_LIMIT_MA = "charging_fast_limit_ma";
    public static final String KEY_TEMP_LIMIT_C = "charging_temp_limit_c";
    public static final String KEY_BYPASS_GAMING = "charging_bypass_gaming";
    public static final String KEY_BYPASS_RECONNECT = "charging_bypass_reconnect";
    private static final String KEY_LEGACY_ENABLED = "charging_limiter";
    private static final String KEY_RESTORE_CC = "charging_restore_lineage_cc";

    // Speed profiles
    public static final String PROFILE_SLOW = "slow";
    public static final String PROFILE_FAST = "fast";
    public static final String PROFILE_SUPERFAST = "superfast";
    private static final String PROFILE_LEGACY_MEDIUM = "medium";

    // Calibrated limits for POCO F3 / Mi 11X (33W / ~6.0 A)
    public static final int SLOW_MIN_MA = 1000;
    public static final int SLOW_MAX_MA = 3000;
    public static final int SLOW_DEFAULT_MA = 2000;

    public static final int FAST_MIN_MA = 3000;
    public static final int FAST_MAX_MA = 5500;
    public static final int FAST_DEFAULT_MA = 4500;

    public static final int LIMIT_STEP_MA = 100;

    // Temperature cap range (°C)
    public static final int TEMP_LIMIT_MIN_C = 35;
    public static final int TEMP_LIMIT_MAX_C = 46;
    public static final int TEMP_LIMIT_DEFAULT_C = 46;
    public static final int TEMP_HYSTERESIS_DECIC = 20; // 2.0 °C

    // Safety limits for bypass charging
    public static final int BYPASS_MIN_CAPACITY = 20;
    public static final int BYPASS_MAX_TEMP_DECIC = 450; // 45.0 °C

    // Sysfs nodes
    private static final String NODE_CURRENT = "/sys/class/qcom-battery/restrict_cur";
    private static final String NODE_ENABLE = "/sys/class/qcom-battery/restrict_chg";
    private static final String NODE_BYPASS = "/sys/class/power_supply/battery/input_suspend";

    private static final String NODE_BATT_CAPACITY = "/sys/class/power_supply/battery/capacity";
    private static final String NODE_BATT_CURRENT = "/sys/class/power_supply/battery/current_now";
    private static final String NODE_BATT_VOLTAGE = "/sys/class/power_supply/battery/voltage_now";
    private static final String NODE_BATT_TEMP = "/sys/class/power_supply/battery/temp";
    private static final String NODE_BATT_STATUS = "/sys/class/power_supply/battery/status";
    private static final String NODE_BATT_CHARGE_TYPE = "/sys/class/power_supply/battery/charge_type";
    private static final String NODE_USB_REAL_TYPE = "/sys/class/power_supply/usb/real_type";

    // Volatile runtime state (always resets on reboot)
    private static volatile boolean sManualBypassActive = false;
    private static volatile boolean sGamingBypassActive = false;
    private static volatile boolean sRememberedBypass = false;
    private static volatile boolean sThermalCapActive = false;
    private static volatile int sThermalCapMa = 0;

    private final Context mContext;
    private final SharedPreferences mPrefs;

    public ChargingModeUtils(Context context) {
        mContext = context.getApplicationContext();
        mPrefs = PreferenceManager.getDefaultSharedPreferences(mContext);
    }

    public static boolean isSpeedSupported() {
        return FileUtils.isFileReadable(NODE_CURRENT) && FileUtils.isFileWritable(NODE_ENABLE);
    }

    public static boolean isBypassSupported() {
        return FileUtils.isFileReadable(NODE_BYPASS) && FileUtils.isFileWritable(NODE_BYPASS);
    }

    public String getProfile() {
        String raw = mPrefs.getString(KEY_PROFILE, PROFILE_FAST);
        if (PROFILE_LEGACY_MEDIUM.equals(raw)) {
            raw = PROFILE_FAST;
            mPrefs.edit().putString(KEY_PROFILE, PROFILE_FAST).apply();
        }
        // Respect legacy charging_limiter=false if user had disabled limiting
        if (!mPrefs.getBoolean(KEY_LEGACY_ENABLED, true)) {
            mPrefs.edit()
                    .putBoolean(KEY_LEGACY_ENABLED, true)
                    .putString(KEY_PROFILE, PROFILE_SUPERFAST)
                    .apply();
            return PROFILE_SUPERFAST;
        }
        return isValidProfile(raw) ? raw : PROFILE_FAST;
    }

    public boolean setProfile(String profile) {
        if (!isValidProfile(profile)) {
            return false;
        }
        mPrefs.edit()
                .putBoolean(KEY_LEGACY_ENABLED, true)
                .putString(KEY_PROFILE, profile)
                .apply();
        boolean applied = applySpeedProfile(profile);
        ChargingTileService.requestUpdate(mContext);
        return applied;
    }

    public int getSlowLimitMa() {
        int val = mPrefs.getInt(KEY_SLOW_LIMIT_MA, SLOW_DEFAULT_MA);
        return clamp(val, SLOW_MIN_MA, SLOW_MAX_MA);
    }

    public boolean setSlowLimitMa(int ma) {
        int clamped = clamp(ma, SLOW_MIN_MA, SLOW_MAX_MA);
        mPrefs.edit().putInt(KEY_SLOW_LIMIT_MA, clamped).apply();
        if (PROFILE_SLOW.equals(getProfile())) {
            return applySpeedProfile(PROFILE_SLOW);
        }
        return true;
    }

    public int getFastLimitMa() {
        int val = mPrefs.getInt(KEY_FAST_LIMIT_MA, FAST_DEFAULT_MA);
        return clamp(val, FAST_MIN_MA, FAST_MAX_MA);
    }

    public boolean setFastLimitMa(int ma) {
        int clamped = clamp(ma, FAST_MIN_MA, FAST_MAX_MA);
        mPrefs.edit().putInt(KEY_FAST_LIMIT_MA, clamped).apply();
        if (PROFILE_FAST.equals(getProfile())) {
            return applySpeedProfile(PROFILE_FAST);
        }
        return true;
    }

    public int getTempLimitC() {
        int val = mPrefs.getInt(KEY_TEMP_LIMIT_C, TEMP_LIMIT_DEFAULT_C);
        return clamp(val, TEMP_LIMIT_MIN_C, TEMP_LIMIT_MAX_C);
    }

    public void setTempLimitC(int tempC) {
        int clamped = clamp(tempC, TEMP_LIMIT_MIN_C, TEMP_LIMIT_MAX_C);
        mPrefs.edit().putInt(KEY_TEMP_LIMIT_C, clamped).apply();
        // Trigger immediate re-evaluation
        ChargingService.evaluateThermalCap(mContext);
    }

    public boolean isBypassWhileGamingEnabled() {
        return mPrefs.getBoolean(KEY_BYPASS_GAMING, false);
    }

    public void setBypassWhileGamingEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(KEY_BYPASS_GAMING, enabled).apply();
        if (!enabled && sGamingBypassActive) {
            sGamingBypassActive = false;
            syncBypassState();
        }
    }

    public boolean isKeepAfterReconnectEnabled() {
        return mPrefs.getBoolean(KEY_BYPASS_RECONNECT, false);
    }

    public void setKeepAfterReconnectEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(KEY_BYPASS_RECONNECT, enabled).apply();
        if (!enabled) {
            sRememberedBypass = false;
        } else if (sManualBypassActive) {
            sRememberedBypass = true;
        }
    }

    /** Re-applies the saved speed mode and resets bypass to OFF on boot. */
    public void restoreOnBoot() {
        sManualBypassActive = false;
        sGamingBypassActive = false;
        sRememberedBypass = false;
        sThermalCapActive = false;
        sThermalCapMa = 0;

        // Always start with bypass OFF after reboot
        if (isBypassSupported()) {
            writeValue(NODE_BYPASS, 0);
        }
        restoreLineageChargingControlIfNeeded();
        applySpeedProfile(getProfile());
    }

    public boolean applySpeedProfile(String profile) {
        if (!isSpeedSupported()) {
            return false;
        }
        if (sThermalCapActive && sThermalCapMa > 0) {
            int requestedMa = PROFILE_SLOW.equals(profile) ? getSlowLimitMa()
                    : (PROFILE_FAST.equals(profile) ? getFastLimitMa() : sThermalCapMa);
            int effectiveMa = Math.min(requestedMa, sThermalCapMa);
            if (!writeValue(NODE_CURRENT, effectiveMa * 1000)) {
                return false;
            }
            return writeValue(NODE_ENABLE, 1);
        }

        if (PROFILE_SUPERFAST.equals(profile)) {
            return writeValue(NODE_ENABLE, 0);
        }
        int limitMa = PROFILE_SLOW.equals(profile) ? getSlowLimitMa() : getFastLimitMa();
        if (!writeValue(NODE_CURRENT, limitMa * 1000)) {
            return false;
        }
        return writeValue(NODE_ENABLE, 1);
    }

    public void setThermalCap(boolean active, int capMa) {
        if (sThermalCapActive == active && (!active || sThermalCapMa == capMa)) {
            return;
        }
        sThermalCapActive = active;
        sThermalCapMa = active ? capMa : 0;
        applySpeedProfile(getProfile());
    }

    public boolean isThermalCapActive() {
        return sThermalCapActive;
    }

    // ---- Bypass charging ----

    public boolean isChargerConnected() {
        Intent status = mContext.registerReceiver(null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (status == null) {
            return false;
        }
        int plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        return plugged != 0;
    }

    public boolean isBypassHardwareActive() {
        String val = FileUtils.readOneLine(NODE_BYPASS);
        return "1".equals(val != null ? val.trim() : "");
    }

    public boolean isBypassActive() {
        return sManualBypassActive || sGamingBypassActive || isBypassHardwareActive();
    }

    public boolean isManualBypassActive() {
        return sManualBypassActive;
    }

    public boolean isGamingBypassActive() {
        return sGamingBypassActive;
    }

    public boolean isRememberedBypass() {
        return sRememberedBypass;
    }

    public SafetyCheckResult checkBypassSafety() {
        if (!isBypassSupported()) {
            return new SafetyCheckResult(false, "Bypass charging is not supported on this device");
        }
        if (!isChargerConnected()) {
            return new SafetyCheckResult(false, "Connect a charger to use bypass");
        }
        int capacity = getBatteryCapacity();
        if (capacity < BYPASS_MIN_CAPACITY) {
            return new SafetyCheckResult(false,
                    String.format(Locale.getDefault(), "Battery level too low (%d%%)", capacity));
        }
        int temp = getBatteryTempDeciC();
        if (temp >= BYPASS_MAX_TEMP_DECIC) {
            return new SafetyCheckResult(false,
                    String.format(Locale.getDefault(), "Battery too warm (%.1f °C)", temp / 10.0f));
        }
        return new SafetyCheckResult(true, null);
    }

    public SafetyCheckResult setManualBypassEnabled(boolean enable) {
        if (enable) {
            SafetyCheckResult check = checkBypassSafety();
            if (!check.safe) {
                return check;
            }
            sManualBypassActive = true;
            if (isKeepAfterReconnectEnabled()) {
                sRememberedBypass = true;
            }
            boolean ok = syncBypassState();
            ChargingTileService.requestUpdate(mContext);
            return new SafetyCheckResult(ok, ok ? null : "Failed to enable bypass charging");
        } else {
            sManualBypassActive = false;
            sRememberedBypass = false;
            boolean ok = syncBypassState();
            ChargingTileService.requestUpdate(mContext);
            return new SafetyCheckResult(ok, ok ? null : "Failed to disable bypass charging");
        }
    }

    void setGamingBypassActive(boolean active) {
        if (active) {
            SafetyCheckResult check = checkBypassSafety();
            if (!check.safe) {
                sGamingBypassActive = false;
                syncBypassState();
                return;
            }
            sGamingBypassActive = true;
        } else {
            sGamingBypassActive = false;
        }
        syncBypassState();
        ChargingTileService.requestUpdate(mContext);
    }

    void handlePowerDisconnected() {
        sGamingBypassActive = false;
        if (!isKeepAfterReconnectEnabled()) {
            sRememberedBypass = false;
        } else if (sManualBypassActive) {
            sRememberedBypass = true;
        }
        sManualBypassActive = false;
        sThermalCapActive = false;
        sThermalCapMa = 0;
        syncBypassState();
        applySpeedProfile(getProfile());
        ChargingTileService.requestUpdate(mContext);
    }

    void handlePowerConnected() {
        if (isKeepAfterReconnectEnabled() && sRememberedBypass) {
            SafetyCheckResult check = checkBypassSafety();
            if (check.safe) {
                sManualBypassActive = true;
                syncBypassState();
            }
        }
        applySpeedProfile(getProfile());
        ChargingTileService.requestUpdate(mContext);
    }

    private boolean syncBypassState() {
        if (!isBypassSupported()) {
            return false;
        }
        boolean shouldBypass = (sManualBypassActive || sGamingBypassActive) && isChargerConnected();
        if (shouldBypass) {
            pauseLineageChargingControlForBypass();
            return writeValue(NODE_BYPASS, 1);
        } else {
            boolean ok = writeValue(NODE_BYPASS, 0);
            restoreLineageChargingControlIfNeeded();
            return ok;
        }
    }

    // ---- LineageOS Charging Control coordination (via LineageSettings.System) ----
    // Note: devicesettings_app is non-coredomain, so Treble neverallow forbids binding
    // directly to the `lineagehealth` service_manager entry. ChargingControlController
    // observes these LineageSettings.System keys directly via ContentObserver.

    public boolean isChargingControlSupported() {
        try {
            return mContext.getResources().getBoolean(
                    org.lineageos.platform.internal.R.bool.config_chargingControlEnabled);
        } catch (Throwable t) {
            return isBypassSupported();
        }
    }

    public boolean isChargingControlEnabled() {
        try {
            return LineageSettings.System.getInt(mContext.getContentResolver(),
                    LineageSettings.System.CHARGING_CONTROL_ENABLED, 0) != 0;
        } catch (Throwable t) {
            Log.w(TAG, "Failed to read CHARGING_CONTROL_ENABLED", t);
            return false;
        }
    }

    public boolean setChargingControlEnabled(boolean enabled) {
        try {
            return LineageSettings.System.putInt(mContext.getContentResolver(),
                    LineageSettings.System.CHARGING_CONTROL_ENABLED, enabled ? 1 : 0);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to write CHARGING_CONTROL_ENABLED", t);
            return false;
        }
    }

    public int getChargingControlMode() {
        try {
            return LineageSettings.System.getInt(mContext.getContentResolver(),
                    LineageSettings.System.CHARGING_CONTROL_MODE, HealthInterface.MODE_AUTO);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to read CHARGING_CONTROL_MODE", t);
            return HealthInterface.MODE_AUTO;
        }
    }

    public boolean setChargingControlMode(int mode) {
        try {
            return LineageSettings.System.putInt(mContext.getContentResolver(),
                    LineageSettings.System.CHARGING_CONTROL_MODE, mode);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to write CHARGING_CONTROL_MODE", t);
            return false;
        }
    }

    public boolean setChargingControlLimit(int limit) {
        int clamped = clamp(limit, 70, 95);
        try {
            return LineageSettings.System.putInt(mContext.getContentResolver(),
                    LineageSettings.System.CHARGING_CONTROL_LIMIT, clamped);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to write CHARGING_CONTROL_LIMIT", t);
            return false;
        }
    }

    public static final int DEFAULT_START_TIME_SEC = 22 * 3600; // 10:00 PM
    public static final int DEFAULT_TARGET_TIME_SEC = 6 * 3600; // 6:00 AM

    public int getChargingControlStartTime() {
        try {
            int val = LineageSettings.System.getInt(mContext.getContentResolver(),
                    LineageSettings.System.CHARGING_CONTROL_START_TIME, DEFAULT_START_TIME_SEC);
            return clamp(val, 0, 24 * 3600);
        } catch (Throwable t) {
            return DEFAULT_START_TIME_SEC;
        }
    }

    public boolean setChargingControlStartTime(int seconds) {
        int clamped = clamp(seconds, 0, 24 * 3600);
        try {
            return LineageSettings.System.putInt(mContext.getContentResolver(),
                    LineageSettings.System.CHARGING_CONTROL_START_TIME, clamped);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to write CHARGING_CONTROL_START_TIME", t);
            return false;
        }
    }

    public int getChargingControlTargetTime() {
        try {
            int val = LineageSettings.System.getInt(mContext.getContentResolver(),
                    LineageSettings.System.CHARGING_CONTROL_TARGET_TIME, DEFAULT_TARGET_TIME_SEC);
            return clamp(val, 0, 24 * 3600);
        } catch (Throwable t) {
            return DEFAULT_TARGET_TIME_SEC;
        }
    }

    public boolean setChargingControlTargetTime(int seconds) {
        int clamped = clamp(seconds, 0, 24 * 3600);
        try {
            return LineageSettings.System.putInt(mContext.getContentResolver(),
                    LineageSettings.System.CHARGING_CONTROL_TARGET_TIME, clamped);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to write CHARGING_CONTROL_TARGET_TIME", t);
            return false;
        }
    }

    private void pauseLineageChargingControlForBypass() {
        if (isChargingControlEnabled()) {
            mPrefs.edit().putBoolean(KEY_RESTORE_CC, true).apply();
            setChargingControlEnabled(false);
        }
    }

    private void restoreLineageChargingControlIfNeeded() {
        if (!mPrefs.getBoolean(KEY_RESTORE_CC, false)) {
            return;
        }
        mPrefs.edit().putBoolean(KEY_RESTORE_CC, false).apply();
        setChargingControlEnabled(true);
    }

    public boolean isNightChargingEnabled() {
        int mode = getChargingControlMode();
        return isChargingControlEnabled()
                && (mode == HealthInterface.MODE_AUTO || mode == HealthInterface.MODE_MANUAL);
    }

    public boolean isChargeLimitEnabled() {
        return isChargingControlEnabled()
                && getChargingControlMode() == HealthInterface.MODE_LIMIT;
    }

    public int getChargeLimitPercent() {
        try {
            int limit = LineageSettings.System.getInt(mContext.getContentResolver(),
                    LineageSettings.System.CHARGING_CONTROL_LIMIT, 80);
            return (limit >= 70 && limit <= 100) ? limit : 80;
        } catch (Throwable t) {
            return 80;
        }
    }

    // ---- Telemetry ----

    public int getBatteryCapacity() {
        String s = FileUtils.readOneLine(NODE_BATT_CAPACITY);
        if (s != null) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {}
        }
        BatteryManager bm = mContext.getSystemService(BatteryManager.class);
        return bm != null ? bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) : 0;
    }

    public int getBatteryTempDeciC() {
        String s = FileUtils.readOneLine(NODE_BATT_TEMP);
        if (s != null) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {}
        }
        Intent status = mContext.registerReceiver(null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return status != null ? status.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) : 0;
    }

    public Telemetry readTelemetry() {
        Telemetry t = new Telemetry();
        t.capacity = getBatteryCapacity();
        t.tempDeciC = getBatteryTempDeciC();
        t.plugged = isChargerConnected();
        t.bypassActive = t.plugged && isBypassActive();

        // Current (µA)
        long currentUa = readLong(NODE_BATT_CURRENT, Long.MIN_VALUE);
        if (currentUa == Long.MIN_VALUE) {
            BatteryManager bm = mContext.getSystemService(BatteryManager.class);
            if (bm != null) {
                currentUa = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
            } else {
                currentUa = 0;
            }
        }
        t.currentMa = Math.abs(Math.round(currentUa / 1000.0f));

        // Voltage (µV)
        long voltageUv = readLong(NODE_BATT_VOLTAGE, 0);
        if (voltageUv <= 0) {
            Intent status = mContext.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (status != null) {
                voltageUv = status.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) * 1000L;
            }
        }
        t.voltageV = voltageUv / 1_000_000.0f;
        t.watts = Math.abs((voltageUv / 1_000_000.0f) * (currentUa / 1_000_000.0f));

        // Status & stage
        String rawStatus = FileUtils.readOneLine(NODE_BATT_STATUS);
        t.status = rawStatus != null ? rawStatus.trim() : "Discharging";
        t.charging = "Charging".equalsIgnoreCase(t.status);
        t.full = "Full".equalsIgnoreCase(t.status);

        String rawStage = FileUtils.readOneLine(NODE_BATT_CHARGE_TYPE);
        t.chargeStage = formatChargeStage(rawStage, t.charging, t.full, t.bypassActive);

        // Charger type
        String realType = FileUtils.readOneLine(NODE_USB_REAL_TYPE);
        t.chargerType = formatChargerType(realType, t.plugged);

        // Limiting factor
        t.limitingFactor = computeLimitingFactor(t);
        return t;
    }

    private String formatChargeStage(String raw, boolean charging, boolean full, boolean bypass) {
        if (bypass) return "Bypassed";
        if (full) return "Full";
        if (!charging) return "Not charging";
        if (raw == null) return "Charging";
        String s = raw.trim();
        if (s.equalsIgnoreCase("N/A") || s.isEmpty()) return "Charging";
        return s;
    }

    private String formatChargerType(String raw, boolean plugged) {
        if (!plugged) return "None";
        if (raw == null) return "USB";
        String s = raw.trim();
        switch (s) {
            case "USB_PD":
                return "USB PD";
            case "USB_PD_PPS":
                return "USB PD PPS";
            case "USB_HVDCP":
                return "QC 2.0";
            case "USB_HVDCP_3":
                return "QC 3.0";
            case "USB_HVDCP_3P5":
                return "QC 3.5";
            case "USB_DCP":
                return "AC charger";
            case "USB_CDP":
                return "USB CDP";
            case "USB_FLOAT":
                return "Standard USB";
            case "USB":
                return "USB";
            case "Unknown":
            case "":
                return "Connected";
            default:
                return s.replace('_', ' ');
        }
    }

    private String computeLimitingFactor(Telemetry t) {
        if (t.bypassActive) return "Bypass charging";
        if (!t.plugged) return "Not charging";
        if (t.full) return "Battery full";
        if (isChargeLimitEnabled() && t.capacity >= getChargeLimitPercent()) {
            return "Charge limit (" + getChargeLimitPercent() + "%)";
        }
        if (sThermalCapActive) return "Thermal cap (" + getTempLimitC() + " °C)";
        String profile = getProfile();
        if (PROFILE_SLOW.equals(profile)) return "Slow limit (" + formatAmps(getSlowLimitMa()) + ")";
        if (PROFILE_FAST.equals(profile)) return "Fast limit (" + formatAmps(getFastLimitMa()) + ")";
        return "None";
    }

    public static String formatAmps(int ma) {
        return String.format(Locale.getDefault(), "%.1f A", ma / 1000.0f);
    }

    private static long readLong(String path, long fallback) {
        String s = FileUtils.readOneLine(path);
        if (s == null) return fallback;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static boolean writeValue(String node, int value) {
        final boolean written = FileUtils.writeLine(node, String.valueOf(value));
        if (!written) {
            Log.e(TAG, "Failed to write " + value + " to " + node);
        }
        return written;
    }

    private static boolean isValidProfile(String profile) {
        return PROFILE_SLOW.equals(profile)
                || PROFILE_FAST.equals(profile)
                || PROFILE_SUPERFAST.equals(profile);
    }

    private static int clamp(int val, int min, int max) {
        return Math.max(min, Math.min(max, val));
    }

    public static class SafetyCheckResult {
        public final boolean safe;
        public final String reason;

        public SafetyCheckResult(boolean safe, String reason) {
            this.safe = safe;
            this.reason = reason;
        }
    }

    public static class Telemetry {
        public int capacity;
        public int tempDeciC;
        public int currentMa;
        public float voltageV;
        public float watts;
        public boolean plugged;
        public boolean charging;
        public boolean full;
        public boolean bypassActive;
        public String status;
        public String chargeStage;
        public String chargerType;
        public String limitingFactor;
    }
}
