package com.sightline.app.lab.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.opengl.GLSurfaceView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.sightline.app.data.OverlayStateHolder
import com.sightline.app.lab.BorderRenderer
import com.sightline.app.lab.BorderStyle
import com.sightline.app.lab.CpuLabFallback
import com.sightline.app.lab.CubeLut
import com.sightline.app.lab.ExifPreserver
import com.sightline.app.lab.ExifSummary
import com.sightline.app.lab.FilmLookPreset
import com.sightline.app.lab.GlLabRenderer
import com.sightline.app.lab.HslBand
import com.sightline.app.lab.HslBandAdjust
import com.sightline.app.lab.LutGenerator
import com.sightline.app.lab.PhotoRecipe
import com.sightline.app.lab.RecipeStore
import com.sightline.app.lab.SeeTakeCardRenderer
import com.sightline.app.ui.components.PrecisionDialSlider
import com.sightline.app.ui.components.TactileIconButton
import com.sightline.app.ui.components.pressScaleClickable
import com.sightline.app.ui.icons.SightlineIcons
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTypography
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

private enum class LabTab(val label: String, val icon: ImageVector) {
    LOOKS("Looks", SightlineIcons.FilmRoll),
    ADJUST("Adjust", SightlineIcons.Sliders),
    CURVES("Curves", SightlineIcons.CurveSpline),
    FX("FX", SightlineIcons.Sparkles),
    BORDERS("Borders", SightlineIcons.PhotoFrame)
}

@Composable
fun LabEditorScreen(
    initialRecipe: PhotoRecipe,
    onClose: () -> Unit,
    onSavedRecipe: (PhotoRecipe) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recipeStore = remember(context) { RecipeStore(context) }

    var recipe by remember(initialRecipe.id) { mutableStateOf(initialRecipe) }
    val undoStack = remember(initialRecipe.id) { mutableStateListOf<PhotoRecipe>() }
    val redoStack = remember(initialRecipe.id) { mutableStateListOf<PhotoRecipe>() }

    var activeTab by remember { mutableStateOf(LabTab.LOOKS) }
    var compareOriginal by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }
    var selectedHslBand by remember { mutableStateOf(0) }

    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var lookSwatches by remember { mutableStateOf<Map<FilmLookPreset, ImageBitmap>>(emptyMap()) }
    var exifSummary by remember { mutableStateOf(ExifSummary()) }
    var activeLut by remember { mutableStateOf(LutGenerator.generateIdentity()) }

    val renderer = remember(context) { GlLabRenderer(context) }
    var glViewRef by remember { mutableStateOf<GLSurfaceView?>(null) }

    fun saveAndClose() {
        recipeStore.save(recipe)
        onSavedRecipe(recipe)
        onClose()
    }

    BackHandler { saveAndClose() }

    fun pushEdit(next: PhotoRecipe) {
        if (next == recipe) return
        undoStack.add(recipe)
        if (undoStack.size > 32) undoStack.removeAt(0)
        redoStack.clear()
        recipe = next
    }

    val cubePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val savedPath = withContext(Dispatchers.IO) {
                runCatching {
                    val outDir = File(context.filesDir, "custom_luts").apply { mkdirs() }
                    val outFile = File(outDir, "lut_${System.currentTimeMillis()}.cube")
                    context.contentResolver.openInputStream(uri)?.use { inp ->
                        FileOutputStream(outFile).use { out -> inp.copyTo(out) }
                    }
                    outFile.absolutePath
                }.getOrNull()
            }
            if (savedPath != null) {
                pushEdit(recipe.copy(customLutPath = savedPath))
            }
        }
    }

    LaunchedEffect(initialRecipe.sourceUri) {
        withContext(Dispatchers.IO) {
            val uri = Uri.parse(initialRecipe.sourceUri)
            val exif = ExifPreserver.readSummary(context, uri)
            val bmp = ExifPreserver.decodeUprightBitmap(context, uri, maxEdge = 1440)
            withContext(Dispatchers.Main) {
                exifSummary = exif
                previewBitmap = bmp
                if (bmp != null) {
                    renderer.setBitmap(bmp)
                    glViewRef?.requestRender()
                }
            }
            if (bmp != null) {
                val aspect = bmp.height.toFloat() / bmp.width.coerceAtLeast(1)
                val swW = 112
                val swH = (swW * aspect).roundToInt().coerceIn(72, 168)
                val baseThumb = Bitmap.createScaledBitmap(bmp, swW, swH, true)
                val generated = mutableMapOf<FilmLookPreset, ImageBitmap>()
                for (preset in FilmLookPreset.entries) {
                    val lut = LutGenerator.getOrGeneratePresetLut(preset, context.cacheDir)
                    val rendered = CpuLabFallback.renderThumbnail(baseThumb, preset, lut)
                    val copy = rendered.copy(Bitmap.Config.ARGB_8888, false)
                    if (rendered !== baseThumb) rendered.recycle()
                    generated[preset] = copy.asImageBitmap()
                }
                baseThumb.recycle()
                withContext(Dispatchers.Main) {
                    lookSwatches = generated
                }
            }
        }
    }

    LaunchedEffect(recipe.look, recipe.customLutPath) {
        val loaded: CubeLut = withContext(Dispatchers.IO) {
            val custom = recipe.customLutPath?.let { File(it) }
            if (custom != null && custom.exists()) {
                runCatching { custom.inputStream().use { LutGenerator.parseCube(it) } }
                    .getOrElse { LutGenerator.getOrGeneratePresetLut(recipe.look, context.cacheDir) }
            } else {
                LutGenerator.getOrGeneratePresetLut(recipe.look, context.cacheDir)
            }
        }
        activeLut = loaded
        renderer.updateState(recipe, loaded, compareOriginal)
        glViewRef?.requestRender()
    }

    LaunchedEffect(recipe, compareOriginal) {
        renderer.updateState(recipe, activeLut, compareOriginal)
        glViewRef?.requestRender()
    }

    DisposableEffect(Unit) {
        onDispose {
            previewBitmap?.recycle()
        }
    }

    fun exportPhoto(asSeeTakeCard: Boolean = false) {
        if (isExporting) return
        isExporting = true
        scope.launch {
            val resultUri = withContext(Dispatchers.IO) {
                val uri = Uri.parse(recipe.sourceUri)
                val fullSrc = ExifPreserver.decodeUprightBitmap(context, uri, maxEdge = 4096)
                    ?: return@withContext null
                val developed = GlLabRenderer.renderOffscreen(context, fullSrc, recipe, activeLut)
                val finalBmp = if (asSeeTakeCard) {
                    val beforePath = recipe.beforeFramePath ?: OverlayStateHolder.state.value.beforeScanPath
                    val beforeBmp = beforePath?.let { android.graphics.BitmapFactory.decodeFile(it) } ?: fullSrc
                    val card = SeeTakeCardRenderer.renderCard(
                        beforeWide = beforeBmp,
                        afterShot = developed,
                        targetBox = OverlayStateHolder.state.value.activeManualFrame?.box
                            ?: OverlayStateHolder.state.value.coaching.trackedBox
                    )
                    if (beforeBmp !== fullSrc) beforeBmp.recycle()
                    card
                } else {
                    BorderRenderer.render(developed, recipe.border, exifSummary, recipe.seed)
                }
                val savedUri = ExifPreserver.saveJpegToGalleryWithExif(
                    context = context,
                    bitmap = finalBmp,
                    summary = exifSummary,
                    displayName = if (asSeeTakeCard) "Sightline_SeeTake_${System.currentTimeMillis()}.jpg"
                    else "Sightline_${recipe.look.id}_${System.currentTimeMillis()}.jpg"
                )
                recipeStore.save(recipe)
                if (finalBmp !== developed) finalBmp.recycle()
                if (developed !== fullSrc) developed.recycle()
                fullSrc.recycle()
                savedUri
            }
            isExporting = false
            onSavedRecipe(recipe)
            Toast.makeText(
                context,
                if (resultUri != null) "Saved to Pictures/Sightline" else "Export failed",
                Toast.LENGTH_SHORT
            ).show()
            if (resultUri != null && asSeeTakeCard) {
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, resultUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(share, "Share See vs. Take"))
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SightlineColors.Obsidian)
            .safeDrawingPadding()
    ) {
        // Slim Top Toolbar with vector icons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TactileIconButton(
                icon = SightlineIcons.ArrowBack,
                contentDescription = "Save & Close",
                onClick = ::saveAndClose
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TactileIconButton(
                    icon = SightlineIcons.Undo,
                    contentDescription = "Undo",
                    enabled = undoStack.isNotEmpty(),
                    onClick = {
                        redoStack.add(recipe)
                        recipe = undoStack.removeAt(undoStack.lastIndex)
                    }
                )
                TactileIconButton(
                    icon = SightlineIcons.Redo,
                    contentDescription = "Redo",
                    enabled = redoStack.isNotEmpty(),
                    onClick = {
                        undoStack.add(recipe)
                        recipe = redoStack.removeAt(redoStack.lastIndex)
                    }
                )
                Row(
                    modifier = Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(SightlineColors.SurfaceMid)
                        .border(1.dp, SightlineColors.Hairline, RoundedCornerShape(22.dp))
                        .pressScaleClickable(enabled = !isExporting) { exportPhoto(asSeeTakeCard = true) }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = SightlineIcons.CompareSplit,
                        contentDescription = "See vs Take",
                        tint = SightlineColors.Ivory,
                        modifier = Modifier.size(16.dp)
                    )
                    Text("See/Take", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = SightlineColors.Ivory)
                }
                Row(
                    modifier = Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(if (isExporting) SightlineColors.SurfaceHigh else SightlineColors.FilmAmber)
                        .pressScaleClickable(enabled = !isExporting) { exportPhoto(asSeeTakeCard = false) }
                        .padding(horizontal = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = SightlineIcons.DownloadSave,
                        contentDescription = "Save",
                        tint = if (isExporting) SightlineColors.WarmStone else SightlineColors.Obsidian,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (isExporting) "Saving" else "Save",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isExporting) SightlineColors.WarmStone else SightlineColors.Obsidian
                    )
                }
            }
        }

        // Live GLES 3.0 Preview with dynamic Border Frame visualization & press-hold compare
        val frameBg = when (recipe.border) {
            BorderStyle.PLAIN_WHITE, BorderStyle.SPECS -> Color(0xFFFAF8F2)
            BorderStyle.PAPER -> Color(0xFFF2EDE2)
            BorderStyle.GALLERY_MAT -> Color(0xFFF5F2EA)
            BorderStyle.INSTANT -> Color(0xFFF4F0E6)
            BorderStyle.PLAIN_BLACK -> Color(0xFF0A0A09)
            BorderStyle.FILM_STRIP -> Color(0xFF11100E)
            BorderStyle.NEGATIVE -> Color(0xFF141210)
            BorderStyle.NONE, BorderStyle.DATE_STAMP -> SightlineColors.SurfaceLow
        }
        val sidePad = when (recipe.border) {
            BorderStyle.NONE, BorderStyle.DATE_STAMP -> 0.dp
            BorderStyle.GALLERY_MAT -> 22.dp
            BorderStyle.FILM_STRIP -> 18.dp
            else -> 12.dp
        }
        val topPad = when (recipe.border) {
            BorderStyle.NONE, BorderStyle.DATE_STAMP -> 0.dp
            BorderStyle.GALLERY_MAT -> 22.dp
            BorderStyle.NEGATIVE -> 16.dp
            else -> 12.dp
        }
        val botPad = when (recipe.border) {
            BorderStyle.NONE, BorderStyle.DATE_STAMP -> 0.dp
            BorderStyle.GALLERY_MAT -> 22.dp
            BorderStyle.SPECS, BorderStyle.INSTANT, BorderStyle.NEGATIVE -> 6.dp
            else -> 12.dp
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(frameBg)
                .border(1.dp, SightlineColors.ImageOutline, RoundedCornerShape(16.dp))
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            compareOriginal = true
                            tryAwaitRelease()
                            compareOriginal = false
                        }
                    )
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = sidePad, end = sidePad, top = topPad, bottom = botPad)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            GLSurfaceView(ctx).apply {
                                setEGLContextClientVersion(3)
                                setRenderer(renderer)
                                renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                                glViewRef = this
                            }
                        }
                    )

                    if (recipe.border == BorderStyle.DATE_STAMP && !compareOriginal) {
                        Text(
                            text = exifSummary.formatRetroDate(),
                            style = SightlineTypography.monoMeta(13.sp, Color(0xFFFF7A1A), FontWeight.Bold),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(12.dp)
                                .background(Color(0x66090908), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                // Live Border footers below the GLSurfaceView so SurfaceView never overlaps them
                if (!compareOriginal) {
                    when (recipe.border) {
                        BorderStyle.SPECS -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = exifSummary.formatCameraLine().uppercase(),
                                    fontFamily = FontFamily.Serif,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    color = Color(0xFF181715),
                                    letterSpacing = 0.8.sp
                                )
                                Text(
                                    text = exifSummary.formatSpecsLine(),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 9.5.sp,
                                    color = Color(0xFF6B675E)
                                )
                            }
                        }
                        BorderStyle.INSTANT -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(34.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = exifSummary.formatRetroDate(),
                                    fontFamily = FontFamily.Serif,
                                    fontStyle = FontStyle.Italic,
                                    fontSize = 13.sp,
                                    color = Color(0xFF2A2824)
                                )
                            }
                        }
                        BorderStyle.NEGATIVE -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 5.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "SIGHTLINE 400",
                                    style = SightlineTypography.monoMeta(9.sp, SightlineColors.FilmAmber)
                                )
                                Text(
                                    text = "-> ${(recipe.seed % 36) + 1}A",
                                    style = SightlineTypography.monoMeta(9.sp, SightlineColors.FilmAmber)
                                )
                            }
                        }
                        else -> Unit
                    }
                }
            }

            if (compareOriginal) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xD8090908))
                        .border(1.dp, SightlineColors.FilmAmber.copy(alpha = 0.6f), RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "ORIGINAL",
                        style = SightlineTypography.monoMeta(10.5.sp, SightlineColors.FilmAmber, FontWeight.Bold)
                    )
                }
            }
        }

        // Tactile Icon + Label Darkroom Tool Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            LabTab.entries.forEach { tab ->
                val selected = tab == activeTab
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) SightlineColors.SurfaceMid else Color.Transparent)
                        .border(
                            1.dp,
                            if (selected) SightlineColors.FilmAmber.copy(alpha = 0.45f) else Color.Transparent,
                            RoundedCornerShape(14.dp)
                        )
                        .pressScaleClickable { activeTab = tab }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = if (selected) SightlineColors.FilmAmber else SightlineColors.WarmStone,
                        modifier = Modifier.size(17.dp)
                    )
                    Text(
                        text = tab.label,
                        fontSize = 10.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) SightlineColors.Ivory else SightlineColors.WarmStone
                    )
                }
            }
        }

        // Bottom Controls Tray
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            when (activeTab) {
                LabTab.LOOKS -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilmLookPreset.entries.forEach { preset ->
                                val selected = recipe.look == preset && recipe.customLutPath == null
                                LookThumbnailCard(
                                    preset = preset,
                                    swatch = lookSwatches[preset],
                                    selected = selected,
                                    onClick = { pushEdit(recipe.copy(look = preset, customLutPath = null)) }
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .width(74.dp)
                                    .height(106.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (recipe.customLutPath != null) SightlineColors.SurfaceHigh else SightlineColors.SurfaceLow)
                                    .border(
                                        1.dp,
                                        if (recipe.customLutPath != null) SightlineColors.FilmAmber else SightlineColors.Hairline,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .pressScaleClickable { cubePicker.launch(arrayOf("*/*")) }
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = SightlineIcons.PlusImport,
                                    contentDescription = "Import .cube LUT",
                                    tint = SightlineColors.FilmAmber,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = ".CUBE",
                                    style = SightlineTypography.monoMeta(10.sp, SightlineColors.Ivory, FontWeight.Bold)
                                )
                                Text(
                                    text = "Import",
                                    fontSize = 10.sp,
                                    color = SightlineColors.WarmStone
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        PrecisionDialSlider(
                            label = "Look Strength",
                            value = recipe.adjustments.lookIntensity,
                            range = 0f..1f,
                            defaultValue = 1f,
                            formatValue = { "${(it * 100).roundToInt()}%" },
                            onValueChange = { v -> pushEdit(recipe.copy(adjustments = recipe.adjustments.copy(lookIntensity = v))) }
                        )
                    }
                }
                LabTab.ADJUST -> {
                    val adj = recipe.adjustments
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        PrecisionDialSlider("Exposure", adj.exposure, -2f..2f, defaultValue = 0f) {
                            pushEdit(recipe.copy(adjustments = adj.copy(exposure = it)))
                        }
                        PrecisionDialSlider("Contrast", adj.contrast, -1f..1f, defaultValue = 0f) {
                            pushEdit(recipe.copy(adjustments = adj.copy(contrast = it)))
                        }
                        PrecisionDialSlider("Highlights", adj.highlights, -1f..1f, defaultValue = 0f) {
                            pushEdit(recipe.copy(adjustments = adj.copy(highlights = it)))
                        }
                        PrecisionDialSlider("Shadows", adj.shadows, -1f..1f, defaultValue = 0f) {
                            pushEdit(recipe.copy(adjustments = adj.copy(shadows = it)))
                        }
                        PrecisionDialSlider("Whites", adj.whites, -1f..1f, defaultValue = 0f) {
                            pushEdit(recipe.copy(adjustments = adj.copy(whites = it)))
                        }
                        PrecisionDialSlider("Blacks", adj.blacks, -1f..1f, defaultValue = 0f) {
                            pushEdit(recipe.copy(adjustments = adj.copy(blacks = it)))
                        }
                        PrecisionDialSlider("Temp", adj.temperature, -1f..1f, defaultValue = 0f) {
                            pushEdit(recipe.copy(adjustments = adj.copy(temperature = it)))
                        }
                        PrecisionDialSlider("Tint", adj.tint, -1f..1f, defaultValue = 0f) {
                            pushEdit(recipe.copy(adjustments = adj.copy(tint = it)))
                        }
                        PrecisionDialSlider("Vibrance", adj.vibrance, -1f..1f, defaultValue = 0f) {
                            pushEdit(recipe.copy(adjustments = adj.copy(vibrance = it)))
                        }
                        PrecisionDialSlider("Saturation", adj.saturation, -1f..1f, defaultValue = 0f) {
                            pushEdit(recipe.copy(adjustments = adj.copy(saturation = it)))
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        Text("HSL COLOR MIXER", style = SightlineTypography.labelCaps(10.sp))
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            HslBand.entries.forEachIndexed { idx, band ->
                                val sel = idx == selectedHslBand
                                val dotColor = hslChipColor(band)
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (sel) SightlineColors.SurfaceHigh else SightlineColors.SurfaceLow)
                                        .border(
                                            1.dp,
                                            if (sel) dotColor else SightlineColors.Hairline,
                                            RoundedCornerShape(50)
                                        )
                                        .pressScaleClickable { selectedHslBand = idx }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                    Text(
                                        text = band.label,
                                        fontSize = 11.sp,
                                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (sel) SightlineColors.Ivory else SightlineColors.WarmStone
                                    )
                                }
                            }
                        }
                        val bandAdj = adj.hsl.getOrElse(selectedHslBand) { HslBandAdjust() }
                        fun updateBand(nextBand: HslBandAdjust) {
                            val list = adj.hsl.toMutableList().apply { set(selectedHslBand, nextBand) }
                            pushEdit(recipe.copy(adjustments = adj.copy(hsl = list)))
                        }
                        PrecisionDialSlider("Hue", bandAdj.hueShift, -1f..1f) { updateBand(bandAdj.copy(hueShift = it)) }
                        PrecisionDialSlider("Sat", bandAdj.satDelta, -1f..1f) { updateBand(bandAdj.copy(satDelta = it)) }
                        PrecisionDialSlider("Lum", bandAdj.lumDelta, -1f..1f) { updateBand(bandAdj.copy(lumDelta = it)) }
                    }
                }
                LabTab.CURVES -> {
                    ToneCurveEditor(
                        curves = recipe.adjustments.curves,
                        onCurvesChanged = { nextCurves ->
                            pushEdit(recipe.copy(adjustments = recipe.adjustments.copy(curves = nextCurves)))
                        }
                    )
                }
                LabTab.FX -> {
                    val adj = recipe.adjustments
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        PrecisionDialSlider("Film Grain", adj.grain, 0f..1f, formatValue = { "${(it * 100).roundToInt()}%" }) {
                            pushEdit(recipe.copy(adjustments = adj.copy(grain = it)))
                        }
                        PrecisionDialSlider("Grain Size", adj.grainSize, 0f..1f, defaultValue = 0.5f, formatValue = { "${(it * 100).roundToInt()}%" }) {
                            pushEdit(recipe.copy(adjustments = adj.copy(grainSize = it)))
                        }
                        PrecisionDialSlider("Halation", adj.halation, 0f..1f, formatValue = { "${(it * 100).roundToInt()}%" }) {
                            pushEdit(recipe.copy(adjustments = adj.copy(halation = it)))
                        }
                        PrecisionDialSlider("Bloom", adj.bloom, 0f..1f, formatValue = { "${(it * 100).roundToInt()}%" }) {
                            pushEdit(recipe.copy(adjustments = adj.copy(bloom = it)))
                        }
                        PrecisionDialSlider("Light Leak", adj.lightLeak, 0f..1f, formatValue = { "${(it * 100).roundToInt()}%" }) {
                            pushEdit(recipe.copy(adjustments = adj.copy(lightLeak = it)))
                        }
                        PrecisionDialSlider("Dust & Scratches", adj.dustScratches, 0f..1f, formatValue = { "${(it * 100).roundToInt()}%" }) {
                            pushEdit(recipe.copy(adjustments = adj.copy(dustScratches = it)))
                        }
                        PrecisionDialSlider("Motion Blur", adj.motionBlur, 0f..1f, formatValue = { "${(it * 100).roundToInt()}%" }) {
                            pushEdit(recipe.copy(adjustments = adj.copy(motionBlur = it)))
                        }
                        PrecisionDialSlider("Aberration", adj.aberration, 0f..1f, formatValue = { "${(it * 100).roundToInt()}%" }) {
                            pushEdit(recipe.copy(adjustments = adj.copy(aberration = it)))
                        }
                        PrecisionDialSlider("Vignette", adj.vignette, 0f..1f, formatValue = { "${(it * 100).roundToInt()}%" }) {
                            pushEdit(recipe.copy(adjustments = adj.copy(vignette = it)))
                        }
                    }
                }
                LabTab.BORDERS -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BorderStyle.entries.forEach { style ->
                                val selected = recipe.border == style
                                BorderMiniCard(
                                    style = style,
                                    selected = selected,
                                    onClick = { pushEdit(recipe.copy(border = style)) }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(SightlineColors.SurfaceLow)
                                .border(1.dp, SightlineColors.Hairline, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("EXIF METADATA", style = SightlineTypography.labelCaps(9.5.sp))
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${exifSummary.formatCameraLine()} · ${exifSummary.formatSpecsLine()}",
                                    style = SightlineTypography.monoMeta(11.sp, SightlineColors.Ivory)
                                )
                            }
                            Text(
                                text = exifSummary.formatRetroDate(),
                                style = SightlineTypography.monoMeta(10.5.sp, Color(0xFFFF7A1A), FontWeight.Bold)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LookThumbnailCard(
    preset: FilmLookPreset,
    swatch: ImageBitmap?,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(74.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) SightlineColors.SurfaceHigh else SightlineColors.SurfaceLow)
            .border(
                if (selected) 1.5.dp else 1.dp,
                if (selected) SightlineColors.FilmAmber else SightlineColors.Hairline,
                RoundedCornerShape(12.dp)
            )
            .pressScaleClickable(onClick = onClick)
            .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(SightlineColors.Obsidian)
                .border(1.dp, SightlineColors.ImageOutline, RoundedCornerShape(8.dp))
        ) {
            if (swatch != null) {
                Image(
                    bitmap = swatch,
                    contentDescription = preset.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                listOf(Color(preset.swatchAccent), SightlineColors.SurfaceLow)
                            )
                        )
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xC8090908))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    text = preset.stockCode,
                    style = SightlineTypography.monoMeta(
                        8.5.sp,
                        if (selected) SightlineColors.FilmAmber else SightlineColors.Ivory,
                        FontWeight.Bold
                    )
                )
            }
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = preset.label,
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) SightlineColors.FilmAmber else SightlineColors.Ivory,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun BorderMiniCard(
    style: BorderStyle,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(72.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) SightlineColors.SurfaceHigh else SightlineColors.SurfaceLow)
            .border(
                if (selected) 1.5.dp else 1.dp,
                if (selected) SightlineColors.FilmAmber else SightlineColors.Hairline,
                RoundedCornerShape(12.dp)
            )
            .pressScaleClickable(onClick = onClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Canvas(
            modifier = Modifier
                .size(46.dp, 54.dp)
                .clip(RoundedCornerShape(6.dp))
        ) {
            val w = size.width
            val h = size.height
            val bg = when (style) {
                BorderStyle.NONE, BorderStyle.DATE_STAMP -> Color(0xFF282622)
                BorderStyle.PLAIN_WHITE, BorderStyle.SPECS -> Color(0xFFFAF8F2)
                BorderStyle.PAPER -> Color(0xFFF2EDE2)
                BorderStyle.GALLERY_MAT -> Color(0xFFF5F2EA)
                BorderStyle.INSTANT -> Color(0xFFF4F0E6)
                BorderStyle.PLAIN_BLACK -> Color(0xFF0A0A09)
                BorderStyle.FILM_STRIP, BorderStyle.NEGATIVE -> Color(0xFF141210)
            }
            drawRect(bg)
            val insetL = when (style) {
                BorderStyle.NONE, BorderStyle.DATE_STAMP -> 2.dp.toPx()
                BorderStyle.GALLERY_MAT -> 10.dp.toPx()
                BorderStyle.FILM_STRIP -> 8.dp.toPx()
                else -> 5.dp.toPx()
            }
            val insetT = when (style) {
                BorderStyle.NONE, BorderStyle.DATE_STAMP -> 2.dp.toPx()
                BorderStyle.GALLERY_MAT -> 10.dp.toPx()
                BorderStyle.NEGATIVE -> 9.dp.toPx()
                else -> 5.dp.toPx()
            }
            val insetB = when (style) {
                BorderStyle.SPECS -> 14.dp.toPx()
                BorderStyle.INSTANT -> 17.dp.toPx()
                BorderStyle.GALLERY_MAT -> 11.dp.toPx()
                BorderStyle.NEGATIVE -> 9.dp.toPx()
                BorderStyle.NONE, BorderStyle.DATE_STAMP -> 2.dp.toPx()
                else -> 5.dp.toPx()
            }
            val innerW = (w - insetL * 2).coerceAtLeast(8f)
            val innerH = (h - insetT - insetB).coerceAtLeast(8f)
            drawRoundRect(
                color = Color(0xFF4A463E),
                topLeft = Offset(insetL, insetT),
                size = Size(innerW, innerH),
                cornerRadius = CornerRadius(2.dp.toPx())
            )
            if (style == BorderStyle.DATE_STAMP) {
                drawRect(
                    color = Color(0xFFFF7A1A),
                    topLeft = Offset(w - 18.dp.toPx(), h - 10.dp.toPx()),
                    size = Size(12.dp.toPx(), 4.dp.toPx())
                )
            } else if (style == BorderStyle.SPECS) {
                drawLine(
                    color = Color(0xFF706B62),
                    start = Offset(w * 0.28f, h - 7.dp.toPx()),
                    end = Offset(w * 0.72f, h - 7.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx()
                )
            } else if (style == BorderStyle.FILM_STRIP) {
                for (row in 0..3) {
                    val sy = 6.dp.toPx() + row * 11.dp.toPx()
                    drawRect(Color(0xFFEAE6DC), Offset(2.dp.toPx(), sy), Size(3.dp.toPx(), 5.dp.toPx()))
                    drawRect(Color(0xFFEAE6DC), Offset(w - 5.dp.toPx(), sy), Size(3.dp.toPx(), 5.dp.toPx()))
                }
            } else if (style == BorderStyle.NEGATIVE) {
                for (col in 0..3) {
                    val sx = 6.dp.toPx() + col * 10.dp.toPx()
                    drawRect(Color(0xFFEAE6DC), Offset(sx, 2.5.dp.toPx()), Size(4.dp.toPx(), 3.dp.toPx()))
                    drawRect(Color(0xFFEAE6DC), Offset(sx, h - 5.5.dp.toPx()), Size(4.dp.toPx(), 3.dp.toPx()))
                }
            } else if (style == BorderStyle.PLAIN_BLACK) {
                drawRect(Color(0xFF3A3834), Offset.Zero, size, style = Stroke(1.dp.toPx()))
            }
        }
        Text(
            text = style.label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) SightlineColors.FilmAmber else SightlineColors.Ivory,
            maxLines = 1
        )
    }
}

private fun hslChipColor(band: HslBand): Color = when (band) {
    HslBand.RED -> Color(0xFFE05252)
    HslBand.ORANGE -> Color(0xFFE88D38)
    HslBand.YELLOW -> Color(0xFFE8C840)
    HslBand.GREEN -> Color(0xFF4ADE80)
    HslBand.AQUA -> Color(0xFF38BDF8)
    HslBand.BLUE -> Color(0xFF60A5FA)
    HslBand.PURPLE -> Color(0xFFA78BFA)
    HslBand.MAGENTA -> Color(0xFFF472B6)
}
