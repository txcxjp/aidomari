package com.aidomari.app.ui.sugoroku

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.aidomari.app.R
import com.aidomari.app.domain.model.RoadsideLandmark
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

internal enum class PictureSceneryKind(
    val drawableResId: Int,
    val baseWidthDp: Float,
    val baseHeightDp: Float,
    val minZoom: Float,
    val zoomExponent: Float,
    val hasTurfPatch: Boolean,
) {
    NISEKO_RANGE(
        drawableResId = R.drawable.scenery_niseko_mountain_range,
        baseWidthDp = 252f,
        baseHeightDp = 102f,
        minZoom = 0.0f,
        zoomExponent = -0.52f,
        hasTurfPatch = true,
    ),
    MT_YOTEI_OVERVIEW(
        drawableResId = R.drawable.landmark_mt_yotei_volcano,
        baseWidthDp = 268f,
        baseHeightDp = 117f,
        minZoom = 0.0f,
        zoomExponent = -0.52f,
        hasTurfPatch = false,
    ),
    FOOTHILL_RIDGE(
        drawableResId = R.drawable.scenery_rolling_foothill_ridge,
        baseWidthDp = 166f,
        baseHeightDp = 54f,
        minZoom = 0.07f,
        zoomExponent = -0.36f,
        hasTurfPatch = true,
    ),
    BIRCH_CLUSTER(
        drawableResId = R.drawable.scenery_birch_cluster,
        baseWidthDp = 74f,
        baseHeightDp = 70f,
        minZoom = 0.07f,
        zoomExponent = -0.26f,
        hasTurfPatch = true,
    ),
    EZOMATSU_CONIFERS(
        drawableResId = R.drawable.scenery_ezomatsu_conifers,
        baseWidthDp = 76f,
        baseHeightDp = 66f,
        minZoom = 0.07f,
        zoomExponent = -0.26f,
        hasTurfPatch = true,
    ),
    MEADOW_FLOWERS(
        drawableResId = R.drawable.scenery_meadow_grass_flowers,
        baseWidthDp = 46f,
        baseHeightDp = 35.5f,
        minZoom = 0.30f,
        zoomExponent = -0.20f,
        hasTurfPatch = false,
    ),
    COASTAL_REEF(
        drawableResId = R.drawable.scenery_coastal_reef_waves,
        baseWidthDp = 66f,
        baseHeightDp = 32f,
        minZoom = 0.14f,
        zoomExponent = -0.28f,
        hasTurfPatch = false,
    ),
}

internal data class PictureSceneryProp(
    val kind: PictureSceneryKind,
    val x: Float,
    val y: Float,
    val scale: Float = 1.0f,
    val flipX: Boolean = false,
    val overviewOnly: Boolean = false,
)

private data class RiverBridgeCrossing(
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
)

private val PROTOTYPE_RIVER_BRIDGES = listOf(
    // Minato-bashi / Shiribetsu River mouth crossing (Rankoshi)
    RiverBridgeCrossing(startX = 162.385f, startY = 247.855f, endX = 162.830f, endY = 247.530f),
    // Sapporo Ohashi / Ishikari River crossing (Tobetsu - Sapporo)
    RiverBridgeCrossing(startX = 229.585f, startY = 222.078f, endX = 230.335f, endY = 221.608f),
)

// Major Hokkaido mountain icons shown at whole-prefecture overview zooms so wide maps stay illustrated
private val OVERVIEW_MOUNTAIN_PROPS = listOf(
    PictureSceneryProp(PictureSceneryKind.MT_YOTEI_OVERVIEW, x = 191.07f, y = 252.09f, scale = 1.05f, overviewOnly = true),
    PictureSceneryProp(PictureSceneryKind.NISEKO_RANGE, x = 313.50f, y = 178.50f, scale = 1.22f, overviewOnly = true), // Daisetsuzan
    PictureSceneryProp(PictureSceneryKind.NISEKO_RANGE, x = 325.00f, y = 185.00f, scale = 1.06f, flipX = true, overviewOnly = true), // Tokachidake
    PictureSceneryProp(PictureSceneryKind.NISEKO_RANGE, x = 252.00f, y = 178.00f, scale = 0.98f, overviewOnly = true), // Shokanbetsu
    PictureSceneryProp(PictureSceneryKind.NISEKO_RANGE, x = 319.00f, y = 264.00f, scale = 1.10f, flipX = true, overviewOnly = true), // Hidaka
    PictureSceneryProp(PictureSceneryKind.NISEKO_RANGE, x = 464.00f, y = 141.50f, scale = 0.96f, overviewOnly = true), // Shiretoko
)

// Sea of Japan wavelet coordinates off Suttsu - Isoya - Rankoshi - Raiden - Iwanai
private val CORRIDOR_OCEAN_WAVELETS = listOf(
    157.8f to 251.4f, 158.9f to 247.0f, 160.3f to 246.2f, 159.4f to 244.4f,
    161.1f to 243.9f, 162.1f to 242.4f, 160.6f to 241.5f, 163.3f to 240.8f,
    164.8f to 239.7f, 166.6f to 238.9f, 168.5f to 238.1f, 170.4f to 237.3f,
    163.0f to 238.4f, 165.4f to 237.4f, 157.4f to 248.6f, 156.5f to 245.8f,
)

private val RANKOSHI_YOTEI_CORRIDOR_PROPS: List<PictureSceneryProp> = listOf(
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.98f, y = 236.93f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 177.69f, y = 237.36f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 173.93f, y = 237.40f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.49f, y = 237.43f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.44f, y = 237.45f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 175.75f, y = 237.51f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 173.03f, y = 237.57f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 176.98f, y = 237.59f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 173.94f, y = 237.66f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 175.17f, y = 237.76f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 173.51f, y = 237.77f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 177.87f, y = 237.79f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 172.90f, y = 237.90f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 174.10f, y = 238.02f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 174.60f, y = 238.07f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 173.77f, y = 238.26f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 175.75f, y = 238.45f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 176.46f, y = 238.46f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.COASTAL_REEF, x = 170.35f, y = 238.55f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.65f, y = 238.87f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 170.78f, y = 239.10f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 171.36f, y = 239.13f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 177.40f, y = 239.21f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 176.64f, y = 239.35f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 175.35f, y = 239.41f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 170.07f, y = 239.60f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 177.23f, y = 239.61f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 172.19f, y = 239.69f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.59f, y = 239.71f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.26f, y = 239.79f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 175.02f, y = 239.82f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 173.72f, y = 239.84f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.COASTAL_REEF, x = 167.60f, y = 239.85f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.33f, y = 240.20f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 172.53f, y = 240.20f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 171.70f, y = 240.54f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.84f, y = 240.58f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.COASTAL_REEF, x = 166.05f, y = 240.65f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 172.43f, y = 240.71f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 170.57f, y = 240.83f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 169.72f, y = 240.84f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.68f, y = 240.87f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 172.99f, y = 240.98f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 170.70f, y = 241.09f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 168.38f, y = 241.15f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.FOOTHILL_RIDGE, x = 177.50f, y = 241.20f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.55f, y = 241.23f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 170.85f, y = 241.39f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 169.83f, y = 241.58f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.16f, y = 241.70f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.FOOTHILL_RIDGE, x = 174.35f, y = 241.70f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 168.49f, y = 241.78f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.COASTAL_REEF, x = 164.05f, y = 241.90f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 172.73f, y = 241.93f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.89f, y = 242.00f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 169.15f, y = 242.09f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 173.05f, y = 242.16f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 168.29f, y = 242.33f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.51f, y = 242.50f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 167.64f, y = 242.85f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.FOOTHILL_RIDGE, x = 171.30f, y = 243.00f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.FOOTHILL_RIDGE, x = 168.85f, y = 243.10f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 166.91f, y = 243.21f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 165.63f, y = 243.31f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 166.17f, y = 243.41f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.COASTAL_REEF, x = 162.65f, y = 243.45f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 166.03f, y = 243.86f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 164.48f, y = 243.93f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 166.57f, y = 244.02f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.FOOTHILL_RIDGE, x = 166.95f, y = 244.45f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 164.95f, y = 244.62f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 166.12f, y = 244.64f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.COASTAL_REEF, x = 162.40f, y = 244.80f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 165.56f, y = 244.94f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 193.64f, y = 245.33f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 175.87f, y = 245.33f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.03f, y = 245.34f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 190.53f, y = 245.35f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.06f, y = 245.36f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.85f, y = 245.37f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.65f, y = 245.39f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 177.32f, y = 245.39f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 165.55f, y = 245.39f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 184.46f, y = 245.40f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.29f, y = 245.42f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.85f, y = 245.43f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 179.61f, y = 245.46f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 191.35f, y = 245.46f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.84f, y = 245.47f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.17f, y = 245.48f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.85f, y = 245.48f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 166.16f, y = 245.48f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.14f, y = 245.49f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 193.01f, y = 245.49f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.32f, y = 245.49f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 176.51f, y = 245.52f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.34f, y = 245.52f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.93f, y = 245.54f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.NISEKO_RANGE, x = 169.45f, y = 245.55f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.FOOTHILL_RIDGE, x = 164.75f, y = 245.55f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.COASTAL_REEF, x = 161.35f, y = 245.55f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.89f, y = 245.59f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 194.60f, y = 245.61f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 168.56f, y = 245.61f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.67f, y = 245.62f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 184.97f, y = 245.62f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 180.51f, y = 245.63f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 187.50f, y = 245.63f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.68f, y = 245.64f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 167.10f, y = 245.65f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 163.81f, y = 245.65f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.15f, y = 245.67f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 167.82f, y = 245.67f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 183.53f, y = 245.68f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 175.06f, y = 246.02f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 165.44f, y = 246.02f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.57f, y = 246.04f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.89f, y = 246.04f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 163.96f, y = 246.05f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 166.18f, y = 246.06f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.83f, y = 246.06f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 168.79f, y = 246.07f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.35f, y = 246.07f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 171.15f, y = 246.08f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 193.64f, y = 246.08f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.96f, y = 246.08f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 187.61f, y = 246.08f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.09f, y = 246.09f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.98f, y = 246.10f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 183.39f, y = 246.16f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.78f, y = 246.18f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 169.63f, y = 246.19f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 177.38f, y = 246.23f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 167.07f, y = 246.24f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.35f, y = 246.24f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 167.84f, y = 246.25f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.76f, y = 246.26f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 179.53f, y = 246.28f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 190.58f, y = 246.28f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.13f, y = 246.29f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.10f, y = 246.29f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 184.33f, y = 246.29f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.97f, y = 246.29f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 194.54f, y = 246.32f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 180.59f, y = 246.32f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.86f, y = 246.34f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 176.64f, y = 246.36f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.59f, y = 246.37f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.10f, y = 246.47f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.NISEKO_RANGE, x = 175.60f, y = 246.50f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 163.58f, y = 246.52f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.27f, y = 246.70f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.11f, y = 246.71f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.95f, y = 246.71f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 184.23f, y = 246.78f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.31f, y = 246.79f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 179.56f, y = 246.79f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 194.36f, y = 246.79f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 183.67f, y = 246.80f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 180.55f, y = 246.81f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.38f, y = 246.81f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 168.49f, y = 246.81f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 163.73f, y = 246.82f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.29f, y = 246.83f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 193.67f, y = 246.83f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 166.36f, y = 246.83f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 167.71f, y = 246.84f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 172.41f, y = 246.84f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 167.04f, y = 246.84f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.49f, y = 246.85f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.84f, y = 246.85f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.86f, y = 246.86f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 176.57f, y = 246.87f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 191.38f, y = 246.91f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.91f, y = 246.93f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.95f, y = 246.94f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 169.30f, y = 246.96f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.12f, y = 246.99f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.10f, y = 247.00f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.08f, y = 247.01f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.15f, y = 247.01f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 165.39f, y = 247.02f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 177.41f, y = 247.03f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.70f, y = 247.04f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.35f, y = 247.06f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 163.40f, y = 247.23f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.FOOTHILL_RIDGE, x = 165.45f, y = 247.35f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.COASTAL_REEF, x = 161.15f, y = 247.35f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 194.47f, y = 247.40f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 177.22f, y = 247.41f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.15f, y = 247.41f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.10f, y = 247.42f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 167.08f, y = 247.43f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.36f, y = 247.44f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 175.00f, y = 247.44f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.72f, y = 247.45f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 180.37f, y = 247.48f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 169.62f, y = 247.49f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 166.47f, y = 247.49f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 193.08f, y = 247.50f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.31f, y = 247.52f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 183.64f, y = 247.52f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 176.48f, y = 247.52f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.63f, y = 247.53f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 179.49f, y = 247.54f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 187.38f, y = 247.54f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.73f, y = 247.54f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 163.89f, y = 247.54f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.23f, y = 247.55f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 191.20f, y = 247.57f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 190.71f, y = 247.57f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.15f, y = 247.57f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.89f, y = 247.57f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.35f, y = 247.57f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.10f, y = 247.58f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.69f, y = 247.59f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 168.02f, y = 247.60f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 163.40f, y = 247.64f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 186.77f, y = 247.64f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.94f, y = 247.64f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 175.87f, y = 247.68f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 168.77f, y = 247.68f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.89f, y = 247.69f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.51f, y = 247.72f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 184.15f, y = 247.73f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.COASTAL_REEF, x = 159.95f, y = 247.80f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 164.02f, y = 247.85f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.NISEKO_RANGE, x = 181.35f, y = 247.90f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 193.57f, y = 248.08f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 175.57f, y = 248.09f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.34f, y = 248.10f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.06f, y = 248.12f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.22f, y = 248.13f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.73f, y = 248.15f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 194.48f, y = 248.16f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 179.55f, y = 248.20f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.99f, y = 248.20f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 176.44f, y = 248.21f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 165.52f, y = 248.21f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 191.31f, y = 248.22f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 169.43f, y = 248.22f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 177.18f, y = 248.22f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.27f, y = 248.23f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 190.71f, y = 248.23f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.18f, y = 248.23f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 166.40f, y = 248.23f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.20f, y = 248.24f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.77f, y = 248.24f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.79f, y = 248.25f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.77f, y = 248.26f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.04f, y = 248.26f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.50f, y = 248.27f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.01f, y = 248.28f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 184.40f, y = 248.30f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 166.95f, y = 248.31f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.69f, y = 248.31f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 168.53f, y = 248.35f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 182.12f, y = 248.36f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.61f, y = 248.36f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.84f, y = 248.36f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 183.71f, y = 248.38f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 162.37f, y = 248.40f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.12f, y = 248.40f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 167.86f, y = 248.40f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 180.45f, y = 248.40f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 164.11f, y = 248.42f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 187.63f, y = 248.42f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 162.80f, y = 248.60f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.37f, y = 248.77f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.97f, y = 248.77f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.93f, y = 248.77f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.22f, y = 248.78f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 176.34f, y = 248.78f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.69f, y = 248.79f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 175.83f, y = 248.81f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 165.54f, y = 248.82f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.80f, y = 248.84f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.89f, y = 248.85f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.85f, y = 248.86f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 168.01f, y = 248.87f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 177.44f, y = 248.89f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.44f, y = 248.89f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 168.53f, y = 248.89f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 194.46f, y = 248.91f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.05f, y = 248.92f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.24f, y = 248.93f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 184.41f, y = 248.94f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 180.35f, y = 248.95f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 166.37f, y = 248.97f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 190.75f, y = 248.99f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 167.15f, y = 248.99f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 169.28f, y = 249.00f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.13f, y = 249.01f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.19f, y = 249.02f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 193.61f, y = 249.03f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.98f, y = 249.03f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 179.53f, y = 249.03f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 183.47f, y = 249.03f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 191.22f, y = 249.04f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 187.60f, y = 249.04f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 177.90f, y = 249.05f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.82f, y = 249.06f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.55f, y = 249.09f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.73f, y = 249.10f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.15f, y = 249.10f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.46f, y = 249.11f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 161.77f, y = 249.42f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 191.53f, y = 249.45f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.84f, y = 249.46f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 162.25f, y = 249.49f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 193.02f, y = 249.49f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.88f, y = 249.49f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 180.33f, y = 249.50f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.92f, y = 249.50f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 168.84f, y = 249.51f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.62f, y = 249.53f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 194.64f, y = 249.54f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 166.92f, y = 249.56f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.88f, y = 249.56f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.89f, y = 249.57f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 163.07f, y = 249.58f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.69f, y = 249.59f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.FOOTHILL_RIDGE, x = 186.80f, y = 249.60f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 176.59f, y = 249.60f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 184.31f, y = 249.60f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.92f, y = 249.60f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 167.90f, y = 249.62f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.58f, y = 249.62f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 179.78f, y = 249.62f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.06f, y = 249.62f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.09f, y = 249.63f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.91f, y = 249.63f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 177.37f, y = 249.63f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.26f, y = 249.64f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 183.48f, y = 249.66f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.14f, y = 249.71f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.11f, y = 249.72f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 169.39f, y = 249.72f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 165.71f, y = 249.73f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 190.45f, y = 249.76f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.35f, y = 249.76f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 162.53f, y = 249.77f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 162.03f, y = 249.77f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 175.72f, y = 249.77f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 193.89f, y = 249.77f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 166.30f, y = 249.78f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.16f, y = 249.79f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 161.71f, y = 249.84f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 162.78f, y = 250.14f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 180.30f, y = 250.15f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.30f, y = 250.16f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 161.61f, y = 250.17f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 163.14f, y = 250.17f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.82f, y = 250.18f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 190.58f, y = 250.18f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.99f, y = 250.19f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 166.26f, y = 250.19f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.06f, y = 250.19f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 184.37f, y = 250.20f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.FOOTHILL_RIDGE, x = 171.80f, y = 250.20f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.69f, y = 250.21f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.45f, y = 250.22f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 177.16f, y = 250.24f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 167.93f, y = 250.25f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.75f, y = 250.26f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 175.73f, y = 250.27f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.13f, y = 250.27f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 168.54f, y = 250.28f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 194.64f, y = 250.28f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.28f, y = 250.29f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 165.62f, y = 250.30f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.79f, y = 250.30f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.FOOTHILL_RIDGE, x = 167.20f, y = 250.30f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.05f, y = 250.30f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.76f, y = 250.31f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 193.72f, y = 250.32f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.01f, y = 250.32f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 187.47f, y = 250.33f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 176.65f, y = 250.35f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.03f, y = 250.36f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.61f, y = 250.36f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.23f, y = 250.40f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 191.40f, y = 250.40f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 169.57f, y = 250.42f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 183.60f, y = 250.43f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.31f, y = 250.43f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 179.68f, y = 250.44f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 193.04f, y = 250.46f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 161.94f, y = 250.46f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 162.47f, y = 250.50f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 160.30f, y = 250.82f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 175.69f, y = 250.84f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 176.33f, y = 250.87f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.FOOTHILL_RIDGE, x = 163.89f, y = 250.88f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 183.37f, y = 250.89f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 167.23f, y = 250.90f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.71f, y = 250.91f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.92f, y = 250.93f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 169.42f, y = 250.93f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.81f, y = 250.94f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.22f, y = 250.95f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.79f, y = 250.96f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 180.57f, y = 250.96f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.93f, y = 250.96f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.98f, y = 250.98f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 194.44f, y = 250.99f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.38f, y = 251.01f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.54f, y = 251.02f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.03f, y = 251.03f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 179.80f, y = 251.03f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.19f, y = 251.04f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 187.46f, y = 251.04f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 177.33f, y = 251.06f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 163.06f, y = 251.06f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 190.46f, y = 251.06f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.97f, y = 251.07f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.15f, y = 251.08f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.64f, y = 251.09f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 193.65f, y = 251.09f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 191.29f, y = 251.10f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 184.46f, y = 251.11f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.87f, y = 251.12f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.07f, y = 251.12f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 162.48f, y = 251.13f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 161.08f, y = 251.14f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 167.79f, y = 251.14f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.14f, y = 251.15f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.48f, y = 251.15f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 168.71f, y = 251.15f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.79f, y = 251.15f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 159.84f, y = 251.32f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.FOOTHILL_RIDGE, x = 177.20f, y = 251.40f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 181.94f, y = 251.51f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.74f, y = 251.52f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 168.84f, y = 251.53f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 160.24f, y = 251.53f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.77f, y = 251.55f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 167.16f, y = 251.55f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.14f, y = 251.57f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.11f, y = 251.57f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.13f, y = 251.58f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.89f, y = 251.58f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 161.24f, y = 251.59f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 194.47f, y = 251.59f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 175.88f, y = 251.61f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.44f, y = 251.62f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.28f, y = 251.63f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 162.36f, y = 251.69f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 192.11f, y = 251.69f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.01f, y = 251.70f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 184.27f, y = 251.71f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.89f, y = 251.72f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.00f, y = 251.74f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.40f, y = 251.74f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 180.53f, y = 251.75f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 187.42f, y = 251.77f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 169.54f, y = 251.79f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.11f, y = 251.80f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.FOOTHILL_RIDGE, x = 183.60f, y = 251.80f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 168.03f, y = 251.80f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 193.81f, y = 251.80f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.91f, y = 251.82f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.57f, y = 251.83f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 179.76f, y = 251.83f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.86f, y = 251.83f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.91f, y = 251.83f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.78f, y = 251.84f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 163.13f, y = 251.84f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 176.39f, y = 251.85f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 193.01f, y = 251.86f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 160.45f, y = 252.18f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 183.54f, y = 252.21f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 163.09f, y = 252.22f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.47f, y = 252.22f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.32f, y = 252.23f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 167.02f, y = 252.24f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 194.50f, y = 252.24f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 192.88f, y = 252.25f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 177.36f, y = 252.25f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 180.30f, y = 252.25f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.32f, y = 252.25f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 163.85f, y = 252.28f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.74f, y = 252.28f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 175.60f, y = 252.29f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 187.39f, y = 252.31f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.93f, y = 252.32f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.03f, y = 252.33f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.08f, y = 252.33f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 193.86f, y = 252.34f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 179.73f, y = 252.35f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.04f, y = 252.36f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 176.39f, y = 252.37f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.85f, y = 252.37f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.85f, y = 252.42f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.86f, y = 252.44f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.29f, y = 252.45f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 162.49f, y = 252.45f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.66f, y = 252.45f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 166.46f, y = 252.46f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.67f, y = 252.46f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 168.53f, y = 252.47f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 165.47f, y = 252.47f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 174.00f, y = 252.48f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 169.44f, y = 252.51f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.85f, y = 252.52f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.20f, y = 252.53f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.12f, y = 252.53f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.FOOTHILL_RIDGE, x = 161.85f, y = 252.80f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 189.18f, y = 252.88f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 179.47f, y = 252.88f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.08f, y = 252.88f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 175.88f, y = 252.91f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.08f, y = 252.94f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 177.43f, y = 252.94f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 187.32f, y = 252.94f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.83f, y = 252.95f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.08f, y = 252.95f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.93f, y = 252.96f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 180.52f, y = 252.97f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.20f, y = 252.98f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.01f, y = 253.03f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.69f, y = 253.05f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 190.55f, y = 253.06f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.93f, y = 253.06f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.82f, y = 253.06f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.75f, y = 253.06f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 166.49f, y = 253.06f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.94f, y = 253.07f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 191.35f, y = 253.07f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 194.45f, y = 253.08f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 162.50f, y = 253.08f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.90f, y = 253.09f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 167.02f, y = 253.12f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 165.58f, y = 253.14f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 193.81f, y = 253.16f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 163.84f, y = 253.18f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.18f, y = 253.18f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 169.32f, y = 253.19f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 163.27f, y = 253.19f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 184.47f, y = 253.21f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.27f, y = 253.22f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 176.65f, y = 253.23f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.80f, y = 253.23f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 159.76f, y = 253.39f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.39f, y = 253.56f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 159.17f, y = 253.57f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 190.51f, y = 253.57f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.97f, y = 253.59f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 180.56f, y = 253.61f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 184.26f, y = 253.62f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.11f, y = 253.63f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 163.10f, y = 253.63f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 167.25f, y = 253.63f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 165.64f, y = 253.64f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.57f, y = 253.66f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.23f, y = 253.67f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 166.37f, y = 253.67f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 191.24f, y = 253.68f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 183.37f, y = 253.70f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.76f, y = 253.72f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 187.58f, y = 253.72f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 167.87f, y = 253.72f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 177.13f, y = 253.74f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 178.17f, y = 253.74f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.32f, y = 253.78f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.82f, y = 253.78f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.00f, y = 253.81f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.24f, y = 253.81f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 175.84f, y = 253.81f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.00f, y = 253.82f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 194.47f, y = 253.86f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.12f, y = 253.87f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.98f, y = 253.87f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 162.26f, y = 253.89f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.85f, y = 253.89f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 193.65f, y = 253.89f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.11f, y = 253.91f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 159.50f, y = 253.94f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.FOOTHILL_RIDGE, x = 194.20f, y = 254.20f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 191.54f, y = 254.25f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 183.70f, y = 254.26f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 176.37f, y = 254.27f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 171.08f, y = 254.27f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 184.22f, y = 254.28f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.65f, y = 254.29f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 159.43f, y = 254.29f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.62f, y = 254.29f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 168.78f, y = 254.31f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.22f, y = 254.31f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.58f, y = 254.34f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.25f, y = 254.35f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.23f, y = 254.38f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 166.48f, y = 254.38f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.12f, y = 254.38f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 163.89f, y = 254.38f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 190.63f, y = 254.38f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.98f, y = 254.40f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 165.68f, y = 254.40f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.89f, y = 254.42f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 163.07f, y = 254.43f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 179.59f, y = 254.45f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.55f, y = 254.47f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 167.79f, y = 254.48f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.19f, y = 254.49f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.72f, y = 254.50f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 167.11f, y = 254.50f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.92f, y = 254.51f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 187.36f, y = 254.52f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 162.53f, y = 254.53f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.76f, y = 254.58f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 159.90f, y = 254.59f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 194.41f, y = 254.60f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.17f, y = 254.60f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 175.83f, y = 254.60f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.19f, y = 254.60f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 193.57f, y = 254.60f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 169.29f, y = 254.93f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 165.58f, y = 254.93f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 187.47f, y = 254.94f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.38f, y = 254.94f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.90f, y = 254.95f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 192.85f, y = 254.95f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.14f, y = 254.95f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 184.19f, y = 254.96f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 189.04f, y = 254.96f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 193.81f, y = 254.97f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 190.64f, y = 254.97f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.11f, y = 254.98f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.98f, y = 254.99f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 162.26f, y = 255.01f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.83f, y = 255.01f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.96f, y = 255.02f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 183.63f, y = 255.03f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 167.80f, y = 255.03f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 163.17f, y = 255.03f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.21f, y = 255.03f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 180.31f, y = 255.03f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.13f, y = 255.04f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 166.40f, y = 255.08f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.91f, y = 255.11f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.04f, y = 255.11f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 168.64f, y = 255.13f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 176.38f, y = 255.14f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 167.26f, y = 255.15f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.66f, y = 255.16f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.10f, y = 255.17f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 177.96f, y = 255.20f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 163.93f, y = 255.21f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 179.64f, y = 255.23f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 191.35f, y = 255.24f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.81f, y = 255.25f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.16f, y = 255.27f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.73f, y = 255.27f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 175.83f, y = 255.27f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 194.60f, y = 255.28f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.91f, y = 255.29f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.70f, y = 255.29f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 177.25f, y = 255.29f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 162.49f, y = 255.63f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 193.77f, y = 255.63f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 184.50f, y = 255.65f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.MEADOW_FLOWERS, x = 194.62f, y = 255.67f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.91f, y = 255.68f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 178.79f, y = 255.68f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 187.39f, y = 255.68f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 177.93f, y = 255.69f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 164.06f, y = 255.69f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 179.48f, y = 255.70f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.79f, y = 255.71f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 190.41f, y = 255.71f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 180.57f, y = 255.72f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 165.71f, y = 255.72f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 172.54f, y = 255.74f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 192.10f, y = 255.75f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 170.21f, y = 255.76f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 167.91f, y = 255.77f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 177.27f, y = 255.79f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 191.30f, y = 255.79f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 163.02f, y = 255.79f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 186.85f, y = 255.81f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 176.64f, y = 255.81f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 160.16f, y = 255.83f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.15f, y = 255.84f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.90f, y = 255.84f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.12f, y = 255.84f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 167.01f, y = 255.85f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 182.70f, y = 255.85f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.15f, y = 255.85f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 189.65f, y = 255.86f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 168.66f, y = 255.87f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 188.18f, y = 255.88f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.BIRCH_CLUSTER, x = 166.34f, y = 255.88f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 181.10f, y = 255.88f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 183.67f, y = 255.89f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 169.42f, y = 255.90f, flipX = true),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 175.58f, y = 255.91f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.25f, y = 255.92f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 173.45f, y = 255.93f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 171.66f, y = 255.93f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 185.88f, y = 255.97f, flipX = false),
    PictureSceneryProp(PictureSceneryKind.EZOMATSU_CONIFERS, x = 174.94f, y = 255.98f, flipX = true),
)

private val ALL_PICTURE_SCENERY_PROPS: List<PictureSceneryProp> =
    (OVERVIEW_MOUNTAIN_PROPS + RANKOSHI_YOTEI_CORRIDOR_PROPS).sortedBy { it.y }

internal val WOODLAND_WASH_BRUSH: Brush = softUnitRadialBrush(Color(0xFFC4ECA8).copy(alpha = 0.24f))
internal val PASTURE_WASH_BRUSH: Brush = softUnitRadialBrush(Color(0xFFDEF6C8).copy(alpha = 0.32f))
private val VALLEY_MEADOW_WASH_BRUSH: Brush = softUnitRadialBrush(Color(0xFFDDF1B8).copy(alpha = 0.50f))
private val FOOTHILL_FOREST_WASH_BRUSH: Brush = softUnitRadialBrush(Color(0xFFC2E69A).copy(alpha = 0.42f))
private val COASTAL_DUNE_WASH_BRUSH: Brush = softUnitRadialBrush(Color(0xFFF3E5C2).copy(alpha = 0.44f))
private val TURF_HALO_WASH_BRUSH: Brush = softUnitRadialBrush(Color(0xFFCCEAA5).copy(alpha = 0.52f))

private fun softUnitRadialBrush(centerColor: Color): Brush = Brush.radialGradient(
    0.0f to centerColor,
    0.38f to centerColor.copy(alpha = centerColor.alpha * 0.58f),
    0.72f to centerColor.copy(alpha = centerColor.alpha * 0.20f),
    1.0f to centerColor.copy(alpha = 0f),
    center = Offset.Zero,
    radius = 1.0f,
)

/**
 * Paints a soft feathered radial watercolor wash using a pre-cached unit-radius [Brush]
 * so panning/zooming allocates zero Shader objects per frame.
 */
internal fun DrawScope.drawSoftWatercolorWash(
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    unitBrush: Brush,
) {
    if (rx <= 0f || ry <= 0f) return
    withTransform({
        translate(cx, cy)
        scale(scaleX = rx, scaleY = ry, pivot = Offset.Zero)
    }) {
        drawCircle(
            brush = unitBrush,
            radius = 1.0f,
            center = Offset.Zero,
        )
    }
}

/**
 * Soft watercolor ground zones and landmark turf grounding patches in SVG world space
 * (clipped inside Hokkaido mainland) so landmarks, trees, and rivers fuse into one hand-drawn sheet.
 */
internal fun DrawScope.drawPrototypeCorridorGroundWashes(
    landmarks: List<RoadsideLandmark>,
    worldScaleFactor: Float,
    viewportWorld: Rect,
    zoomScale: Float,
) {
    val corridorWashes = listOf(
        // Coastal sand-meadow belt (Isoya -> Rankoshi -> Raiden)
        Triple(Offset(161.6f, 249.2f), Size(6.2f, 8.0f), COASTAL_DUNE_WASH_BRUSH),
        Triple(Offset(165.0f, 243.8f), Size(6.4f, 5.8f), COASTAL_DUNE_WASH_BRUSH),
        // Shiribetsu River alluvial meadow valley
        Triple(Offset(164.8f, 248.8f), Size(8.5f, 6.2f), VALLEY_MEADOW_WASH_BRUSH),
        Triple(Offset(171.5f, 251.8f), Size(13.0f, 7.5f), VALLEY_MEADOW_WASH_BRUSH),
        Triple(Offset(183.0f, 252.2f), Size(17.0f, 9.2f), VALLEY_MEADOW_WASH_BRUSH),
        // Niseko - Raiden - Mt. Yotei wooded upland belt
        Triple(Offset(170.2f, 245.4f), Size(13.5f, 8.8f), FOOTHILL_FOREST_WASH_BRUSH),
        Triple(Offset(178.8f, 247.0f), Size(17.0f, 10.5f), FOOTHILL_FOREST_WASH_BRUSH),
        Triple(Offset(191.0f, 251.8f), Size(17.5f, 12.2f), FOOTHILL_FOREST_WASH_BRUSH),
    )
    for ((center, sz, brush) in corridorWashes) {
        drawSoftWatercolorWash(
            cx = center.x,
            cy = center.y,
            rx = sz.width * 0.5f,
            ry = sz.height * 0.5f,
            unitBrush = brush,
        )
    }

    if (zoomScale < 0.14f) return

    // 2. Soft feathered turf grounding halos beneath terrestrial corridor landmarks & trees
    val padSvg = 1.6f
    val vLeftSvg = viewportWorld.left / worldScaleFactor - padSvg
    val vTopSvg = viewportWorld.top / worldScaleFactor - padSvg
    val vRightSvg = viewportWorld.right / worldScaleFactor + padSvg
    val vBottomSvg = viewportWorld.bottom / worldScaleFactor + padSvg

    val zoomComp = if (zoomScale < 1.0f) zoomScale.coerceIn(0.14f, 1.0f).pow(-0.35f) else 1.0f

    for ((idx, prop) in RANKOSHI_YOTEI_CORRIDOR_PROPS.withIndex()) {
        if (!prop.kind.hasTurfPatch || zoomScale < prop.kind.minZoom) continue
        if (zoomScale < 0.36f && idx % 2 != 0) continue
        if (prop.x !in vLeftSvg..vRightSvg || prop.y !in vTopSvg..vBottomSvg) continue
        val rx = (prop.kind.baseWidthDp * 0.54f * zoomComp) / HokkaidoBoardTrack.WORLD_SCALE
        val ry = (prop.kind.baseHeightDp * 0.22f * zoomComp) / HokkaidoBoardTrack.WORLD_SCALE
        val cy = prop.y + (prop.kind.baseHeightDp * 0.32f * zoomComp) / HokkaidoBoardTrack.WORLD_SCALE
        drawSoftWatercolorWash(cx = prop.x, cy = cy, rx = rx, ry = ry, unitBrush = TURF_HALO_WASH_BRUSH)
    }

    val lmComp = if (zoomScale < 1.0f) zoomScale.coerceIn(0.14f, 1.0f).pow(-0.55f) else 1.0f
    for (lm in landmarks) {
        if (lm.x !in 158.0f..195.0f || lm.y !in 237.0f..257.0f) continue
        if (lm.x !in vLeftSvg..vRightSvg || lm.y !in vTopSvg..vBottomSvg) continue
        if (lm.id in OFFSHORE_CORRIDOR_LANDMARK_IDS) continue
        val rx = (lm.type.baseDisplayWidthDp * lm.scale * 0.52f * lmComp) / HokkaidoBoardTrack.WORLD_SCALE
        val ry = (lm.type.baseDisplayHeightDp * lm.scale * 0.20f * lmComp) / HokkaidoBoardTrack.WORLD_SCALE
        val cy = lm.y + (lm.type.baseDisplayHeightDp * lm.scale * 0.34f * lmComp) / HokkaidoBoardTrack.WORLD_SCALE
        drawSoftWatercolorWash(cx = lm.x, cy = cy, rx = rx, ry = ry, unitBrush = TURF_HALO_WASH_BRUSH)
    }
}

private val OFFSHORE_CORRIDOR_LANDMARK_IDS = setOf(
    "suttsu_hokke_fishing_boat",
    "suttsu_north_sea_breeze_yacht",
    "suttsu_isoya_kelp_sea_ledge",
    "rankoshi_minato_seagull_breakwater",
    "raiden_sea_cliff_kayakers",
    "raiden_coast_sword_rock",
    "iwanai_squid_jigging_lamps",
)

/**
 * Draws Trial-C style outline-free twin wavy cyan-white water ripples across the Sea of Japan
 * so the ocean background shares the exact same illustrator pen as coastal landmarks.
 */
internal fun DrawScope.drawPrototypeOceanWavelets(
    worldScaleFactor: Float,
    viewportWorld: Rect,
    zoomScale: Float,
    scratchPath: Path,
) {
    if (zoomScale < 0.14f) return
    val comp = if (zoomScale < 1.0f) zoomScale.coerceIn(0.16f, 1.0f).pow(-0.35f) else 1.0f
    val pad = 80.dp.toPx() * comp
    val waveHalfW = 22.dp.toPx() * comp
    val waveAmp = 3.2.dp.toPx() * comp
    val rowGap = 5.5.dp.toPx() * comp
    val cyanStroke = Stroke(width = 2.0.dp.toPx() * comp, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val foamStroke = Stroke(width = 1.2.dp.toPx() * comp, cap = StrokeCap.Round, join = StrokeJoin.Round)

    val cyanWave = Color(0xFF39C8F6).copy(alpha = 0.75f)
    val whiteFoam = Color(0xFFE6FAFF).copy(alpha = 0.85f)

    for ((wxSvg, wySvg) in CORRIDOR_OCEAN_WAVELETS) {
        val cx = wxSvg * worldScaleFactor
        val cy = wySvg * worldScaleFactor
        if (cx < viewportWorld.left - pad || cx > viewportWorld.right + pad ||
            cy < viewportWorld.top - pad || cy > viewportWorld.bottom + pad
        ) {
            continue
        }
        for (row in 0..1) {
            val scaleRow = if (row == 0) 1.0f else 0.72f
            val hw = waveHalfW * scaleRow
            val ox = cx + (if (row == 0) 0f else 4.dp.toPx() * comp)
            val oy = cy + row * rowGap
            scratchPath.reset()
            scratchPath.moveTo(ox - hw, oy)
            scratchPath.quadraticTo(ox - hw * 0.5f, oy - waveAmp, ox, oy)
            scratchPath.quadraticTo(ox + hw * 0.5f, oy + waveAmp, ox + hw, oy)
            drawPath(path = scratchPath, color = cyanWave, style = cyanStroke)
            scratchPath.reset()
            scratchPath.moveTo(ox - hw * 0.85f, oy - 0.8.dp.toPx() * comp)
            scratchPath.quadraticTo(ox - hw * 0.45f, oy - waveAmp - 0.6.dp.toPx() * comp, ox, oy - 0.6.dp.toPx() * comp)
            drawPath(path = scratchPath, color = whiteFoam, style = foamStroke)
        }
    }
}

/**
 * Draws illustrated vermilion-railed timber/stone picture-map bridges wherever TRAVEL_ROUTE
 * crosses the prototype rivers (Shiribetsu River at Rankoshi, Ishikari River at Sapporo Ohashi).
 */
internal fun DrawScope.drawPrototypeRiverBridges(
    worldScaleFactor: Float,
    viewportWorld: Rect,
    zoomScale: Float,
    scratchPath: Path,
) {
    if (zoomScale < 0.08f) return
    val pad = 120.dp.toPx()
    val inkColor = Color(0xFF23282E)
    val deckColor = Color(0xFFFFF0CE)
    val plankColor = Color(0xFFD5AD78)
    val railFillColor = Color(0xFFEE5342)
    val abutmentColor = Color(0xFFD5DCE0)

    val deckWidth = 13.5.dp.toPx()
    val railOffset = 8.2.dp.toPx()
    val inkWidth = 1.6.dp.toPx()

    for (br in PROTOTYPE_RIVER_BRIDGES) {
        val x0 = br.startX * worldScaleFactor
        val y0 = br.startY * worldScaleFactor
        val x1 = br.endX * worldScaleFactor
        val y1 = br.endY * worldScaleFactor
        val minX = minOf(x0, x1) - pad
        val maxX = maxOf(x0, x1) + pad
        val minY = minOf(y0, y1) - pad
        val maxY = maxOf(y0, y1) + pad
        if (maxX < viewportWorld.left || minX > viewportWorld.right ||
            maxY < viewportWorld.top || minY > viewportWorld.bottom
        ) {
            continue
        }

        val dx = x1 - x0
        val dy = y1 - y0
        val spanLen = hypot(dx, dy).coerceAtLeast(1f)
        val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()

        withTransform({
            translate(x0, y0)
            rotate(degrees = angleDeg, pivot = Offset.Zero)
        }) {
            // 1. Stone bank abutments on both ends
            val abutW = 6.5.dp.toPx()
            val abutH = 22.dp.toPx()
            for (ax in listOf(-abutW * 0.55f, spanLen - abutW * 0.45f)) {
                drawRect(
                    color = abutmentColor,
                    topLeft = Offset(ax, -abutH * 0.5f),
                    size = Size(abutW, abutH),
                )
                drawRect(
                    color = inkColor,
                    topLeft = Offset(ax, -abutH * 0.5f),
                    size = Size(abutW, abutH),
                    style = Stroke(width = inkWidth),
                )
            }

            // 2. Warm bridge deck surface + transverse plank lines
            drawLine(
                color = inkColor,
                start = Offset(0f, 0f),
                end = Offset(spanLen, 0f),
                strokeWidth = deckWidth + inkWidth * 2f,
                cap = StrokeCap.Butt,
            )
            drawLine(
                color = deckColor,
                start = Offset(0f, 0f),
                end = Offset(spanLen, 0f),
                strokeWidth = deckWidth,
                cap = StrokeCap.Butt,
            )

            val plankStep = 6.5.dp.toPx()
            val plankCount = (spanLen / plankStep).toInt()
            for (p in 1 until plankCount) {
                val px = p * plankStep
                drawLine(
                    color = plankColor,
                    start = Offset(px, -deckWidth * 0.46f),
                    end = Offset(px, deckWidth * 0.46f),
                    strokeWidth = 1.1.dp.toPx(),
                )
            }

            // 3. Vermilion-red bridge railings + vertical posts with fineliner ink outlines on both sides
            for (side in listOf(-1f, 1f)) {
                val ry = side * railOffset
                drawLine(
                    color = inkColor,
                    start = Offset(-1.dp.toPx(), ry),
                    end = Offset(spanLen + 1.dp.toPx(), ry),
                    strokeWidth = 5.0.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = railFillColor,
                    start = Offset(-1.dp.toPx(), ry),
                    end = Offset(spanLen + 1.dp.toPx(), ry),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round,
                )

                val postCount = (spanLen / (13.dp.toPx())).toInt().coerceAtLeast(3)
                for (i in 0..postCount) {
                    val px = spanLen * (i / postCount.toFloat())
                    drawCircle(
                        color = inkColor,
                        radius = 2.7.dp.toPx(),
                        center = Offset(px, ry),
                    )
                    drawCircle(
                        color = railFillColor,
                        radius = 1.6.dp.toPx(),
                        center = Offset(px, ry),
                    )
                }
            }
        }
    }
    scratchPath.reset()
}

/**
 * Draws Trial-C style illustrated background mountains, wooded foothills, birch & Ezo spruce groves,
 * roadside wildflowers, and offshore coastal reefs with 3-tier scale hierarchy and multi-zoom LOD.
 */
internal fun DrawScope.drawPrototypePictureMapScenery(
    getBitmap: (Int) -> ImageBitmap?,
    worldScaleFactor: Float,
    viewportWorld: Rect,
    zoomScale: Float,
) {
    val maxPad = if (zoomScale < 0.12f) {
        (72.dp.toPx() / zoomScale.coerceAtLeast(0.015f))
    } else {
        300.dp.toPx() * zoomScale.coerceIn(0.12f, 1.0f).pow(-0.52f)
    }
    val vLeft = viewportWorld.left - maxPad
    val vTop = viewportWorld.top - maxPad
    val vRight = viewportWorld.right + maxPad
    val vBottom = viewportWorld.bottom + maxPad

    for ((index, prop) in ALL_PICTURE_SCENERY_PROPS.withIndex()) {
        if (prop.overviewOnly && zoomScale >= 0.06f) continue
        if (zoomScale < prop.kind.minZoom) continue

        // Smooth 3-stage density thinning for trees at regional zooms so forests stay lush yet airy
        val isTree = prop.kind == PictureSceneryKind.BIRCH_CLUSTER ||
            prop.kind == PictureSceneryKind.EZOMATSU_CONIFERS
        if (isTree) {
            if (zoomScale < 0.16f && index % 4 != 0) continue
            if (zoomScale in 0.16f..0.36f && index % 2 != 0) continue
        }

        val cx = prop.x * worldScaleFactor
        val cy = prop.y * worldScaleFactor
        if (cx !in vLeft..vRight || cy !in vTop..vBottom) continue

        val bitmap = getBitmap(prop.kind.drawableResId) ?: continue

        val (wPx, hPx) = if (zoomScale < 0.10f &&
            (prop.kind == PictureSceneryKind.NISEKO_RANGE || prop.kind == PictureSceneryKind.MT_YOTEI_OVERVIEW)
        ) {
            val overviewW = (54.dp.toPx() * prop.scale) / zoomScale.coerceAtLeast(0.018f)
            val aspect = prop.kind.baseHeightDp / prop.kind.baseWidthDp
            overviewW to (overviewW * aspect)
        } else {
            val comp = if (zoomScale < 1.0f) {
                zoomScale.coerceIn(0.08f, 1.0f).pow(prop.kind.zoomExponent)
            } else {
                1.0f
            }
            val w = prop.kind.baseWidthDp.dp.toPx() * prop.scale * comp
            val h = prop.kind.baseHeightDp.dp.toPx() * prop.scale * comp
            w to h
        }

        val dstOffset = IntOffset(
            x = (cx - wPx * 0.5f).roundToInt(),
            y = (cy - hPx * 0.5f).roundToInt(),
        )
        val dstSize = IntSize(
            width = wPx.roundToInt().coerceAtLeast(1),
            height = hPx.roundToInt().coerceAtLeast(1),
        )

        if (prop.flipX) {
            withTransform({
                scale(scaleX = -1f, scaleY = 1f, pivot = Offset(cx, cy))
            }) {
                drawImage(image = bitmap, dstOffset = dstOffset, dstSize = dstSize)
            }
        } else {
            drawImage(image = bitmap, dstOffset = dstOffset, dstSize = dstSize)
        }
    }
}
