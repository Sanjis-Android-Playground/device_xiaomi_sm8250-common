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

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.IBinder;
import android.os.UserHandle;
import android.util.Log;

import org.lineageos.settings.thermal.ThermalUtils;

/**
 * Background monitor for Charging Service:
 * - Handles unplug/replug and "Keep after reconnecting"
 * - Handles "Bypass while gaming" when ThermalService reports a game/benchmark
 * - Enforces software-assisted battery temperature cap (35 °C – 46 °C)
 */
public class ChargingService extends Service {
    private static final String TAG = "ChargingService";

    private static volatile ChargingService sInstance;

    private ChargingModeUtils mUtils;
    private ThermalUtils mThermalUtils;
    private String mForegroundApp = "";

    private final BroadcastReceiver mPowerReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            final String action = intent.getAction();
            if (action == null) return;
            switch (action) {
                case Intent.ACTION_POWER_DISCONNECTED:
                    mUtils.handlePowerDisconnected();
                    break;
                case Intent.ACTION_POWER_CONNECTED:
                    mUtils.handlePowerConnected();
                    updateGamingBypass();
                    break;
                case Intent.ACTION_BATTERY_CHANGED:
                    int temp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
                    int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                    handleTemperatureCheck(temp, plugged != 0);
                    break;
            }
        }
    };

    public static void startService(Context context) {
        if (ChargingModeUtils.isSpeedSupported() || ChargingModeUtils.isBypassSupported()) {
            context.startServiceAsUser(
                    new Intent(context, ChargingService.class), UserHandle.CURRENT);
        }
    }

    public static void onForegroundAppChanged(String packageName) {
        ChargingService instance = sInstance;
        if (instance == null || packageName == null) {
            return;
        }
        instance.mForegroundApp = packageName;
        instance.updateGamingBypass();
    }

    public static void evaluateThermalCap(Context context) {
        ChargingService instance = sInstance;
        if (instance == null) {
            return;
        }
        int temp = instance.mUtils.getBatteryTempDeciC();
        boolean plugged = instance.mUtils.isChargerConnected();
        instance.handleTemperatureCheck(temp, plugged);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
        mUtils = new ChargingModeUtils(this);
        mThermalUtils = ThermalUtils.getInstance(this);

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_POWER_CONNECTED);
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
        filter.addAction(Intent.ACTION_BATTERY_CHANGED);
        registerReceiver(mPowerReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        Log.d(TAG, "ChargingService started");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        try {
            unregisterReceiver(mPowerReceiver);
        } catch (IllegalArgumentException ignored) {}
        if (sInstance == this) {
            sInstance = null;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void updateGamingBypass() {
        if (!mUtils.isBypassWhileGamingEnabled()) {
            if (mUtils.isGamingBypassActive()) {
                mUtils.setGamingBypassActive(false);
            }
            return;
        }
        if (!mUtils.isChargerConnected() || mForegroundApp.isEmpty()) {
            mUtils.setGamingBypassActive(false);
            return;
        }
        int state = mThermalUtils.getStateForPackage(mForegroundApp);
        boolean isGame = (state == ThermalUtils.STATE_GAMING
                || state == ThermalUtils.STATE_BENCHMARK);
        if (isGame != mUtils.isGamingBypassActive()) {
            mUtils.setGamingBypassActive(isGame);
        }
    }

    private void handleTemperatureCheck(int tempDeciC, boolean plugged) {
        if (!plugged || mUtils.isBypassActive()) {
            if (mUtils.isThermalCapActive()) {
                mUtils.setThermalCap(false, 0);
            }
            return;
        }

        int capDeciC = mUtils.getTempLimitC() * 10;
        if (tempDeciC >= capDeciC) {
            // Smoothly step down charging current based on how far above the cap we are
            int overDeciC = tempDeciC - capDeciC;
            int capMa;
            if (overDeciC >= 20) {
                capMa = 1000; // 1.0 A when >= 2 °C over cap
            } else if (overDeciC >= 10) {
                capMa = 1500; // 1.5 A when >= 1 °C over cap
            } else {
                capMa = 2000; // 2.0 A when at cap
            }
            mUtils.setThermalCap(true, capMa);
        } else if (mUtils.isThermalCapActive()
                && tempDeciC <= (capDeciC - ChargingModeUtils.TEMP_HYSTERESIS_DECIC)) {
            mUtils.setThermalCap(false, 0);
        }
    }
}
