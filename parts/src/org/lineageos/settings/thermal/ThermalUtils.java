/*
 * Copyright (C) 2020 The LineageOS Project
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

package org.lineageos.settings.thermal;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.RemoteException;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.util.Log;
import android.view.Display;
import android.view.Surface;
import android.view.WindowManager;

import androidx.preference.PreferenceManager;

import org.lineageos.settings.utils.FileUtils;

import java.util.NoSuchElementException;

import vendor.xiaomi.hardware.touchfeature.V1_0.ITouchFeature;

public final class ThermalUtils {

    public static final int STATE_DEFAULT = 0;
    public static final int STATE_BENCHMARK = 1;
    public static final int STATE_BROWSER = 2;
    public static final int STATE_CAMERA = 3;
    public static final int STATE_DIALER = 4;
    public static final int STATE_GAMING = 5;
    public static final int STATE_STREAMING = 6;
    private static final String THERMAL_CONTROL = "thermal_control";
    private static final String THERMAL_COOL_MODE = "thermal_cool_mode";
    private static final String THERMAL_QS_MODE = "thermal_qs_mode";

    // Modes cycled by the Quick Settings tile. The last entry is the fallback
    // profile for apps without a per-app selection.
    private static final String[] THERMAL_QS_STATES = {
            "20", // thermal-mgame.conf
            "0",  // thermal-normal.conf
            "13", // thermal-tgame.conf
    };

    public static final int QS_MODE_BATTERY = 0;
    public static final int QS_MODE_DEFAULT = 1;
    public static final int QS_MODE_PERFORMANCE = 2;
    private static final String THERMAL_STATE_COOL = "52";
    private static final String THERMAL_STATE_BENCHMARK = "10";
    private static final String THERMAL_STATE_BROWSER = "11";
    private static final String THERMAL_STATE_CAMERA = "12";
    private static final String THERMAL_STATE_DIALER = "8";
    private static final String THERMAL_STATE_GAMING = "9";
    private static final String THERMAL_STATE_STREAMING = "14";

    private static final String THERMAL_BENCHMARK = "thermal.benchmark=";
    private static final String THERMAL_BROWSER = "thermal.browser=";
    private static final String THERMAL_CAMERA = "thermal.camera=";
    private static final String THERMAL_DIALER = "thermal.dialer=";
    private static final String THERMAL_GAMING = "thermal.gaming=";
    private static final String THERMAL_STREAMING = "thermal.streaming=";

    private static final String THERMAL_SCONFIG = "/sys/class/thermal/thermal_message/sconfig";
    private static final String THERMAL_MAP = "persist.sys.xiaomi.thermal.map";
    private static final String INDIA_MAP = "/vendor/etc/thermal-map-india.conf";

    public static final int REGION_GLOBAL = 0;
    public static final int REGION_INDIA = 1;

    private boolean mTouchModeChanged;

    private Display mDisplay;
    private ITouchFeature mTouchFeature = null;
    private SharedPreferences mSharedPrefs;

    public static ThermalUtils getInstance(Context context) {
        return new ThermalUtils(context.getApplicationContext());
    }

    protected ThermalUtils(Context context) {
        mSharedPrefs = PreferenceManager.getDefaultSharedPreferences(context);

        WindowManager mWindowManager = context.getSystemService(WindowManager.class);
        mDisplay = mWindowManager.getDefaultDisplay();

        try {
            mTouchFeature = ITouchFeature.getService();
        } catch (RemoteException e) {
            // Do nothing
        } catch (NoSuchElementException e) {
            // Do nothing
        }

    }

    public static void startService(Context context) {
        ensureRegion();
        if (FileUtils.fileExists(THERMAL_SCONFIG)) {
            context.startServiceAsUser(new Intent(context, ThermalService.class),
                    UserHandle.CURRENT);
        }
    }

    private static void ensureRegion() {
        String map = SystemProperties.get(THERMAL_MAP, "");
        if ("global".equals(map)
                || ("india".equals(map) && isIndiaMapAvailable())) {
            return;
        }

        String hwVersion = SystemProperties.get("ro.boot.hwversion", "");
        boolean india = isIndiaMapAvailable()
                && (hwVersion.startsWith("9.21")
                        || hwVersion.startsWith("9.22")
                        || hwVersion.startsWith("9.29"));
        setSelectedRegion(india ? REGION_INDIA : REGION_GLOBAL);
    }

    public static boolean isIndiaMapAvailable() {
        return FileUtils.fileExists(INDIA_MAP);
    }

    public static int getSelectedRegion() {
        if ("india".equals(SystemProperties.get(THERMAL_MAP, "")) && isIndiaMapAvailable()) {
            return REGION_INDIA;
        }
        return REGION_GLOBAL;
    }

    public static boolean setSelectedRegion(int region) {
        if (region != REGION_GLOBAL && region != REGION_INDIA) {
            return false;
        }
        if (region == REGION_INDIA && !isIndiaMapAvailable()) {
            return false;
        }

        try {
            SystemProperties.set(THERMAL_MAP, region == REGION_INDIA ? "india" : "global");
            return true;
        } catch (RuntimeException e) {
            Log.w("ThermalUtils", "Cannot change thermal map", e);
            return false;
        }
    }

    private void writeValue(String profiles) {
        mSharedPrefs.edit().putString(THERMAL_CONTROL, profiles).apply();
    }

    private String getValue() {
        String value = mSharedPrefs.getString(THERMAL_CONTROL, null);

        if (value != null) {
             String[] modes = value.split(":");
             if (modes.length < 5) value = null;
         }

        if (value == null || value.isEmpty()) {
            value = THERMAL_BENCHMARK + ":" + THERMAL_BROWSER + ":" + THERMAL_CAMERA + ":" +
                    THERMAL_DIALER + ":" + THERMAL_GAMING + ":" + THERMAL_STREAMING;
            writeValue(value);
        }
        return value;
    }

    protected void writePackage(String packageName, int mode) {
        String value = getValue();
        value = value.replace(packageName + ",", "");
        String[] modes = value.split(":");
        String finalString;

        switch (mode) {
            case STATE_BENCHMARK:
                modes[0] = modes[0] + packageName + ",";
                break;
            case STATE_BROWSER:
                modes[1] = modes[1] + packageName + ",";
                break;
            case STATE_CAMERA:
                modes[2] = modes[2] + packageName + ",";
                break;
            case STATE_DIALER:
                modes[3] = modes[3] + packageName + ",";
                break;
            case STATE_GAMING:
                modes[4] = modes[4] + packageName + ",";
                break;
            case STATE_STREAMING:
                modes[5] = modes[5] + packageName + ",";
                break;
        }

        finalString = modes[0] + ":" + modes[1] + ":" + modes[2] + ":" + modes[3] + ":" +
                modes[4] + ":" + modes[5];

        writeValue(finalString);
    }

    public int getStateForPackage(String packageName) {
        String value = getValue();
        String[] modes = value.split(":");
        int state = STATE_DEFAULT;
        if (modes[0].contains(packageName + ",")) {
            state = STATE_BENCHMARK;
        } else if (modes[1].contains(packageName + ",")) {
            state = STATE_BROWSER;
        } else if (modes[2].contains(packageName + ",")) {
            state = STATE_CAMERA;
        } else if (modes[3].contains(packageName + ",")) {
            state = STATE_DIALER;
        } else if (modes[4].contains(packageName + ",")) {
            state = STATE_GAMING;
        } else if (modes[5].contains(packageName + ",")) {
            state = STATE_STREAMING;
        }

        return state;
    }

    protected int getQsMode() {
        int mode = mSharedPrefs.getInt(THERMAL_QS_MODE, QS_MODE_PERFORMANCE);
        return (mode >= QS_MODE_BATTERY && mode <= QS_MODE_PERFORMANCE)
                ? mode : QS_MODE_PERFORMANCE;
    }

    protected String getQsState() {
        return THERMAL_QS_STATES[getQsMode()];
    }

    protected void setQsMode(int mode) {
        if (mode < QS_MODE_BATTERY || mode > QS_MODE_PERFORMANCE) {
            return;
        }

        // Picking a tile mode is an explicit choice, so leave Cool mode.
        mSharedPrefs.edit()
                .putInt(THERMAL_QS_MODE, mode)
                .putBoolean(THERMAL_COOL_MODE, false)
                .apply();
        FileUtils.writeLine(THERMAL_SCONFIG, THERMAL_QS_STATES[mode]);
    }

    protected boolean isCoolModeEnabled() {
        return mSharedPrefs.getBoolean(THERMAL_COOL_MODE, false);
    }

    protected void setCoolModeEnabled(boolean enabled) {
        mSharedPrefs.edit().putBoolean(THERMAL_COOL_MODE, enabled).apply();

        if (enabled) {
            FileUtils.writeLine(THERMAL_SCONFIG, THERMAL_STATE_COOL);
            if (mTouchModeChanged) {
                resetTouchModes();
            }
        } else {
            FileUtils.writeLine(THERMAL_SCONFIG, getQsState());
        }
    }

    protected void setDefaultThermalProfile() {
        if (isCoolModeEnabled()) {
            FileUtils.writeLine(THERMAL_SCONFIG, THERMAL_STATE_COOL);
            return;
        }
        FileUtils.writeLine(THERMAL_SCONFIG, getQsState());
    }

    protected void setThermalProfile(String packageName) {
        if (isCoolModeEnabled()) {
            FileUtils.writeLine(THERMAL_SCONFIG, THERMAL_STATE_COOL);
            if (mTouchModeChanged) {
                resetTouchModes();
            }
            return;
        }

        String value = getValue();
        String modes[];
        String state = getQsState();

        if (value != null) {
            modes = value.split(":");

            if (modes[0].contains(packageName + ",")) {
                state = THERMAL_STATE_BENCHMARK;
            } else if (modes[1].contains(packageName + ",")) {
                state = THERMAL_STATE_BROWSER;
            } else if (modes[2].contains(packageName + ",")) {
                state = THERMAL_STATE_CAMERA;
            } else if (modes[3].contains(packageName + ",")) {
                state = THERMAL_STATE_DIALER;
            } else if (modes[4].contains(packageName + ",")) {
                state = THERMAL_STATE_GAMING;
            } else if (modes[5].contains(packageName + ",")) {
                state = THERMAL_STATE_STREAMING;
            }
        }
        FileUtils.writeLine(THERMAL_SCONFIG, state);

        if (state == THERMAL_STATE_BENCHMARK || state == THERMAL_STATE_GAMING) {
            updateTouchModes(packageName);
        } else if (mTouchModeChanged) {
            resetTouchModes();
        }
    }

    private void updateTouchModes(String packageName) {
        String values = mSharedPrefs.getString(packageName, null);
        resetTouchModes();

        if (values == null || values.isEmpty()) {
            return;
        }

        String[] value = values.split(",");
        int gameMode = Integer.parseInt(value[Constants.TOUCH_GAME_MODE]);
        int touchResponse = Integer.parseInt(value[Constants.TOUCH_RESPONSE]);
        int touchSensitivity = Integer.parseInt(value[Constants.TOUCH_SENSITIVITY]);
        int touchResistant = Integer.parseInt(value[Constants.TOUCH_RESISTANT]);
        int touchActiveMode = (touchResponse != 0 && touchSensitivity != 0 && touchResistant != 0)
                ? 1 : 0;
        try {
            mTouchFeature.setTouchMode(Constants.MODE_TOUCH_TOLERANCE, touchSensitivity);
            mTouchFeature.setTouchMode(Constants.MODE_TOUCH_UP_THRESHOLD, touchResponse);
            mTouchFeature.setTouchMode(Constants.MODE_TOUCH_EDGE_FILTER, touchResistant);
            mTouchFeature.setTouchMode(Constants.MODE_TOUCH_GAME_MODE, gameMode);
            mTouchFeature.setTouchMode(Constants.MODE_TOUCH_ACTIVE_MODE, touchActiveMode);
        } catch (RemoteException e) {
            // Do nothing
        }

        mTouchModeChanged = true;
        updateTouchRotation();
    }

    protected void resetTouchModes() {
        if (!mTouchModeChanged) {
            return;
        }

        try {
            mTouchFeature.resetTouchMode(Constants.MODE_TOUCH_GAME_MODE);
            mTouchFeature.resetTouchMode(Constants.MODE_TOUCH_ACTIVE_MODE);
            mTouchFeature.resetTouchMode(Constants.MODE_TOUCH_UP_THRESHOLD);
            mTouchFeature.resetTouchMode(Constants.MODE_TOUCH_TOLERANCE);
            mTouchFeature.resetTouchMode(Constants.MODE_TOUCH_EDGE_FILTER);
            mTouchFeature.resetTouchMode(Constants.MODE_TOUCH_ROTATION);
        } catch (RemoteException e) {
            // Do nothing
        }

        mTouchModeChanged = false;
    }

    protected void updateTouchRotation() {
        if (!mTouchModeChanged) {
            return;
        }

        int touchRotation = 0;
        switch (mDisplay.getRotation()) {
            case Surface.ROTATION_0:
                touchRotation = 0;
                break;
            case Surface.ROTATION_90:
                touchRotation = 1;
                break;
            case Surface.ROTATION_180:
                touchRotation = 2;
                break;
            case Surface.ROTATION_270:
                touchRotation = 3;
                break;
        }

        try {
            mTouchFeature.setTouchMode(Constants.MODE_TOUCH_ROTATION, touchRotation);
        } catch (RemoteException e) {
            // Do nothing
        }
    }
}
