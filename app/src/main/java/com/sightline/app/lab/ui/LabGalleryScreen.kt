package com.sightline.app.lab.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sightline.app.lab.BorderStyle
import com.sightline.app.lab.CpuLabFallback
import com.sightline.app.lab.ExifPreserver
import com.sightline.app.lab.LutGenerator
import com.sightline.app.lab.PhotoRecipe
import com.sightline.app.ui.components.pressScaleClickable
import com.sightline.app.ui.icons.SightlineIcons
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTypography
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.DateFormat
import java.util.Date

@Composable
fun LabGalleryScreen(
    recipes: List<PhotoRecipe>,
    onOpenRecipe: (PhotoRecipe) -> Unit,
    onPickNewPhoto: (Uri) -> Unit,
    onDeleteRecipe: (String) -> Unit
) {
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickNewPhoto(uri)
    }

    fun launchPicker() {
        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
            .padding(top = 16.dp)
    ) {
        // Editorial Darkroom header + Import CTA
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "Darkroom",
                    style = SightlineTypography.displaySerif(30.sp)
                )
                Text(
                    text = "%02d DEVELOPED FRAMES".format(recipes.size),
                    style = SightlineTypography.monoMeta(10.5.sp, SightlineColors.WarmStone)
                )
            }

            Row(
                modifier = Modifier
                    .height(44.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(SightlineColors.Ivory)
                    .pressScaleClickable { launchPicker() }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = SightlineIcons.PlusImport,
                    contentDescription = "Import Photo",
                    tint = SightlineColors.Obsidian,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Import",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = SightlineColors.Obsidian
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (recipes.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(bottom = 96.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = SightlineColors.SurfaceLow,
                    border = BorderStroke(1.dp, SightlineColors.Hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(SightlineColors.SurfaceHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = SightlineIcons.FilmRoll,
                                contentDescription = null,
                                tint = SightlineColors.FilmAmber,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Text(
                            text = "Your darkroom contact sheet is empty",
                            style = SightlineTypography.sectionSerif(19.sp)
                        )
                        Text(
                            text = "Import a photo or share directly from your camera or gallery to develop non-destructively offline.",
                            fontSize = 13.sp,
                            color = SightlineColors.WarmStone,
                            lineHeight = 18.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .height(46.dp)
                                .clip(RoundedCornerShape(23.dp))
                                .background(SightlineColors.FilmAmber)
                                .pressScaleClickable { launchPicker() }
                                .padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = SightlineIcons.PlusImport,
                                contentDescription = null,
                                tint = SightlineColors.Obsidian,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Import Photo",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = SightlineColors.Obsidian
                            )
                        }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 104.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(recipes, key = { it.id }) { recipe ->
                    ContactSheetTile(
                        recipe = recipe,
                        onOpen = { onOpenRecipe(recipe) },
                        onDelete = { onDeleteRecipe(recipe.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ContactSheetTile(
    recipe: PhotoRecipe,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val stateHash = remember(recipe) {
        (recipe.sourceUri.hashCode() * 31 + recipe.look.id.hashCode() * 17 +
            (recipe.customLutPath?.hashCode() ?: 0) * 13 + recipe.adjustments.hashCode()).toUInt().toString(16)
    }
    var thumb by remember(recipe.id, stateHash) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(recipe.id, stateHash) {
        thumb = withContext(Dispatchers.IO) {
            runCatching {
                val thumbsDir = File(context.cacheDir, "thumbs").apply { mkdirs() }
                val cacheFile = File(thumbsDir, "thumb_${recipe.id}_$stateHash.jpg")
                if (cacheFile.exists()) {
                    BitmapFactory.decodeFile(cacheFile.absolutePath)?.let { cached ->
                        return@runCatching cached.asImageBitmap()
                    }
                }
                val uri = Uri.parse(recipe.sourceUri)
                val decoded = ExifPreserver.decodeUprightBitmap(context, uri, maxEdge = 340)
                    ?: return@runCatching null
                val customFile = recipe.customLutPath?.let { File(it) }
                val lut = if (customFile != null && customFile.exists()) {
                    runCatching { customFile.inputStream().use { LutGenerator.parseCube(it) } }
                        .getOrElse { LutGenerator.getOrGeneratePresetLut(recipe.look, context.cacheDir) }
                } else {
                    LutGenerator.getOrGeneratePresetLut(recipe.look, context.cacheDir)
                }
                val graded: Bitmap = CpuLabFallback.render(decoded, recipe, lut)
                if (graded !== decoded) decoded.recycle()
                runCatching {
                    thumbsDir.listFiles { f -> f.name.startsWith("thumb_${recipe.id}_") && f.name != cacheFile.name }
                        ?.forEach { it.delete() }
                    FileOutputStream(cacheFile).use { out ->
                        graded.compress(Bitmap.CompressFormat.JPEG, 85, out)
                    }
                }
                graded.asImageBitmap()
            }.getOrNull()
        }
    }

    val dateStr = remember(recipe.createdAtMs) {
        DateFormat.getDateInstance(DateFormat.SHORT).format(Date(recipe.createdAtMs))
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(3f / 4f)
            .clip(RoundedCornerShape(16.dp))
            .background(SightlineColors.SurfaceLow)
            .border(1.dp, SightlineColors.ImageOutline, RoundedCornerShape(16.dp))
            .pressScaleClickable(onClick = onOpen)
    ) {
        val img = thumb
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = recipe.look.label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = SightlineIcons.FilmStrip,
                    contentDescription = null,
                    tint = SightlineColors.MutedAsh,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        // Bottom vertical scrim for crisp contrast on labels
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.25f),
                        0.35f to Color.Transparent,
                        0.62f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.85f)
                    )
                )
        )

        // Stock code badge top-left
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xC8090908))
                .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(8.dp))
                .padding(horizontal = 7.dp, vertical = 3.dp)
        ) {
            Text(
                text = if (recipe.customLutPath != null) "LUT" else recipe.look.stockCode,
                style = SightlineTypography.monoMeta(10.sp, SightlineColors.FilmAmber, FontWeight.Bold)
            )
        }

        // Remove icon button top-right (44dp touch area)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(40.dp)
                .clip(CircleShape)
                .pressScaleClickable(onClick = onDelete),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(0xB8090908)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = SightlineIcons.TrashBin,
                    contentDescription = "Delete edit",
                    tint = SightlineColors.Ivory.copy(alpha = 0.85f),
                    modifier = Modifier.size(13.dp)
                )
            }
        }

        // Look + border + date footer
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = recipe.look.label,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = SightlineColors.Ivory,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (recipe.border == BorderStyle.NONE) "No border" else recipe.border.label,
                    fontSize = 11.sp,
                    color = SightlineColors.WarmStone,
                    maxLines = 1
                )
                Text(
                    text = dateStr,
                    style = SightlineTypography.monoMeta(10.sp, SightlineColors.WarmStone)
                )
            }
        }
    }
}
