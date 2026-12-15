package com.sightline.app.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sightline.app.ui.components.PrecisionDialSlider
import com.sightline.app.ui.components.pressScaleClickable
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTypography

internal enum class ExposureTab(val label: String) {
    AUTO("AUTO"),
    SHUTTER("SHUTTER"),
    ISO("ISO"),
    EV("EV")
}

internal val SHUTTER_STOPS: List<Pair<String, Long>> = listOf(
    "1/4000" to 250_000L,
    "1/2000" to 500_000L,
    "1/1000" to 1_000_000L,
    "1/500" to 2_000_000L,
    "1/250" to 4_000_000L,
    "1/125" to 8_000_000L,
    "1/60" to 16_666_666L,
    "1/30" to 33_333_333L,
    "1/15" to 66_666_666L,
    "1/8" to 125_000_000L,
    "1/4" to 250_000_000L,
    "1/2" to 500_000_000L,
    "1s" to 1_000_000_000L
)

internal val ISO_STOPS: List<Int> = listOf(50, 100, 200, 400, 800, 1600, 3200, 6400)

@Composable
internal fun ProCameraExposurePanel(
    capabilities: ProCameraCapabilities,
    telemetry: LiveCameraTelemetry,
    effectiveFocal35: Int,
    exposureTab: ExposureTab,
    manualShutterNs: Long?,
    manualIso: Int?,
    evIndex: Int,
    onSelectTab: (ExposureTab) -> Unit,
    onSelectAuto: () -> Unit,
    onSelectShutter: (Long) -> Unit,
    onSelectIso: (Int) -> Unit,
    onChangeEv: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(SightlineColors.SurfaceLow)
            .border(1.dp, SightlineColors.Hairline, RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val tabs = if (capabilities.supportsManualSensor) {
                ExposureTab.entries
            } else {
                listOf(ExposureTab.AUTO, ExposureTab.EV)
            }
            tabs.forEach { tab ->
                val sel = exposureTab == tab
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (sel) SightlineColors.FilmAmber else SightlineColors.SurfaceMid)
                        .pressScaleClickable {
                            onSelectTab(tab)
                            if (tab == ExposureTab.AUTO) onSelectAuto()
                        }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = tab.label,
                        style = SightlineTypography.monoMeta(
                            10.sp,
                            if (sel) SightlineColors.Obsidian else SightlineColors.Ivory,
                            FontWeight.Bold
                        )
                    )
                }
            }
        }

        when (exposureTab) {
            ExposureTab.AUTO -> {
                Text(
                    text = "Auto exposure active (${telemetry.formatExposureLine(effectiveFocal35).ifEmpty { "Metering" }})",
                    style = SightlineTypography.monoMeta(10.5.sp, SightlineColors.WarmStone),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }
            ExposureTab.SHUTTER -> {
                val stops = SHUTTER_STOPS.filter { it.second in capabilities.exposureTimeNsRange }
                    .ifEmpty { SHUTTER_STOPS.subList(3, 10) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    stops.forEach { (label, ns) ->
                        val sel = manualShutterNs == ns
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) SightlineColors.FilmAmber else SightlineColors.SurfaceMid)
                                .pressScaleClickable { onSelectShutter(ns) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = label,
                                style = SightlineTypography.monoMeta(
                                    10.5.sp,
                                    if (sel) SightlineColors.Obsidian else SightlineColors.Ivory,
                                    FontWeight.Bold
                                )
                            )
                        }
                    }
                }
            }
            ExposureTab.ISO -> {
                val stops = ISO_STOPS.filter { it in capabilities.isoRange }
                    .ifEmpty { listOf(100, 200, 400, 800, 1600) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    stops.forEach { isoVal ->
                        val sel = manualIso == isoVal
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) SightlineColors.FilmAmber else SightlineColors.SurfaceMid)
                                .pressScaleClickable { onSelectIso(isoVal) }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "$isoVal",
                                style = SightlineTypography.monoMeta(
                                    10.5.sp,
                                    if (sel) SightlineColors.Obsidian else SightlineColors.Ivory,
                                    FontWeight.Bold
                                )
                            )
                        }
                    }
                }
            }
            ExposureTab.EV -> {
                if (capabilities.evRange.last > capabilities.evRange.first) {
                    PrecisionDialSlider(
                        label = "Exposure Bias",
                        value = evIndex.toFloat(),
                        range = capabilities.evRange.first.toFloat()..capabilities.evRange.last.toFloat(),
                        defaultValue = 0f,
                        formatValue = { "%+.1f EV".format(it * capabilities.evStep) },
                        onValueChange = { onChangeEv(it.toInt()) }
                    )
                }
            }
        }
    }
}
