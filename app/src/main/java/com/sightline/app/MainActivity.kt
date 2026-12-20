package com.sightline.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sightline.app.camera.ProCameraScreen
import com.sightline.app.crash.CrashReportScreen
import com.sightline.app.crash.CrashReporter
import com.sightline.app.data.OverlayPreferences
import com.sightline.app.data.OverlayStateHolder
import com.sightline.app.lab.FilmLookPreset
import com.sightline.app.lab.PhotoRecipe
import com.sightline.app.lab.RecipeStore
import com.sightline.app.lab.ui.LabEditorScreen
import com.sightline.app.lab.ui.LabGalleryScreen
import com.sightline.app.ui.components.FloatingNavDock
import com.sightline.app.ui.components.NavDockItem
import com.sightline.app.ui.icons.SightlineIcons
import com.sightline.app.ui.screens.CoachHomeScreen
import com.sightline.app.ui.screens.OnboardingScreen
import com.sightline.app.ui.theme.SightlineColors
import com.sightline.app.ui.theme.SightlineTheme
import kotlinx.coroutines.flow.MutableStateFlow

private enum class HomeTab(val label: String) {
    COACH("Overlay"),
    LAB("Darkroom"),
    PRO_CAM("Pro Cam")
}

class MainActivity : ComponentActivity() {
    private val incomingImageUri = MutableStateFlow<Uri?>(null)
    private val openLabRequested = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // If the previous run crashed, show the report before touching camera/ML code
        // (which may be what crashed) so the user can copy and send it.
        val crashReport = CrashReporter.pendingReport(this)
        if (crashReport != null) {
            setContent {
                CrashReportScreen(
                    report = crashReport,
                    onContinue = {
                        CrashReporter.clear(this)
                        recreate()
                    }
                )
            }
            return
        }

        requestHighRefreshRate()
        OverlayStateHolder.init(this)
        handleIncomingIntent(intent)

        setContent {
            SightlineTheme {
                SightlineRoot(
                    incomingImageFlow = incomingImageUri,
                    openLabFlow = openLabRequested,
                    onConsumeIncomingImage = { incomingImageUri.value = null },
                    onConsumeOpenLab = { openLabRequested.value = false }
                )
            }
        }
    }

    private fun requestHighRefreshRate() {
        runCatching {
            val activeDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay
            } ?: return
            val currentMode = activeDisplay.mode
            val bestMode = activeDisplay.supportedModes
                .filter {
                    it.physicalWidth == currentMode.physicalWidth &&
                        it.physicalHeight == currentMode.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
                ?: return
            window.attributes = window.attributes.apply {
                preferredDisplayModeId = bestMode.modeId
                preferredRefreshRate = bestMode.refreshRate
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            ACTION_OPEN_LAB -> openLabRequested.value = true
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("image/") == true) {
                    val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }
                    if (uri != null) {
                        incomingImageUri.value = uri
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_OPEN_LAB = "com.sightline.app.ACTION_OPEN_LAB"
    }
}

@Composable
private fun SightlineRoot(
    incomingImageFlow: MutableStateFlow<Uri?>,
    openLabFlow: MutableStateFlow<Boolean>,
    onConsumeIncomingImage: () -> Unit,
    onConsumeOpenLab: () -> Unit
) {
    val context = LocalContext.current
    val state by OverlayStateHolder.state.collectAsState()
    val incomingUri by incomingImageFlow.collectAsState()
    val openLab by openLabFlow.collectAsState()

    val prefs = remember(context) { OverlayPreferences(context) }
    val recipeStore = remember(context) { RecipeStore(context) }
    var recipes by remember { mutableStateOf(recipeStore.listRecipes()) }
    var activeTab by rememberSaveable { mutableStateOf(HomeTab.PRO_CAM) }
    var editingRecipe by remember { mutableStateOf<PhotoRecipe?>(null) }
    var showOnboarding by rememberSaveable { mutableStateOf(!prefs.hasSeenOnboarding()) }

    LaunchedEffect(incomingUri) {
        val uri = incomingUri ?: return@LaunchedEffect
        showOnboarding = false
        val newRecipe = PhotoRecipe(
            id = "rec_${System.currentTimeMillis()}",
            sourceUri = uri.toString(),
            createdAtMs = System.currentTimeMillis(),
            look = FilmLookPreset.NONE,
            beforeFramePath = state.beforeScanPath
        )
        editingRecipe = newRecipe
        activeTab = HomeTab.LAB
        onConsumeIncomingImage()
    }

    LaunchedEffect(openLab) {
        if (openLab) {
            activeTab = HomeTab.LAB
            onConsumeOpenLab()
        }
    }

    if (showOnboarding) {
        OnboardingScreen(
            onFinished = {
                prefs.setHasSeenOnboarding(true)
                showOnboarding = false
            }
        )
        return
    }

    val openEditor = editingRecipe
    if (openEditor != null) {
        key(openEditor.id) {
            LabEditorScreen(
                initialRecipe = openEditor,
                onClose = { editingRecipe = null },
                onSavedRecipe = {
                    recipes = recipeStore.listRecipes()
                }
            )
        }
        return
    }

    if (activeTab == HomeTab.PRO_CAM) {
        ProCameraScreen(
            onOpenDarkroom = { activeTab = HomeTab.LAB },
            onOpenOverlayHub = { activeTab = HomeTab.COACH },
            onCapturedPhoto = { uri, look, rawDngPath ->
                editingRecipe = PhotoRecipe(
                    id = "rec_${System.currentTimeMillis()}",
                    sourceUri = uri.toString(),
                    createdAtMs = System.currentTimeMillis(),
                    look = look,
                    beforeFramePath = state.beforeScanPath,
                    beforeFrameBox = state.beforeScanBox,
                    rawDngPath = rawDngPath
                )
                activeTab = HomeTab.LAB
            }
        )
        return
    }

    BackHandler {
        activeTab = HomeTab.PRO_CAM
    }

    val dockItems = remember {
        listOf(
            NavDockItem("Overlay", SightlineIcons.Viewfinder),
            NavDockItem("Darkroom", SightlineIcons.FilmStrip),
            NavDockItem("Pro Cam", SightlineIcons.CameraAperture)
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SightlineColors.Obsidian)
            .statusBarsPadding()
    ) {
        when (activeTab) {
            HomeTab.COACH -> CoachHomeScreen(onOpenGuide = { showOnboarding = true })
            HomeTab.LAB -> LabGalleryScreen(
                recipes = recipes,
                onOpenRecipe = { editingRecipe = it },
                onPickNewPhoto = { uri ->
                    editingRecipe = PhotoRecipe(
                        id = "rec_${System.currentTimeMillis()}",
                        sourceUri = uri.toString(),
                        createdAtMs = System.currentTimeMillis(),
                        look = FilmLookPreset.NONE,
                        beforeFramePath = state.beforeScanPath
                    )
                },
                onDeleteRecipe = { id ->
                    val existing = recipeStore.load(id)
                    existing?.rawDngPath?.let { p -> runCatching { java.io.File(p).delete() } }
                    recipeStore.delete(id)
                    java.io.File(context.cacheDir, "thumbs")
                        .listFiles { f -> f.name.startsWith("thumb_${id}_") }
                        ?.forEach { it.delete() }
                    recipes = recipeStore.listRecipes()
                }
            )
            HomeTab.PRO_CAM -> Unit
        }

        FloatingNavDock(
            items = dockItems,
            activeIndex = activeTab.ordinal,
            onSelect = { idx -> activeTab = HomeTab.entries[idx] },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 14.dp)
        )
    }
}
