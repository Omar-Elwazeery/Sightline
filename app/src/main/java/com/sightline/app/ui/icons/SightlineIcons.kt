package com.sightline.app.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object SightlineIcons {

    private fun buildIcon(
        name: String,
        strokeWidth: Float = 1.6f,
        block: ImageVector.Builder.(stroke: SolidColor, sw: Float) -> Unit
    ): ImageVector {
        val stroke = SolidColor(Color.White)
        return ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            block(stroke, strokeWidth)
        }.build()
    }

    private fun ImageVector.Builder.strokePath(
        stroke: SolidColor,
        sw: Float,
        build: PathBuilder.() -> Unit
    ) {
        path(
            fill = null,
            fillAlpha = 1f,
            stroke = stroke,
            strokeAlpha = 1f,
            strokeLineWidth = sw,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathFillType = PathFillType.NonZero,
            pathBuilder = build
        )
    }

    val Viewfinder: ImageVector by lazy {
        buildIcon("Viewfinder") { s, w ->
            strokePath(s, w) {
                moveTo(3f, 8f); lineTo(3f, 5f); quadTo(3f, 3f, 5f, 3f); lineTo(8f, 3f)
                moveTo(16f, 3f); lineTo(19f, 3f); quadTo(21f, 3f, 21f, 5f); lineTo(21f, 8f)
                moveTo(21f, 16f); lineTo(21f, 19f); quadTo(21f, 21f, 19f, 21f); lineTo(16f, 21f)
                moveTo(8f, 21f); lineTo(5f, 21f); quadTo(3f, 21f, 3f, 19f); lineTo(3f, 16f)
                moveTo(15f, 12f); arcTo(3f, 3f, 0f, true, true, 9f, 12f); arcTo(3f, 3f, 0f, true, true, 15f, 12f)
            }
        }
    }

    val CameraAperture: ImageVector by lazy {
        buildIcon("CameraAperture") { s, w ->
            strokePath(s, w) {
                moveTo(21f, 12f); arcTo(9f, 9f, 0f, true, true, 3f, 12f); arcTo(9f, 9f, 0f, true, true, 21f, 12f)
                moveTo(14.3f, 8f); lineTo(20f, 8f)
                moveTo(9.7f, 8f); lineTo(12.6f, 3.1f)
                moveTo(7.4f, 12f); lineTo(4.5f, 7f)
                moveTo(9.7f, 16f); lineTo(4f, 16f)
                moveTo(14.3f, 16f); lineTo(11.4f, 20.9f)
                moveTo(16.6f, 12f); lineTo(19.5f, 17f)
            }
        }
    }

    val FilmStrip: ImageVector by lazy {
        buildIcon("FilmStrip") { s, w ->
            strokePath(s, w) {
                moveTo(4f, 5f); lineTo(20f, 5f); quadTo(21f, 5f, 21f, 6f); lineTo(21f, 18f); quadTo(21f, 19f, 20f, 19f); lineTo(4f, 19f); quadTo(3f, 19f, 3f, 18f); lineTo(3f, 6f); quadTo(3f, 5f, 4f, 5f)
                moveTo(7f, 5f); lineTo(7f, 19f)
                moveTo(17f, 5f); lineTo(17f, 19f)
                moveTo(3f, 9.5f); lineTo(7f, 9.5f)
                moveTo(3f, 14.5f); lineTo(7f, 14.5f)
                moveTo(17f, 9.5f); lineTo(21f, 9.5f)
                moveTo(17f, 14.5f); lineTo(21f, 14.5f)
            }
        }
    }

    val CompassTarget: ImageVector by lazy {
        buildIcon("CompassTarget") { s, w ->
            strokePath(s, w) {
                moveTo(21f, 12f); arcTo(9f, 9f, 0f, true, true, 3f, 12f); arcTo(9f, 9f, 0f, true, true, 21f, 12f)
                moveTo(16.2f, 7.8f); lineTo(14.1f, 14.1f); lineTo(7.8f, 16.2f); lineTo(9.9f, 9.9f); close()
            }
        }
    }

    val Crosshair: ImageVector by lazy {
        buildIcon("Crosshair") { s, w ->
            strokePath(s, w) {
                moveTo(19f, 12f); arcTo(7f, 7f, 0f, true, true, 5f, 12f); arcTo(7f, 7f, 0f, true, true, 19f, 12f)
                moveTo(12f, 2f); lineTo(12f, 6f)
                moveTo(12f, 18f); lineTo(12f, 22f)
                moveTo(2f, 12f); lineTo(6f, 12f)
                moveTo(18f, 12f); lineTo(22f, 12f)
                moveTo(13.2f, 12f); arcTo(1.2f, 1.2f, 0f, true, true, 10.8f, 12f); arcTo(1.2f, 1.2f, 0f, true, true, 13.2f, 12f)
            }
        }
    }

    val CropBox: ImageVector by lazy {
        buildIcon("CropBox") { s, w ->
            strokePath(s, w) {
                moveTo(6f, 3f); lineTo(6f, 16f); quadTo(6f, 18f, 8f, 18f); lineTo(21f, 18f)
                moveTo(3f, 6f); lineTo(16f, 6f); quadTo(18f, 6f, 18f, 8f); lineTo(18f, 21f)
            }
        }
    }

    val PersonPose: ImageVector by lazy {
        buildIcon("PersonPose") { s, w ->
            strokePath(s, w) {
                moveTo(14.5f, 5.5f); arcTo(2.5f, 2.5f, 0f, true, true, 9.5f, 5.5f); arcTo(2.5f, 2.5f, 0f, true, true, 14.5f, 5.5f)
                moveTo(6f, 11f); lineTo(12f, 9.5f); lineTo(18f, 11f)
                moveTo(12f, 9.5f); lineTo(12f, 15.5f)
                moveTo(12f, 15.5f); lineTo(8.5f, 21f)
                moveTo(12f, 15.5f); lineTo(15.5f, 21f)
            }
        }
    }

    val GridRule: ImageVector by lazy {
        buildIcon("GridRule") { s, w ->
            strokePath(s, w) {
                moveTo(4f, 4f); lineTo(20f, 4f); lineTo(20f, 20f); lineTo(4f, 20f); close()
                moveTo(9.3f, 4f); lineTo(9.3f, 20f)
                moveTo(14.7f, 4f); lineTo(14.7f, 20f)
                moveTo(4f, 9.3f); lineTo(20f, 9.3f)
                moveTo(4f, 14.7f); lineTo(20f, 14.7f)
            }
        }
    }

    val FlashOn: ImageVector by lazy {
        buildIcon("FlashOn") { s, w ->
            strokePath(s, w) {
                moveTo(13f, 2f); lineTo(4f, 14f); lineTo(11.5f, 14f); lineTo(10.5f, 22f); lineTo(20f, 10f); lineTo(12.5f, 10f); close()
            }
        }
    }

    val FlashOff: ImageVector by lazy {
        buildIcon("FlashOff") { s, w ->
            strokePath(s, w) {
                moveTo(3f, 3f); lineTo(21f, 21f)
                moveTo(12.5f, 4f); lineTo(11f, 7.5f)
                moveTo(15f, 10f); lineTo(20f, 10f); lineTo(16f, 15f)
                moveTo(8f, 10.5f); lineTo(4f, 14f); lineTo(11.5f, 14f); lineTo(10.5f, 21.5f); lineTo(13f, 18.2f)
            }
        }
    }

    val FlipCamera: ImageVector by lazy {
        buildIcon("FlipCamera") { s, w ->
            strokePath(s, w) {
                moveTo(3f, 12f); arcTo(9f, 9f, 0f, false, true, 18.4f, 5.6f); lineTo(20f, 7.2f)
                moveTo(20f, 3f); lineTo(20f, 7.5f); lineTo(15.5f, 7.5f)
                moveTo(21f, 12f); arcTo(9f, 9f, 0f, false, true, 5.6f, 18.4f); lineTo(4f, 16.8f)
                moveTo(4f, 21f); lineTo(4f, 16.5f); lineTo(8.5f, 16.5f)
            }
        }
    }

    val FilmRoll: ImageVector by lazy {
        buildIcon("FilmRoll") { s, w ->
            strokePath(s, w) {
                moveTo(12f, 6f); lineTo(12f, 18f); quadTo(12f, 20f, 10f, 20f); lineTo(5f, 20f); quadTo(3f, 20f, 3f, 18f); lineTo(3f, 6f); quadTo(3f, 4f, 5f, 4f); lineTo(10f, 4f); quadTo(12f, 4f, 12f, 6f)
                moveTo(6f, 2f); lineTo(9f, 2f); lineTo(9f, 4f); lineTo(6f, 4f); close()
                moveTo(12f, 8f); lineTo(20f, 8f); lineTo(20f, 15f); lineTo(16.5f, 15f); lineTo(14.5f, 18f); lineTo(12f, 18f)
                moveTo(6f, 9f); lineTo(9f, 9f)
                moveTo(6f, 15f); lineTo(9f, 15f)
            }
        }
    }

    val Sliders: ImageVector by lazy {
        buildIcon("Sliders") { s, w ->
            strokePath(s, w) {
                moveTo(4f, 6f); lineTo(14f, 6f); moveTo(18f, 6f); lineTo(20f, 6f)
                moveTo(18f, 6f); arcTo(2f, 2f, 0f, true, true, 14f, 6f); arcTo(2f, 2f, 0f, true, true, 18f, 6f)
                moveTo(4f, 12f); lineTo(7f, 12f); moveTo(11f, 12f); lineTo(20f, 12f)
                moveTo(11f, 12f); arcTo(2f, 2f, 0f, true, true, 7f, 12f); arcTo(2f, 2f, 0f, true, true, 11f, 12f)
                moveTo(4f, 18f); lineTo(12f, 18f); moveTo(16f, 18f); lineTo(20f, 18f)
                moveTo(16f, 18f); arcTo(2f, 2f, 0f, true, true, 12f, 18f); arcTo(2f, 2f, 0f, true, true, 16f, 18f)
            }
        }
    }

    val CurveSpline: ImageVector by lazy {
        buildIcon("CurveSpline") { s, w ->
            strokePath(s, w) {
                moveTo(4f, 4f); lineTo(4f, 20f); lineTo(20f, 20f)
                moveTo(4f, 19f); curveTo(9f, 18f, 10f, 7f, 20f, 5f)
                moveTo(11.5f, 12f); arcTo(1.5f, 1.5f, 0f, true, true, 8.5f, 12f); arcTo(1.5f, 1.5f, 0f, true, true, 11.5f, 12f)
            }
        }
    }

    val Sparkles: ImageVector by lazy {
        buildIcon("Sparkles") { s, w ->
            strokePath(s, w) {
                moveTo(12f, 3f); lineTo(13.9f, 8.1f); lineTo(19f, 10f); lineTo(13.9f, 11.9f); lineTo(12f, 17f); lineTo(10.1f, 11.9f); lineTo(5f, 10f); lineTo(10.1f, 8.1f); close()
                moveTo(18.5f, 15f); lineTo(19.3f, 17.2f); lineTo(21.5f, 18f); lineTo(19.3f, 18.8f); lineTo(18.5f, 21f); lineTo(17.7f, 18.8f); lineTo(15.5f, 18f); lineTo(17.7f, 17.2f); close()
            }
        }
    }

    val PhotoFrame: ImageVector by lazy {
        buildIcon("PhotoFrame") { s, w ->
            strokePath(s, w) {
                moveTo(3f, 4f); lineTo(21f, 4f); lineTo(21f, 20f); lineTo(3f, 20f); close()
                moveTo(6.5f, 7.5f); lineTo(17.5f, 7.5f); lineTo(17.5f, 14.5f); lineTo(6.5f, 14.5f); close()
                moveTo(8f, 17.5f); lineTo(16f, 17.5f)
            }
        }
    }

    val Undo: ImageVector by lazy {
        buildIcon("Undo") { s, w ->
            strokePath(s, w) {
                moveTo(9f, 14f); lineTo(4f, 9f); lineTo(9f, 4f)
                moveTo(4f, 9f); lineTo(14.5f, 9f); curveTo(18f, 9f, 20f, 11.2f, 20f, 14.5f); curveTo(20f, 17.8f, 17.5f, 19.5f, 14f, 19.5f); lineTo(11f, 19.5f)
            }
        }
    }

    val Redo: ImageVector by lazy {
        buildIcon("Redo") { s, w ->
            strokePath(s, w) {
                moveTo(15f, 14f); lineTo(20f, 9f); lineTo(15f, 4f)
                moveTo(20f, 9f); lineTo(9.5f, 9f); curveTo(6f, 9f, 4f, 11.2f, 4f, 14.5f); curveTo(4f, 17.8f, 6.5f, 19.5f, 10f, 19.5f); lineTo(13f, 19.5f)
            }
        }
    }

    val CompareSplit: ImageVector by lazy {
        buildIcon("CompareSplit") { s, w ->
            strokePath(s, w) {
                moveTo(12f, 3f); lineTo(12f, 21f)
                moveTo(9f, 5f); lineTo(5f, 5f); quadTo(3f, 5f, 3f, 7f); lineTo(3f, 17f); quadTo(3f, 19f, 5f, 19f); lineTo(9f, 19f)
                moveTo(15f, 5f); lineTo(19f, 5f); quadTo(21f, 5f, 21f, 7f); lineTo(21f, 17f); quadTo(21f, 19f, 19f, 19f); lineTo(15f, 19f)
            }
        }
    }

    val DownloadSave: ImageVector by lazy {
        buildIcon("DownloadSave") { s, w ->
            strokePath(s, w) {
                moveTo(12f, 3f); lineTo(12f, 15f)
                moveTo(7.5f, 10.5f); lineTo(12f, 15f); lineTo(16.5f, 10.5f)
                moveTo(4f, 17f); lineTo(4f, 19f); quadTo(4f, 20.5f, 5.5f, 20.5f); lineTo(18.5f, 20.5f); quadTo(20f, 20.5f, 20f, 19f); lineTo(20f, 17f)
            }
        }
    }

    val CloseX: ImageVector by lazy {
        buildIcon("CloseX") { s, w ->
            strokePath(s, w) {
                moveTo(6f, 6f); lineTo(18f, 18f)
                moveTo(18f, 6f); lineTo(6f, 18f)
            }
        }
    }

    val ArrowBack: ImageVector by lazy {
        buildIcon("ArrowBack") { s, w ->
            strokePath(s, w) {
                moveTo(19f, 12f); lineTo(5f, 12f)
                moveTo(11f, 6f); lineTo(5f, 12f); lineTo(11f, 18f)
            }
        }
    }

    val PlusImport: ImageVector by lazy {
        buildIcon("PlusImport") { s, w ->
            strokePath(s, w) {
                moveTo(12f, 5f); lineTo(12f, 19f)
                moveTo(5f, 12f); lineTo(19f, 12f)
            }
        }
    }

    val CheckMark: ImageVector by lazy {
        buildIcon("CheckMark") { s, w ->
            strokePath(s, w) {
                moveTo(5f, 12.5f); lineTo(9.5f, 17f); lineTo(19f, 7f)
            }
        }
    }

    val TrashBin: ImageVector by lazy {
        buildIcon("TrashBin") { s, w ->
            strokePath(s, w) {
                moveTo(4f, 7f); lineTo(20f, 7f)
                moveTo(9f, 7f); lineTo(9f, 4.5f); lineTo(15f, 4.5f); lineTo(15f, 7f)
                moveTo(6.5f, 7f); lineTo(7.5f, 19.5f); quadTo(7.6f, 20.5f, 8.6f, 20.5f); lineTo(15.4f, 20.5f); quadTo(16.4f, 20.5f, 16.5f, 19.5f); lineTo(17.5f, 7f)
            }
        }
    }

    val ChevronRight: ImageVector by lazy {
        buildIcon("ChevronRight") { s, w ->
            strokePath(s, w) {
                moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f)
            }
        }
    }

    val ExposureEV: ImageVector by lazy {
        buildIcon("ExposureEV") { s, w ->
            strokePath(s, w) {
                moveTo(4f, 4f); lineTo(20f, 4f); lineTo(20f, 20f); lineTo(4f, 20f); close()
                moveTo(20f, 4f); lineTo(4f, 20f)
                moveTo(7.5f, 9f); lineTo(11f, 9f)
                moveTo(9.25f, 7.25f); lineTo(9.25f, 10.75f)
                moveTo(13.5f, 15.5f); lineTo(17f, 15.5f)
            }
        }
    }

    val ResetIcon: ImageVector by lazy {
        buildIcon("ResetIcon") { s, w ->
            strokePath(s, w) {
                moveTo(4f, 12f); arcTo(8f, 8f, 0f, true, true, 7f, 18.2f)
                moveTo(4f, 7f); lineTo(4f, 12f); lineTo(9f, 12f)
            }
        }
    }

    val StopSquare: ImageVector by lazy {
        buildIcon("StopSquare") { s, w ->
            strokePath(s, w) {
                moveTo(7f, 7f); lineTo(17f, 7f); lineTo(17f, 17f); lineTo(7f, 17f); close()
            }
        }
    }

    val TimerClock: ImageVector by lazy {
        buildIcon("TimerClock") { s, w ->
            strokePath(s, w) {
                moveTo(9f, 2.5f); lineTo(15f, 2.5f)
                moveTo(12f, 2.5f); lineTo(12f, 5.5f)
                moveTo(19.5f, 13f); arcTo(7.5f, 7.5f, 0f, true, true, 4.5f, 13f); arcTo(7.5f, 7.5f, 0f, true, true, 19.5f, 13f)
                moveTo(12f, 13f); lineTo(15.5f, 9.5f)
            }
        }
    }

    val ExportUp: ImageVector by lazy {
        buildIcon("ExportUp") { s, w ->
            strokePath(s, w) {
                moveTo(12f, 15f); lineTo(12f, 4f)
                moveTo(7.5f, 8.5f); lineTo(12f, 4f); lineTo(16.5f, 8.5f)
                moveTo(4f, 17f); lineTo(4f, 19f); quadTo(4f, 20.5f, 5.5f, 20.5f); lineTo(18.5f, 20.5f); quadTo(20f, 20.5f, 20f, 19f); lineTo(20f, 17f)
            }
        }
    }
}
