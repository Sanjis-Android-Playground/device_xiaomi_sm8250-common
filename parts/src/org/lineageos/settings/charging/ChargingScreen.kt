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

package org.lineageos.settings.charging

import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import lineageos.health.HealthInterface
import org.lineageos.settings.R
import java.util.Locale
import kotlin.math.roundToInt

private const val POLL_INTERVAL_MS = 1500L

@Composable
fun ChargingServiceTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val darkTheme = isSystemInDarkTheme()
    val colorScheme = if (darkTheme) {
        dynamicDarkColorScheme(context)
    } else {
        dynamicLightColorScheme(context)
    }
    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

@Composable
private fun pageBackgroundColor() = if (isSystemInDarkTheme()) {
    MaterialTheme.colorScheme.surface
} else {
    MaterialTheme.colorScheme.surfaceContainer
}

@Composable
private fun cardContainerColor() = if (isSystemInDarkTheme()) {
    MaterialTheme.colorScheme.surfaceContainerHigh
} else {
    MaterialTheme.colorScheme.surfaceContainerLowest
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChargingServiceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val utils = remember { ChargingModeUtils(context) }

    var telemetry by remember { mutableStateOf(utils.readTelemetry()) }
    var profile by remember { mutableStateOf(utils.getProfile()) }
    var slowLimitMa by remember { mutableIntStateOf(utils.getSlowLimitMa()) }
    var fastLimitMa by remember { mutableIntStateOf(utils.getFastLimitMa()) }
    var tempLimitC by remember { mutableIntStateOf(utils.getTempLimitC()) }
    var bypassGaming by remember { mutableStateOf(utils.isBypassWhileGamingEnabled()) }
    var bypassReconnect by remember { mutableStateOf(utils.isKeepAfterReconnectEnabled()) }
    var bypassActive by remember { mutableStateOf(utils.isBypassActive()) }

    var nightSummary by remember { mutableStateOf(readNightSummary(context, utils)) }
    var limitSummary by remember { mutableStateOf(readLimitSummary(context, utils)) }

    var showLimitSheet by remember { mutableStateOf(false) }
    var showNightDialog by remember { mutableStateOf(false) }
    var showChargeLimitDialog by remember { mutableStateOf(false) }

    fun refreshAll() {
        telemetry = utils.readTelemetry()
        profile = utils.getProfile()
        slowLimitMa = utils.getSlowLimitMa()
        fastLimitMa = utils.getFastLimitMa()
        bypassActive = utils.isBypassActive()
        nightSummary = readNightSummary(context, utils)
        limitSummary = readLimitSummary(context, utils)
    }

    LaunchedEffect(Unit) {
        while (true) {
            refreshAll()
            delay(POLL_INTERVAL_MS)
        }
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                refreshAll()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        onDispose {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = pageBackgroundColor(),
        topBar = {
            LargeTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.charging_service_title),
                        fontWeight = FontWeight.Normal
                    )
                },
                navigationIcon = {
                    Box(
                        modifier = Modifier
                            .padding(start = 12.dp, end = 4.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .clickable(onClick = onBack),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_charging_back),
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = pageBackgroundColor(),
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            // 1. Hero card
            item {
                HeroStatusCard(telemetry = telemetry)
            }

            // 2. Charging speed
            item {
                SectionHeader(stringResource(R.string.charging_section_speed))
                SpeedSegmentedSelector(
                    selectedProfile = profile,
                    onSelect = { newProfile ->
                        if (!ChargingModeUtils.isSpeedSupported()) {
                            Toast.makeText(
                                context,
                                R.string.charging_mode_unsupported,
                                Toast.LENGTH_SHORT
                            ).show()
                        } else if (!utils.setProfile(newProfile)) {
                            Toast.makeText(
                                context,
                                R.string.charging_mode_error,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        refreshAll()
                    }
                )
                Spacer(Modifier.height(12.dp))
                SpeedDescriptionCard(
                    profile = profile,
                    slowLimitMa = slowLimitMa,
                    fastLimitMa = fastLimitMa,
                    onAdjustClick = { showLimitSheet = true }
                )
            }

            // 3. Battery care
            item {
                SectionHeader(stringResource(R.string.charging_section_battery_care))
                GroupedActionRow(
                    iconRes = R.drawable.ic_charging_night,
                    title = stringResource(R.string.charging_night_title),
                    summary = nightSummary,
                    shape = RoundedCornerShape(
                        topStart = 24.dp,
                        topEnd = 24.dp,
                        bottomStart = 6.dp,
                        bottomEnd = 6.dp
                    ),
                    onClick = { showNightDialog = true }
                )
                Spacer(Modifier.height(3.dp))
                GroupedActionRow(
                    iconRes = R.drawable.ic_charging_limit,
                    title = stringResource(R.string.charging_limit_title),
                    summary = limitSummary,
                    shape = RoundedCornerShape(
                        topStart = 6.dp,
                        topEnd = 6.dp,
                        bottomStart = 24.dp,
                        bottomEnd = 24.dp
                    ),
                    onClick = { showChargeLimitDialog = true }
                )
            }

            // 4. Bypass charging
            item {
                val bypassSupported = ChargingModeUtils.isBypassSupported()
                val plugged = telemetry.plugged
                val bypassSummaryText = when {
                    !bypassSupported -> stringResource(R.string.charging_mode_unsupported)
                    !plugged -> stringResource(R.string.charging_bypass_summary_unplugged)
                    bypassActive -> stringResource(R.string.charging_bypass_summary_active)
                    else -> stringResource(R.string.charging_bypass_summary_ready)
                }

                SectionHeader(stringResource(R.string.charging_section_bypass))
                GroupedSwitchRow(
                    iconRes = R.drawable.ic_charging_bypass,
                    title = stringResource(R.string.charging_bypass_title),
                    summary = bypassSummaryText,
                    checked = bypassActive && plugged,
                    enabled = bypassSupported && plugged,
                    shape = RoundedCornerShape(
                        topStart = 24.dp,
                        topEnd = 24.dp,
                        bottomStart = 6.dp,
                        bottomEnd = 6.dp
                    ),
                    onCheckedChange = { enable ->
                        val res = utils.setManualBypassEnabled(enable)
                        if (!res.safe && res.reason != null) {
                            Toast.makeText(context, res.reason, Toast.LENGTH_SHORT).show()
                        }
                        refreshAll()
                    }
                )
                Spacer(Modifier.height(3.dp))
                GroupedSwitchRow(
                    iconRes = R.drawable.ic_charging_gaming,
                    title = stringResource(R.string.charging_bypass_gaming_title),
                    summary = stringResource(R.string.charging_bypass_gaming_summary),
                    checked = bypassGaming,
                    enabled = bypassSupported,
                    shape = RoundedCornerShape(6.dp),
                    onCheckedChange = { enabled ->
                        bypassGaming = enabled
                        utils.setBypassWhileGamingEnabled(enabled)
                        refreshAll()
                    }
                )
                Spacer(Modifier.height(3.dp))
                GroupedSwitchRow(
                    iconRes = R.drawable.ic_charging_reconnect,
                    title = stringResource(R.string.charging_bypass_reconnect_title),
                    summary = stringResource(R.string.charging_bypass_reconnect_summary),
                    checked = bypassReconnect,
                    enabled = bypassSupported,
                    shape = RoundedCornerShape(
                        topStart = 6.dp,
                        topEnd = 6.dp,
                        bottomStart = 24.dp,
                        bottomEnd = 24.dp
                    ),
                    onCheckedChange = { enabled ->
                        bypassReconnect = enabled
                        utils.setKeepAfterReconnectEnabled(enabled)
                    }
                )
            }

            // 5. Temperature cap
            item {
                SectionHeader(stringResource(R.string.charging_section_temperature))
                TemperatureCapCard(
                    tempLimitC = tempLimitC,
                    onTempChange = { newCap ->
                        tempLimitC = newCap
                        utils.setTempLimitC(newCap)
                    }
                )
            }

            // 6. Details grid + Limiting factor + Info footer
            item {
                SectionHeader(stringResource(R.string.charging_section_details))
                DetailsSection(telemetry = telemetry)
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_info_outline),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.charging_info_footer),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 17.sp
                    )
                }
            }
        }
    }

    if (showLimitSheet && profile != ChargingModeUtils.PROFILE_SUPERFAST) {
        AdjustLimitBottomSheet(
            isSlow = profile == ChargingModeUtils.PROFILE_SLOW,
            currentMa = if (profile == ChargingModeUtils.PROFILE_SLOW) slowLimitMa else fastLimitMa,
            tempLimitC = tempLimitC,
            onDismiss = { showLimitSheet = false },
            onSave = { chosenMa ->
                if (profile == ChargingModeUtils.PROFILE_SLOW) {
                    utils.setSlowLimitMa(chosenMa)
                    slowLimitMa = chosenMa
                } else {
                    utils.setFastLimitMa(chosenMa)
                    fastLimitMa = chosenMa
                }
                showLimitSheet = false
                refreshAll()
            }
        )
    }

    if (showNightDialog) {
        NightChargingDialog(
            utils = utils,
            onDismiss = { showNightDialog = false },
            onApplied = {
                showNightDialog = false
                refreshAll()
                ChargingTileService.requestUpdate(context)
            }
        )
    }

    if (showChargeLimitDialog) {
        ChargeLimitDialog(
            utils = utils,
            onDismiss = { showChargeLimitDialog = false },
            onApplied = {
                showChargeLimitDialog = false
                refreshAll()
            }
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(top = 24.dp, bottom = 10.dp, start = 4.dp)
    )
}

@Composable
private fun HeroStatusCard(telemetry: ChargingModeUtils.Telemetry) {
    val animatedProgress by animateFloatAsState(
        targetValue = (telemetry.capacity.coerceIn(0, 100)) / 100f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "battery_ring"
    )
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val progressColor = MaterialTheme.colorScheme.primary

    val statusText = when {
        telemetry.bypassActive -> stringResource(R.string.charging_status_bypassing)
        telemetry.full -> stringResource(R.string.charging_status_full)
        telemetry.charging -> stringResource(R.string.charging_status_charging)
        else -> stringResource(R.string.charging_status_on_battery)
    }
    val subtitleText = when {
        telemetry.bypassActive -> stringResource(R.string.charging_power_bypass_subtitle)
        telemetry.full -> stringResource(R.string.charging_power_full_subtitle)
        telemetry.charging -> stringResource(R.string.charging_power_charging_subtitle)
        else -> stringResource(R.string.charging_power_discharging_subtitle)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = cardContainerColor()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(112.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokePx = 10.dp.toPx()
                        val inset = strokePx / 2f + 2f
                        val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                        drawArc(
                            color = trackColor,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = progressColor,
                            startAngle = -90f,
                            sweepAngle = animatedProgress * 360f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }
                    Text(
                        text = String.format(Locale.getDefault(), "%d%%", telemetry.capacity),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Spacer(Modifier.width(20.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = String.format(Locale.getDefault(), "%.1f W", telemetry.watts),
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Normal,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 17.sp
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_charging_temp),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = String.format(Locale.getDefault(), "%.1f °C", telemetry.tempDeciC / 10f),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun SpeedSegmentedSelector(
    selectedProfile: String,
    onSelect: (String) -> Unit
) {
    val options = listOf(
        Triple(ChargingModeUtils.PROFILE_SLOW, R.string.charging_speed_slow, R.drawable.ic_charging_slow),
        Triple(ChargingModeUtils.PROFILE_FAST, R.string.charging_speed_fast, R.drawable.ic_charging_fast),
        Triple(ChargingModeUtils.PROFILE_SUPERFAST, R.string.charging_speed_superfast, R.drawable.ic_charging_superfast)
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEachIndexed { index, (key, labelRes, iconRes) ->
            val selected = selectedProfile == key
            val startCorner by animateDpAsState(
                targetValue = if (selected || index == 0) 28.dp else 10.dp,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "seg_start_$index"
            )
            val endCorner by animateDpAsState(
                targetValue = if (selected || index == options.lastIndex) 28.dp else 10.dp,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "seg_end_$index"
            )
            val bgColor by animateColorAsState(
                targetValue = if (selected) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
                label = "seg_bg_$index"
            )
            val iconColor by animateColorAsState(
                targetValue = if (selected) {
                    MaterialTheme.colorScheme.onSecondary
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
                label = "seg_fg_$index"
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelect(key) },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(
                            RoundedCornerShape(
                                topStart = startCorner,
                                bottomStart = startCorner,
                                topEnd = endCorner,
                                bottomEnd = endCorner
                            )
                        )
                        .background(bgColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = stringResource(labelRes),
                        tint = iconColor,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun SpeedDescriptionCard(
    profile: String,
    slowLimitMa: Int,
    fastLimitMa: Int,
    onAdjustClick: () -> Unit
) {
    val isSlow = profile == ChargingModeUtils.PROFILE_SLOW
    val isFast = profile == ChargingModeUtils.PROFILE_FAST

    val title = when {
        isSlow -> stringResource(R.string.charging_speed_slow)
        isFast -> stringResource(R.string.charging_speed_fast)
        else -> stringResource(R.string.charging_speed_superfast)
    }
    val limitLabel = when {
        isSlow -> stringResource(
            R.string.charging_speed_up_to,
            ChargingModeUtils.formatAmps(slowLimitMa)
        )
        isFast -> stringResource(
            R.string.charging_speed_up_to,
            ChargingModeUtils.formatAmps(fastLimitMa)
        )
        else -> stringResource(R.string.charging_speed_max_hw)
    }
    val desc = when {
        isSlow -> stringResource(R.string.charging_speed_slow_desc)
        isFast -> stringResource(R.string.charging_speed_fast_desc)
        else -> stringResource(R.string.charging_speed_superfast_desc)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = cardContainerColor()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = limitLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
            AnimatedVisibility(visible = isSlow || isFast) {
                Row(
                    modifier = Modifier
                        .padding(top = 14.dp)
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .clickable(onClick = onAdjustClick)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_charging_tune),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.charging_adjust_limit),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupedActionRow(
    iconRes: Int,
    title: String,
    summary: String,
    shape: RoundedCornerShape,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = cardContainerColor()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_charging_chevron),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun GroupedSwitchRow(
    iconRes: Int,
    title: String,
    summary: String,
    checked: Boolean,
    enabled: Boolean,
    shape: RoundedCornerShape,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = cardContainerColor()
    ) {
        Row(
            modifier = Modifier.padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                    alpha = if (enabled) 1f else 0.5f
                ),
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(16.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface.copy(
                        alpha = if (enabled) 1f else 0.6f
                    )
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                        alpha = if (enabled) 1f else 0.6f
                    )
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled
            )
        }
    }
}

@Composable
private fun TemperatureCapCard(
    tempLimitC: Int,
    onTempChange: (Int) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = cardContainerColor()
    ) {
        Column(modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_charging_temp),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.charging_temp_title),
                        style = MaterialTheme.typography.bodyLarge,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.charging_temp_summary),
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = String.format(Locale.getDefault(), "%d °C", tempLimitC),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(6.dp))
            Slider(
                value = tempLimitC.toFloat(),
                onValueChange = { onTempChange(it.roundToInt()) },
                valueRange = ChargingModeUtils.TEMP_LIMIT_MIN_C.toFloat()..ChargingModeUtils.TEMP_LIMIT_MAX_C.toFloat(),
                steps = ChargingModeUtils.TEMP_LIMIT_MAX_C - ChargingModeUtils.TEMP_LIMIT_MIN_C - 1
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "${ChargingModeUtils.TEMP_LIMIT_MIN_C} °C",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${ChargingModeUtils.TEMP_LIMIT_MAX_C} °C",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DetailsSection(telemetry: ChargingModeUtils.Telemetry) {
    val currentLabel = if (telemetry.charging || telemetry.full) {
        stringResource(R.string.charging_detail_to_battery)
    } else {
        stringResource(R.string.charging_detail_from_battery)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DetailTile(
                modifier = Modifier.weight(1f),
                label = currentLabel,
                value = String.format(Locale.getDefault(), "%d mA", telemetry.currentMa)
            )
            DetailTile(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.charging_detail_voltage),
                value = String.format(Locale.getDefault(), "%.2f V", telemetry.voltageV)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DetailTile(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.charging_detail_stage),
                value = telemetry.chargeStage ?: "Not charging"
            )
            DetailTile(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.charging_detail_charger),
                value = telemetry.chargerType ?: "None"
            )
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = cardContainerColor()
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_charging_gauge),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(
                        text = stringResource(R.string.charging_detail_limiting_factor),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = telemetry.limitingFactor ?: "None",
                        fontSize = 17.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailTile(
    modifier: Modifier = Modifier,
    label: String,
    value: String
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = cardContainerColor()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = value,
                fontSize = 18.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdjustLimitBottomSheet(
    isSlow: Boolean,
    currentMa: Int,
    tempLimitC: Int,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit
) {
    val minMa = if (isSlow) ChargingModeUtils.SLOW_MIN_MA else ChargingModeUtils.FAST_MIN_MA
    val maxMa = if (isSlow) ChargingModeUtils.SLOW_MAX_MA else ChargingModeUtils.FAST_MAX_MA
    val defaultMa = if (isSlow) ChargingModeUtils.SLOW_DEFAULT_MA else ChargingModeUtils.FAST_DEFAULT_MA
    val stepCount = ((maxMa - minMa) / ChargingModeUtils.LIMIT_STEP_MA) - 1

    var selectedMa by remember { mutableIntStateOf(currentMa) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(
                            if (isSlow) R.drawable.ic_charging_slow else R.drawable.ic_charging_fast
                        ),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(
                        text = stringResource(
                            R.string.charging_limit_sheet_title,
                            stringResource(if (isSlow) R.string.charging_speed_slow else R.string.charging_speed_fast)
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.charging_limit_sheet_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(22.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = ChargingModeUtils.formatAmps(selectedMa),
                    fontSize = 34.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (selectedMa == defaultMa) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.charging_limit_sheet_default),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Slider(
                value = selectedMa.toFloat(),
                onValueChange = { raw ->
                    val snapped = ((raw / 100f).roundToInt() * 100).coerceIn(minMa, maxMa)
                    selectedMa = snapped
                },
                valueRange = minMa.toFloat()..maxMa.toFloat(),
                steps = stepCount
            )

            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = ChargingModeUtils.formatAmps(minMa),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = ChargingModeUtils.formatAmps(maxMa),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_charging_temp),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.charging_limit_sheet_temp_hint, tempLimitC),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }

            Spacer(Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { selectedMa = defaultMa }) {
                    Text(stringResource(R.string.charging_limit_sheet_reset))
                }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onSave(selectedMa) }) {
                    Text(stringResource(R.string.charging_limit_sheet_done))
                }
            }
        }
    }
}

@Composable
private fun NightChargingDialog(
    utils: ChargingModeUtils,
    onDismiss: () -> Unit,
    onApplied: () -> Unit
) {
    val context = LocalContext.current
    var selectedMode by remember {
        mutableIntStateOf(
            if (!utils.isChargingControlEnabled()
                || utils.getChargingControlMode() == HealthInterface.MODE_LIMIT
            ) {
                HealthInterface.MODE_NONE
            } else {
                utils.getChargingControlMode()
            }
        )
    }
    var startTimeSec by remember { mutableIntStateOf(utils.getChargingControlStartTime()) }
    var targetTimeSec by remember { mutableIntStateOf(utils.getChargingControlTargetTime()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.charging_night_dialog_title)) },
        text = {
            Column {
                val choices = listOf(
                    HealthInterface.MODE_NONE to R.string.charging_night_mode_off,
                    HealthInterface.MODE_AUTO to R.string.charging_night_mode_auto,
                    HealthInterface.MODE_MANUAL to R.string.charging_night_mode_manual
                )
                choices.forEach { (mode, labelRes) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedMode = mode }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedMode == mode,
                            onClick = { selectedMode = mode }
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                AnimatedVisibility(visible = selectedMode == HealthInterface.MODE_MANUAL) {
                    Column(modifier = Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp)) {
                        TimePickerRow(
                            label = stringResource(R.string.charging_night_start_time),
                            timeText = formatTimeOfDay(context, startTimeSec),
                            onClick = {
                                val h = startTimeSec / 3600
                                val m = (startTimeSec % 3600) / 60
                                TimePickerDialog(
                                    context,
                                    { _, hour, minute -> startTimeSec = hour * 3600 + minute * 60 },
                                    h, m, DateFormat.is24HourFormat(context)
                                ).show()
                            }
                        )
                        Spacer(Modifier.height(6.dp))
                        TimePickerRow(
                            label = stringResource(R.string.charging_night_target_time),
                            timeText = formatTimeOfDay(context, targetTimeSec),
                            onClick = {
                                val h = targetTimeSec / 3600
                                val m = (targetTimeSec % 3600) / 60
                                TimePickerDialog(
                                    context,
                                    { _, hour, minute -> targetTimeSec = hour * 3600 + minute * 60 },
                                    h, m, DateFormat.is24HourFormat(context)
                                ).show()
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val ok = if (selectedMode == HealthInterface.MODE_NONE) {
                    if (utils.getChargingControlMode() != HealthInterface.MODE_LIMIT) {
                        utils.setChargingControlEnabled(false)
                    } else {
                        true
                    }
                } else {
                    if (selectedMode == HealthInterface.MODE_MANUAL) {
                        utils.setChargingControlStartTime(startTimeSec)
                        utils.setChargingControlTargetTime(targetTimeSec)
                    }
                    utils.setChargingControlMode(selectedMode)
                        && utils.setChargingControlEnabled(true)
                }
                if (!ok) {
                    Toast.makeText(context, R.string.charging_mode_error, Toast.LENGTH_SHORT).show()
                }
                onApplied()
            }) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        }
    )
}

@Composable
private fun TimePickerRow(
    label: String,
    timeText: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = timeText,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

private fun formatTimeOfDay(context: Context, seconds: Int): String {
    val clamped = seconds.coerceIn(0, 24 * 3600 - 1)
    val hour = clamped / 3600
    val minute = (clamped % 3600) / 60
    return if (DateFormat.is24HourFormat(context)) {
        String.format(Locale.getDefault(), "%02d:%02d", hour, minute)
    } else {
        val amPm = if (hour < 12) "AM" else "PM"
        val h12 = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        String.format(Locale.getDefault(), "%d:%02d %s", h12, minute, amPm)
    }
}

@Composable
private fun ChargeLimitDialog(
    utils: ChargingModeUtils,
    onDismiss: () -> Unit,
    onApplied: () -> Unit
) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(utils.isChargeLimitEnabled()) }
    var limitPct by remember {
        mutableIntStateOf(((utils.getChargeLimitPercent().coerceIn(70, 95) / 5f).roundToInt() * 5))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.charging_limit_dialog_title)) },
        text = {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.charging_limit_dialog_enable),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "$limitPct%",
                    fontSize = 28.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.charging_limit_dialog_summary, limitPct),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Slider(
                    value = limitPct.toFloat(),
                    onValueChange = { raw ->
                        limitPct = ((raw / 5f).roundToInt() * 5).coerceIn(70, 95)
                    },
                    valueRange = 70f..95f,
                    steps = 4,
                    enabled = enabled
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                val ok = if (enabled) {
                    utils.setChargingControlLimit(limitPct)
                        && utils.setChargingControlMode(HealthInterface.MODE_LIMIT)
                        && utils.setChargingControlEnabled(true)
                } else if (utils.getChargingControlMode() == HealthInterface.MODE_LIMIT) {
                    utils.setChargingControlEnabled(false)
                } else {
                    true
                }
                if (!ok) {
                    Toast.makeText(context, R.string.charging_mode_error, Toast.LENGTH_SHORT).show()
                }
                onApplied()
            }) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        }
    )
}

private fun readNightSummary(context: Context, utils: ChargingModeUtils): String {
    if (!utils.isChargingControlSupported()) {
        return context.getString(R.string.charging_state_unsupported)
    }
    val mode = utils.getChargingControlMode()
    return if (!utils.isChargingControlEnabled() || mode == HealthInterface.MODE_LIMIT) {
        context.getString(R.string.charging_state_off)
    } else if (mode == HealthInterface.MODE_MANUAL) {
        val start = formatTimeOfDay(context, utils.getChargingControlStartTime())
        val target = formatTimeOfDay(context, utils.getChargingControlTargetTime())
        "$start – $target"
    } else {
        context.getString(R.string.charging_state_auto)
    }
}

private fun readLimitSummary(context: Context, utils: ChargingModeUtils): String {
    if (!utils.isChargingControlSupported()) {
        return context.getString(R.string.charging_state_unsupported)
    }
    return if (utils.isChargingControlEnabled()
        && utils.getChargingControlMode() == HealthInterface.MODE_LIMIT
    ) {
        "${utils.getChargeLimitPercent()}%"
    } else {
        context.getString(R.string.charging_state_off)
    }
}
