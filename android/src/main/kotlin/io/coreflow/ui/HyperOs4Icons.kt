package io.coreflow.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Authentic Xiaomi HyperOS 4 solid-geometric icon set for the floating capsule navigation bar
 * and floating circular top-bar actions. Designed with soft squircle radii and balanced optical
 * weight matching HyperOS 4 Calendar, Theme Manager, Settings, and Updater.
 */
internal object HyperOs4Icons {
    private val FillBrush = SolidColor(Color.White)

    /** Solid rounded HyperOS 4 Home silhouette with clean doorway notch. */
    val Home: ImageVector by lazy {
        ImageVector.Builder(
            name = "HyperOs4Home",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = FillBrush,
                pathFillType = PathFillType.EvenOdd,
            ) {
                // Soft rounded house body
                moveTo(10.65f, 3.25f)
                curveTo(11.43f, 2.58f, 12.57f, 2.58f, 13.35f, 3.25f)
                lineTo(19.95f, 8.95f)
                curveTo(20.62f, 9.53f, 21f, 10.37f, 21f, 11.25f)
                lineTo(21f, 18.2f)
                curveTo(21f, 19.75f, 19.75f, 21f, 18.2f, 21f)
                lineTo(5.8f, 21f)
                curveTo(4.25f, 21f, 3f, 19.75f, 3f, 18.2f)
                lineTo(3f, 11.25f)
                curveTo(3f, 10.37f, 3.38f, 9.53f, 4.05f, 8.95f)
                close()
                // Clean rounded pill cutout at center-bottom
                moveTo(10.2f, 15.2f)
                curveTo(9.54f, 15.2f, 9f, 15.74f, 9f, 16.4f)
                lineTo(9f, 17.6f)
                curveTo(9f, 18.26f, 9.54f, 18.8f, 10.2f, 18.8f)
                lineTo(13.8f, 18.8f)
                curveTo(14.46f, 18.8f, 15f, 18.26f, 15f, 17.6f)
                lineTo(15f, 16.4f)
                curveTo(15f, 15.74f, 14.46f, 15.2f, 13.8f, 15.2f)
                close()
            }
        }.build()
    }

    /** Authentic HyperOS 4 Control / Tuning sliders (bold rounded tracks + solid circular knobs). */
    val Control: ImageVector by lazy {
        ImageVector.Builder(
            name = "HyperOs4Control",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            // Top slider track
            path(
                stroke = FillBrush,
                strokeLineWidth = 2.1f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(4f, 7.5f)
                lineTo(20f, 7.5f)
            }
            // Bottom slider track
            path(
                stroke = FillBrush,
                strokeLineWidth = 2.1f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(4f, 16.5f)
                lineTo(20f, 16.5f)
            }
            // Top solid knob (right-leaning)
            path(fill = FillBrush) {
                moveTo(15f, 4.3f)
                arcTo(3.2f, 3.2f, 0f, true, true, 15f, 10.7f)
                arcTo(3.2f, 3.2f, 0f, true, true, 15f, 4.3f)
                close()
            }
            // Bottom solid knob (left-leaning)
            path(fill = FillBrush) {
                moveTo(9f, 13.3f)
                arcTo(3.2f, 3.2f, 0f, true, true, 9f, 19.7f)
                arcTo(3.2f, 3.2f, 0f, true, true, 9f, 13.3f)
                close()
            }
        }.build()
    }

    /** Authentic HyperOS 4 AI / Intelligence 4-point smooth star + companion spark. */
    val LiveAi: ImageVector by lazy {
        ImageVector.Builder(
            name = "HyperOs4LiveAi",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            // Primary 4-point star
            path(fill = FillBrush) {
                moveTo(10.5f, 3f)
                curveTo(10.9f, 7.6f, 12.9f, 9.6f, 17.5f, 10f)
                curveTo(12.9f, 10.4f, 10.9f, 12.4f, 10.5f, 17f)
                curveTo(10.1f, 12.4f, 8.1f, 10.4f, 3.5f, 10f)
                curveTo(8.1f, 9.6f, 10.1f, 7.6f, 10.5f, 3f)
                close()
            }
            // Secondary accent spark (bottom-right)
            path(fill = FillBrush) {
                moveTo(17.8f, 13.5f)
                curveTo(18.02f, 15.8f, 19.0f, 16.78f, 21.3f, 17f)
                curveTo(19.0f, 17.22f, 18.02f, 18.2f, 17.8f, 20.5f)
                curveTo(17.58f, 18.2f, 16.6f, 17.22f, 14.3f, 17f)
                curveTo(16.6f, 16.78f, 17.58f, 15.8f, 17.8f, 13.5f)
                close()
            }
        }.build()
    }

    /** Authentic HyperOS 4 2x2 Squircle Grid (matching HyperOS 4 Theme Manager Category icon). */
    val Apps: ImageVector by lazy {
        ImageVector.Builder(
            name = "HyperOs4Apps",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            // Top-left squircle
            path(fill = FillBrush) {
                moveTo(5.6f, 3.5f)
                lineTo(8.9f, 3.5f)
                curveTo(10.06f, 3.5f, 11f, 4.44f, 11f, 5.6f)
                lineTo(11f, 8.9f)
                curveTo(11f, 10.06f, 10.06f, 11f, 8.9f, 11f)
                lineTo(5.6f, 11f)
                curveTo(4.44f, 11f, 3.5f, 10.06f, 3.5f, 8.9f)
                lineTo(3.5f, 5.6f)
                curveTo(3.5f, 4.44f, 4.44f, 3.5f, 5.6f, 3.5f)
                close()
            }
            // Top-right soft circle/squircle
            path(fill = FillBrush) {
                moveTo(16.75f, 3.5f)
                arcTo(3.75f, 3.75f, 0f, true, true, 16.75f, 11f)
                arcTo(3.75f, 3.75f, 0f, true, true, 16.75f, 3.5f)
                close()
            }
            // Bottom-left squircle
            path(fill = FillBrush) {
                moveTo(5.6f, 13f)
                lineTo(8.9f, 13f)
                curveTo(10.06f, 13f, 11f, 13.94f, 11f, 15.1f)
                lineTo(11f, 18.4f)
                curveTo(11f, 19.56f, 10.06f, 20.5f, 8.9f, 20.5f)
                lineTo(5.6f, 20.5f)
                curveTo(4.44f, 20.5f, 3.5f, 19.56f, 3.5f, 18.4f)
                lineTo(3.5f, 15.1f)
                curveTo(3.5f, 13.94f, 4.44f, 13f, 5.6f, 13f)
                close()
            }
            // Bottom-right squircle
            path(fill = FillBrush) {
                moveTo(15.1f, 13f)
                lineTo(18.4f, 13f)
                curveTo(19.56f, 13f, 20.5f, 13.94f, 20.5f, 15.1f)
                lineTo(20.5f, 18.4f)
                curveTo(20.5f, 19.56f, 19.56f, 20.5f, 18.4f, 20.5f)
                lineTo(15.1f, 20.5f)
                curveTo(13.94f, 20.5f, 13f, 19.56f, 13f, 18.4f)
                lineTo(13f, 15.1f)
                curveTo(13f, 13.94f, 13.94f, 13f, 15.1f, 13f)
                close()
            }
        }.build()
    }

    /** Authentic HyperOS 4 Solid Rounded Hex-Nut Settings icon. */
    val Settings: ImageVector by lazy {
        ImageVector.Builder(
            name = "HyperOs4Settings",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                fill = FillBrush,
                pathFillType = PathFillType.EvenOdd,
            ) {
                // Smooth rounded hexagon body
                moveTo(10.45f, 3.22f)
                curveTo(11.41f, 2.66f, 12.59f, 2.66f, 13.55f, 3.22f)
                lineTo(18.95f, 6.34f)
                curveTo(19.91f, 6.89f, 20.5f, 7.92f, 20.5f, 9.02f)
                lineTo(20.5f, 14.98f)
                curveTo(20.5f, 16.08f, 19.91f, 17.11f, 18.95f, 17.66f)
                lineTo(13.55f, 20.78f)
                curveTo(12.59f, 21.34f, 11.41f, 21.34f, 10.45f, 20.78f)
                lineTo(5.05f, 17.66f)
                curveTo(4.09f, 17.11f, 3.5f, 16.08f, 3.5f, 14.98f)
                lineTo(3.5f, 9.02f)
                curveTo(3.5f, 7.92f, 4.09f, 6.89f, 5.05f, 6.34f)
                close()
                // Clean inner circular cutout
                moveTo(12f, 8.7f)
                arcTo(3.3f, 3.3f, 0f, true, false, 12f, 15.3f)
                arcTo(3.3f, 3.3f, 0f, true, false, 12f, 8.7f)
                close()
            }
        }.build()
    }

    /** Clean HyperOS 4 Search icon. */
    val Search: ImageVector by lazy {
        ImageVector.Builder(
            name = "HyperOs4Search",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = FillBrush,
                strokeLineWidth = 2.1f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(11f, 4.5f)
                arcTo(6.5f, 6.5f, 0f, true, true, 11f, 17.5f)
                arcTo(6.5f, 6.5f, 0f, true, true, 11f, 4.5f)
                moveTo(16f, 16f)
                lineTo(20f, 20f)
            }
        }.build()
    }

    /** Clean HyperOS 4 Circular Refresh icon. */
    val Refresh: ImageVector by lazy {
        ImageVector.Builder(
            name = "HyperOs4Refresh",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = FillBrush,
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(19f, 12f)
                arcTo(7f, 7f, 0f, true, true, 16.95f, 7.05f)
                moveTo(19f, 4.8f)
                lineTo(19f, 8.4f)
                lineTo(15.4f, 8.4f)
            }
        }.build()
    }

    /** Clean HyperOS 4 Back chevron (matching HyperOS 4 Settings & Updater). */
    val Back: ImageVector by lazy {
        ImageVector.Builder(
            name = "HyperOs4Back",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = FillBrush,
                strokeLineWidth = 2.1f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(14.5f, 5.5f)
                lineTo(8f, 12f)
                lineTo(14.5f, 18.5f)
            }
        }.build()
    }

    /** Clean HyperOS 4 Checkmark icon. */
    val Ok: ImageVector by lazy {
        ImageVector.Builder(
            name = "HyperOs4Ok",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = FillBrush,
                strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5.5f, 12.5f)
                lineTo(10f, 17f)
                lineTo(18.5f, 7.5f)
            }
        }.build()
    }

    /** Clean HyperOS 4 Pause bars. */
    val Pause: ImageVector by lazy {
        ImageVector.Builder(
            name = "HyperOs4Pause",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = FillBrush) {
                moveTo(7.5f, 5.5f)
                curveTo(6.67f, 5.5f, 6f, 6.17f, 6f, 7f)
                lineTo(6f, 17f)
                curveTo(6f, 17.83f, 6.67f, 18.5f, 7.5f, 18.5f)
                lineTo(9.2f, 18.5f)
                curveTo(10.03f, 18.5f, 10.7f, 17.83f, 10.7f, 17f)
                lineTo(10.7f, 7f)
                curveTo(10.7f, 6.17f, 10.03f, 5.5f, 9.2f, 5.5f)
                close()
                moveTo(14.8f, 5.5f)
                curveTo(13.97f, 5.5f, 13.3f, 6.17f, 13.3f, 7f)
                lineTo(13.3f, 17f)
                curveTo(13.3f, 17.83f, 13.97f, 18.5f, 14.8f, 18.5f)
                lineTo(16.5f, 18.5f)
                curveTo(17.33f, 18.5f, 18f, 17.83f, 18f, 17f)
                lineTo(18f, 7f)
                curveTo(18f, 6.17f, 17.33f, 5.5f, 16.5f, 5.5f)
                close()
            }
        }.build()
    }

    /** Clean HyperOS 4 Timer / Thermal clock icon. */
    val Timer: ImageVector by lazy {
        ImageVector.Builder(
            name = "HyperOs4Timer",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = FillBrush,
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 5f)
                arcTo(7.5f, 7.5f, 0f, true, true, 12f, 20f)
                arcTo(7.5f, 7.5f, 0f, true, true, 12f, 5f)
                moveTo(12f, 8.8f)
                lineTo(12f, 12.5f)
                lineTo(14.8f, 14.2f)
                moveTo(9.5f, 2.5f)
                lineTo(14.5f, 2.5f)
            }
        }.build()
    }

    /** Clean HyperOS 4 Info circle icon. */
    val Info: ImageVector by lazy {
        ImageVector.Builder(
            name = "HyperOs4Info",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = FillBrush,
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(12f, 4f)
                arcTo(8f, 8f, 0f, true, true, 12f, 20f)
                arcTo(8f, 8f, 0f, true, true, 12f, 4f)
                moveTo(12f, 11f)
                lineTo(12f, 16f)
            }
            path(fill = FillBrush) {
                moveTo(12f, 7.3f)
                arcTo(1.1f, 1.1f, 0f, true, true, 12f, 9.5f)
                arcTo(1.1f, 1.1f, 0f, true, true, 12f, 7.3f)
                close()
            }
        }.build()
    }

    /** Clean HyperOS 4 External Link icon. */
    val Link: ImageVector by lazy {
        ImageVector.Builder(
            name = "HyperOs4Link",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = FillBrush,
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(10.2f, 13.8f)
                lineTo(13.8f, 10.2f)
                moveTo(8.5f, 11.5f)
                lineTo(6.6f, 13.4f)
                arcTo(3.4f, 3.4f, 0f, true, false, 11.4f, 18.2f)
                lineTo(13.3f, 16.3f)
                moveTo(15.5f, 12.5f)
                lineTo(17.4f, 10.6f)
                arcTo(3.4f, 3.4f, 0f, true, false, 12.6f, 5.8f)
                lineTo(10.7f, 7.7f)
            }
        }.build()
    }

    /** Clean HyperOS 4 Community / People icon. */
    val Community: ImageVector by lazy {
        ImageVector.Builder(
            name = "HyperOs4Community",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = FillBrush,
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 5.5f)
                arcTo(3.2f, 3.2f, 0f, true, true, 12f, 11.9f)
                arcTo(3.2f, 3.2f, 0f, true, true, 12f, 5.5f)
                moveTo(5.5f, 19.2f)
                curveTo(5.5f, 16.1f, 8.4f, 14.3f, 12f, 14.3f)
                curveTo(15.6f, 14.3f, 18.5f, 16.1f, 18.5f, 19.2f)
            }
        }.build()
    }

    /** Clean HyperOS 4 Document / License File icon. */
    val File: ImageVector by lazy {
        ImageVector.Builder(
            name = "HyperOs4File",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(
                stroke = FillBrush,
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(7f, 3.8f)
                lineTo(13.8f, 3.8f)
                lineTo(18f, 8f)
                lineTo(18f, 18.5f)
                curveTo(18f, 19.44f, 17.24f, 20.2f, 16.3f, 20.2f)
                lineTo(7.7f, 20.2f)
                curveTo(6.76f, 20.2f, 6f, 19.44f, 6f, 18.5f)
                lineTo(6f, 5.5f)
                curveTo(6f, 4.56f, 6.76f, 3.8f, 7.7f, 3.8f)
                moveTo(9f, 12.2f)
                lineTo(15f, 12.2f)
                moveTo(9f, 15.8f)
                lineTo(13.2f, 15.8f)
            }
        }.build()
    }
}
