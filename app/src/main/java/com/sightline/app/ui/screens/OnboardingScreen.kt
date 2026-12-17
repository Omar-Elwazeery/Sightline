package com.sightline.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sightline.app.ui.components.pressScaleClickable
import com.sightline.app.ui.icons.SightlineIcons
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTypography
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(
    onFinished: () -> Unit
) {
    val pageCount = 4
    val pagerState = rememberPagerState(pageCount = { pageCount })
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SightlineColors.Obsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 22.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top bar: brand mark + Skip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(SightlineColors.LeicaRed)
                )
                Text(
                    text = "SIGHTLINE",
                    style = SightlineTypography.monoMeta(11.sp, SightlineColors.Ivory, FontWeight.Bold)
                )
            }
            if (pagerState.currentPage < pageCount - 1) {
                Text(
                    text = "Skip",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = SightlineColors.WarmStone,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .pressScaleClickable(onClick = onFinished)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            } else {
                Spacer(modifier = Modifier.width(44.dp))
            }
        }

        // Swipeable intro slides
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 12.dp)
        ) { page ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center
            ) {
                when (page) {
                    0 -> IntroSlideWelcome()
                    1 -> IntroSlideAutoScanBox()
                    2 -> IntroSlidePoseAndOverlay()
                    else -> IntroSlideCritiqueAndDarkroom()
                }
            }
        }

        // Bottom controls: page dots + Next / Start Shooting
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(pageCount) { idx ->
                    val active = idx == pagerState.currentPage
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .height(6.dp)
                            .width(if (active) 22.dp else 6.dp)
                            .clip(CircleShape)
                            .background(if (active) SightlineColors.FilmAmber else SightlineColors.SurfaceHigh)
                    )
                }
            }

            val isLast = pagerState.currentPage == pageCount - 1
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(27.dp))
                    .background(if (isLast) SightlineColors.FilmAmber else SightlineColors.Ivory)
                    .pressScaleClickable {
                        if (isLast) {
                            onFinished()
                        } else {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isLast) "Start Shooting" else "Next",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SightlineColors.Obsidian
                )
            }
        }
    }
}

@Composable
private fun IntroSlideWelcome() {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        // Minimal Leica rangefinder visual card
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = SightlineColors.SurfaceLow,
            border = BorderStroke(1.dp, SightlineColors.Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(SightlineColors.Obsidian)
                    .border(1.dp, SightlineColors.ImageOutline, RoundedCornerShape(14.dp))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val gridColor = SightlineColors.Ivory.copy(alpha = 0.12f)
                    drawLine(gridColor, Offset(w / 3f, 0f), Offset(w / 3f, h), 1.dp.toPx())
                    drawLine(gridColor, Offset(w * 2f / 3f, 0f), Offset(w * 2f / 3f, h), 1.dp.toPx())
                    drawLine(gridColor, Offset(0f, h / 3f), Offset(w, h / 3f), 1.dp.toPx())
                    drawLine(gridColor, Offset(0f, h * 2f / 3f), Offset(w, h * 2f / 3f), 1.dp.toPx())

                    val target = Offset(w / 3f, h / 3f)
                    drawCircle(SightlineColors.LockGreen.copy(alpha = 0.16f), 26.dp.toPx(), target)
                    drawCircle(SightlineColors.LockGreen, 18.dp.toPx(), target, style = Stroke(2.dp.toPx()))
                    drawCircle(SightlineColors.LockGreen, 4.5.dp.toPx(), target)

                    val cx = w * 0.5f
                    val cy = h * 0.5f
                    drawLine(
                        SightlineColors.LockGreen.copy(alpha = 0.7f),
                        Offset(cx - 12.dp.toPx(), cy),
                        Offset(cx + 12.dp.toPx(), cy),
                        1.8.dp.toPx(),
                        StrokeCap.Round
                    )
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 14.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xEB11100E))
                        .border(1.dp, SightlineColors.LockGreen.copy(alpha = 0.5f), RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(SightlineColors.LockGreen)
                    )
                    Text(
                        text = "Take the shot",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = SightlineColors.LockGreen
                    )
                    Text(
                        text = "91",
                        style = SightlineTypography.monoMeta(10.5.sp, SightlineColors.Obsidian, FontWeight.Bold),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(SightlineColors.LockGreen)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "100% OFFLINE · PRIVATE",
                style = SightlineTypography.monoMeta(10.5.sp, SightlineColors.FilmAmber, FontWeight.Bold)
            )
            Text(
                text = "Your second pair of eyes for better photos",
                style = SightlineTypography.displaySerif(28.sp)
            )
            Text(
                text = "Sightline helps you frame the shot live, scores your photo offline, and lets you finish it like film — without ever uploading anything.",
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = SightlineColors.WarmStone
            )
        }
    }
}

@Composable
private fun IntroSlideAutoScanBox() {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "HOW FRAMING WORKS",
                style = SightlineTypography.monoMeta(10.5.sp, SightlineColors.FilmAmber, FontWeight.Bold)
            )
            Text(
                text = "Auto, Scan & Box do different jobs",
                style = SightlineTypography.displaySerif(26.sp)
            )
            Text(
                text = "Pick the one that matches what you need in the moment:",
                fontSize = 13.5.sp,
                color = SightlineColors.WarmStone
            )
        }

        FeatureExplainCard(
            icon = SightlineIcons.Viewfinder,
            badge = "AUTO",
            accent = SightlineColors.Ivory,
            title = "Live framing coach",
            body = "Just point your phone. Sightline watches in real time, spots faces, horizons, symmetry or objects, and tells you how to tilt or pan until it locks green."
        )
        FeatureExplainCard(
            icon = SightlineIcons.Crosshair,
            badge = "SCAN",
            accent = SightlineColors.FilmAmber,
            title = "AI hunts the best shots for you",
            body = "Not sure what to shoot in a busy scene? Tap Scan once — AI checks the whole frame, suggests up to 3 hidden compositions with zoom advice and scores, and guides you in."
        )
        FeatureExplainCard(
            icon = SightlineIcons.CropBox,
            badge = "BOX",
            accent = SightlineColors.LockGreen,
            title = "You draw the exact frame",
            body = "Already see the crop you want? Tap Box, draw a rectangle around anything, and Sightline locks onto it and guides you until it fills your shot."
        )
    }
}

@Composable
private fun IntroSlidePoseAndOverlay() {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "TWO WAYS TO SHOOT",
                style = SightlineTypography.monoMeta(10.5.sp, SightlineColors.FilmAmber, FontWeight.Bold)
            )
            Text(
                text = "Pose Coach & Stock Camera Overlay",
                style = SightlineTypography.displaySerif(26.sp)
            )
            Text(
                text = "Use the built-in Pro Cam, or float Sightline right over your phone's own camera app.",
                fontSize = 13.5.sp,
                color = SightlineColors.WarmStone
            )
        }

        FeatureExplainCard(
            icon = SightlineIcons.PersonPose,
            badge = "POSE",
            accent = SightlineColors.FilmAmber,
            title = "Guided portraits made easy",
            body = "Choose from 22 silhouettes suggested for your scene. Limbs light up green as your subject matches the pose."
        )
        FeatureExplainCard(
            icon = SightlineIcons.GridRule,
            badge = "OVERLAY",
            accent = SightlineColors.Ivory,
            title = "Keep your stock camera's HDR & lenses",
            body = "Open the Overlay tab to float a tiny translucent pill over Samsung, Xiaomi, Pixel or GCam — you get your phone's full camera quality plus Sightline's live guides."
        )
    }
}

@Composable
private fun IntroSlideCritiqueAndDarkroom() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Preview of the Darkroom Post-Shot Critique strip
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = SightlineColors.SurfaceLow,
            border = BorderStroke(1.dp, SightlineColors.Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(SightlineColors.LockGreen.copy(alpha = 0.16f))
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "89/100",
                                style = SightlineTypography.monoMeta(12.sp, SightlineColors.LockGreen, FontWeight.Bold)
                            )
                        }
                        Text(
                            text = "STRONG · +24 VS SCAN",
                            style = SightlineTypography.monoMeta(10.sp, SightlineColors.Ivory, FontWeight.SemiBold)
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(SightlineColors.FilmAmber)
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = SightlineIcons.Sparkles,
                            contentDescription = null,
                            tint = SightlineColors.Obsidian,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = "Auto-Fix",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SightlineColors.Obsidian
                        )
                    }
                }

                MiniScoreBar("Composition", 92, SightlineColors.LockGreen)
                MiniScoreBar("Aesthetics", 88, SightlineColors.LockGreen)
                MiniScoreBar("Light & Color", 84, SightlineColors.LockGreen)
                MiniScoreBar("Technical", 86, SightlineColors.LockGreen)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "DARKROOM & CRITIQUE",
                style = SightlineTypography.monoMeta(10.5.sp, SightlineColors.FilmAmber, FontWeight.Bold)
            )
            Text(
                text = "Instant offline critique & film looks",
                style = SightlineTypography.displaySerif(26.sp)
            )
            Text(
                text = "Every shot opens in the Darkroom with a calibrated 0–100 score, plain-English notes on what worked or what to fix, 1-tap Auto-Fix, and 16 film stocks.",
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = SightlineColors.WarmStone
            )
        }
    }
}

@Composable
private fun FeatureExplainCard(
    icon: ImageVector,
    badge: String,
    accent: Color,
    title: String,
    body: String
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SightlineColors.SurfaceLow,
        border = BorderStroke(1.dp, SightlineColors.Hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SightlineColors.SurfaceMid)
                    .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(19.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(
                        text = badge,
                        style = SightlineTypography.monoMeta(9.5.sp, accent, FontWeight.Bold),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(accent.copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                    Text(
                        text = title,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SightlineColors.Ivory
                    )
                }
                Text(
                    text = body,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = SightlineColors.WarmStone
                )
            }
        }
    }
}

@Composable
private fun MiniScoreBar(label: String, value: Int, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, fontSize = 11.5.sp, color = SightlineColors.Ivory)
            Text("$value", style = SightlineTypography.monoMeta(11.sp, color, FontWeight.Bold))
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(SightlineColors.SurfaceHigh)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(value / 100f)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        }
    }
}
