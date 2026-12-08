/*
 * Copyright (C) 2021 crDroid Android Project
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

package org.lineageos.settings;

import android.content.Context;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.view.Display;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class RefreshRateTileService extends TileService {
    private static final String KEY_MIN_REFRESH_RATE = "min_refresh_rate";
    private static final String KEY_PREFERRED_REFRESH_RATE = "preferred_refresh_rate";
    private static final String KEY_PEAK_REFRESH_RATE = "peak_refresh_rate";
    private static final int ICON_SIZE_PX = 96;

    private Context context;
    private Tile tile;

    private final List<Integer> availableRates = new ArrayList<>();
    private final Map<String, Icon> iconCache = new HashMap<>();
    private int activeRateMin;
    private int activeRateMax;
    private boolean observing = false;

    private final ContentObserver settingsObserver =
            new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean selfChange) {
            syncFromSettings();
            updateTileView();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        context = getApplicationContext();
        Display.Mode mode = context.getDisplay().getMode();
        Display.Mode[] modes = context.getDisplay().getSupportedModes();
        for (Display.Mode m : modes) {
            if (m.getPhysicalWidth() == mode.getPhysicalWidth() &&
                m.getPhysicalHeight() == mode.getPhysicalHeight()) {
                int rate = Math.round(m.getRefreshRate());
                if (!availableRates.contains(rate)) {
                    availableRates.add(rate);
                }
            }
        }
        Collections.sort(availableRates);
        syncFromSettings();
    }

    private int getSettingIndex(String key, int fallbackRate, int fallbackIndex) {
        if (availableRates.isEmpty()) {
            return -1;
        }
        float rate = Settings.System.getFloat(context.getContentResolver(), key, fallbackRate);
        int idx = availableRates.indexOf(Math.round(rate));
        return idx >= 0 ? idx : fallbackIndex;
    }

    private void syncFromSettings() {
        if (availableRates.isEmpty()) {
            activeRateMin = -1;
            activeRateMax = -1;
            return;
        }
        int minRateDefault = availableRates.get(0);
        int maxIdx = availableRates.size() - 1;
        int maxRateDefault = availableRates.get(maxIdx);

        activeRateMin = getSettingIndex(KEY_MIN_REFRESH_RATE, minRateDefault, 0);
        activeRateMax = getSettingIndex(KEY_PEAK_REFRESH_RATE, maxRateDefault, maxIdx);
        if (activeRateMin > activeRateMax) {
            activeRateMin = activeRateMax;
        }
    }

    private void cycleRefreshRate() {
        if (availableRates.isEmpty()) {
            return;
        }
        int maxIdx = availableRates.size() - 1;
        if (activeRateMin < 0 || activeRateMax < 0 || activeRateMin > activeRateMax) {
            activeRateMin = maxIdx;
            activeRateMax = maxIdx;
        } else if (activeRateMax == maxIdx) {
            if (activeRateMin == activeRateMax) {
                activeRateMin = 0;
            } else {
                activeRateMin++;
            }
            activeRateMax = activeRateMin;
        } else {
            activeRateMax++;
        }

        int minRate = availableRates.get(activeRateMin);
        int maxRate = availableRates.get(activeRateMax);
        Settings.System.putFloat(context.getContentResolver(), KEY_MIN_REFRESH_RATE, minRate);
        Settings.System.putFloat(context.getContentResolver(), KEY_PEAK_REFRESH_RATE, maxRate);
        Settings.System.putFloat(context.getContentResolver(), KEY_PREFERRED_REFRESH_RATE,
                minRate == maxRate ? maxRate : 0f);
    }

    private Icon getOrCreateRateIcon(String text) {
        Icon cached = iconCache.get(text);
        if (cached != null) {
            return cached;
        }

        int size = ICON_SIZE_PX;
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);

        float strokeWidth = size * 0.075f;
        float inset = strokeWidth / 2f + size * 0.04f;
        RectF arcBounds = new RectF(inset, inset, size - inset, size - inset);

        Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        ringPaint.setColor(Color.WHITE);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(strokeWidth);
        ringPaint.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawArc(arcBounds, 90f, 270f, false, ringPaint);

        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));

        int len = text.length();
        float textSize = len <= 2 ? size * 0.36f : (len == 3 ? size * 0.30f : size * 0.25f);
        textPaint.setTextSize(textSize);

        float innerDiameter = size - 2f * (inset + strokeWidth / 2f);
        float maxTextWidth = innerDiameter * 0.84f;
        float measuredWidth = textPaint.measureText(text);
        if (measuredWidth > maxTextWidth && measuredWidth > 0f) {
            textPaint.setTextSize(textSize * (maxTextWidth / measuredWidth));
        }

        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float centerX = size / 2f;
        float baselineY = size / 2f - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(text, centerX, baselineY, textPaint);

        Icon icon = Icon.createWithBitmap(bitmap);
        iconCache.put(text, icon);
        return icon;
    }

    private void updateTileView() {
        if (tile == null || availableRates.isEmpty() || activeRateMin < 0 || activeRateMax < 0) {
            return;
        }
        int min = availableRates.get(activeRateMin);
        int max = availableRates.get(activeRateMax);

        String displayText = min == max
                ? String.format(Locale.US, "%d Hz", min)
                : String.format(Locale.US, "%d Hz - %d Hz", min, max);
        String iconText = min == max ? String.valueOf(max) : "Auto";

        tile.setIcon(getOrCreateRateIcon(iconText));
        tile.setContentDescription(displayText);
        tile.setSubtitle(displayText);
        tile.setState(Tile.STATE_ACTIVE);
        tile.updateTile();
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        tile = getQsTile();
        if (!observing) {
            context.getContentResolver().registerContentObserver(
                    Settings.System.getUriFor(KEY_MIN_REFRESH_RATE), false, settingsObserver);
            context.getContentResolver().registerContentObserver(
                    Settings.System.getUriFor(KEY_PEAK_REFRESH_RATE), false, settingsObserver);
            observing = true;
        }
        syncFromSettings();
        updateTileView();
    }

    @Override
    public void onStopListening() {
        super.onStopListening();
        if (observing) {
            context.getContentResolver().unregisterContentObserver(settingsObserver);
            observing = false;
        }
    }

    @Override
    public void onClick() {
        super.onClick();
        cycleRefreshRate();
        syncFromSettings();
        updateTileView();
    }
}
