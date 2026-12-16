package com.aidomari.app.ui.sugoroku

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

private data class MountainSpec(
    val cx: Float,
    val cy: Float,
    val width: Float,
    val height: Float,
    val hasSnowCap: Boolean = false,
    val snowDepth: Float = 0.34f,
    val peakOffsetFrac: Float = 0.0f,
    val isBackgroundLayer: Boolean = false,
    val treeCount: Int = 5,
)

private val MapMountainOutline = Color(0xFF365440)
private val SunlitSlopeFront = Color(0xFF9BE662)
private val ShadedSlopeFront = Color(0xFF72C058)
private val SunlitSlopeBack = Color(0xFFB3EA83)
private val ShadedSlopeBack = Color(0xFF8CD170)
private val SnowCrownWhite = Color(0xFFFFFFFF)
private val SnowCrownIce = Color(0xFFD7EFFA)
private val FoothillTreeBright = Color(0xFF63BA53)
private val FoothillTreeDark = Color(0xFF4BA046)

/**
 * Prototype (#116): Renders layered picture-map mountains for key ranges
 * (Mt. Yotei, Niseko Range, Sapporo/Teine Mountains, Shokanbetsu Range, Daisetsuzan).
 */
internal fun DrawScope.drawPrototypePictureMapMountains(
    worldScaleFactor: Float,
    zoomScale: Float,
) {
    // Keep stroke readable when zoomed out, crisp and subordinate to roads when zoomed in
    val outlineWidth = (1.35.dp.toPx() / zoomScale.coerceIn(0.06f, 0.95f)) / worldScaleFactor
    val outlineStroke = Stroke(width = outlineWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val ridgeStroke = Stroke(width = outlineWidth * 0.78f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val treeOutlineStroke = Stroke(width = outlineWidth * 0.72f, cap = StrokeCap.Round, join = StrokeJoin.Round)

    val mountainRanges = listOf(
        // Daisetsuzan back ridges (Ishikari headwaters)
        MountainSpec(cx = 319.0f, cy = 169.5f, width = 15.0f, height = 9.5f, hasSnowCap = true, snowDepth = 0.36f, peakOffsetFrac = -0.05f, isBackgroundLayer = true, treeCount = 0),
        MountainSpec(cx = 329.5f, cy = 175.0f, width = 14.0f, height = 9.0f, hasSnowCap = true, snowDepth = 0.32f, peakOffsetFrac = 0.04f, isBackgroundLayer = true, treeCount = 0),
        MountainSpec(cx = 301.5f, cy = 177.0f, width = 12.5f, height = 7.8f, hasSnowCap = false, peakOffsetFrac = -0.04f, isBackgroundLayer = true, treeCount = 4),
        // Daisetsuzan front hero massifs (Asahidake, Ishikaridake, Tokachidake)
        MountainSpec(cx = 312.5f, cy = 178.5f, width = 18.0f, height = 11.8f, hasSnowCap = true, snowDepth = 0.38f, peakOffsetFrac = -0.03f, treeCount = 6),
        MountainSpec(cx = 324.5f, cy = 184.5f, width = 15.5f, height = 10.0f, hasSnowCap = true, snowDepth = 0.33f, peakOffsetFrac = 0.05f, treeCount = 5),
        MountainSpec(cx = 305.0f, cy = 191.5f, width = 14.5f, height = 9.2f, hasSnowCap = true, snowDepth = 0.34f, peakOffsetFrac = -0.04f, treeCount = 5),
        MountainSpec(cx = 292.5f, cy = 184.5f, width = 11.5f, height = 7.0f, hasSnowCap = false, peakOffsetFrac = 0.02f, treeCount = 4),

        // Shokanbetsu Range (east of Mashike / Ofuyu, west of Takikawa)
        MountainSpec(cx = 247.5f, cy = 173.5f, width = 12.0f, height = 7.5f, hasSnowCap = false, peakOffsetFrac = -0.05f, isBackgroundLayer = true, treeCount = 4),
        MountainSpec(cx = 256.5f, cy = 175.5f, width = 12.5f, height = 7.8f, hasSnowCap = false, peakOffsetFrac = 0.06f, isBackgroundLayer = true, treeCount = 4),
        MountainSpec(cx = 252.0f, cy = 178.5f, width = 15.5f, height = 9.8f, hasSnowCap = true, snowDepth = 0.30f, peakOffsetFrac = 0.0f, treeCount = 5),

        // Sapporo / Teine / Jozankei Mountains (flanking Toyohira headwaters, south of Sapporo)
        MountainSpec(cx = 207.2f, cy = 231.0f, width = 9.2f, height = 5.8f, hasSnowCap = false, peakOffsetFrac = -0.04f, isBackgroundLayer = true, treeCount = 4),
        MountainSpec(cx = 205.5f, cy = 238.5f, width = 10.5f, height = 6.4f, hasSnowCap = false, peakOffsetFrac = 0.05f, treeCount = 4),
        MountainSpec(cx = 205.8f, cy = 246.8f, width = 11.5f, height = 7.0f, hasSnowCap = false, peakOffsetFrac = -0.03f, treeCount = 5),

        // Niseko Range (north/west of Shiribetsu River)
        MountainSpec(cx = 172.2f, cy = 250.2f, width = 9.8f, height = 6.0f, hasSnowCap = false, peakOffsetFrac = -0.05f, isBackgroundLayer = true, treeCount = 4),
        MountainSpec(cx = 178.5f, cy = 252.2f, width = 12.0f, height = 7.4f, hasSnowCap = false, peakOffsetFrac = 0.03f, treeCount = 5),

        // Mt. Yotei (Ezo Fuji) - grand iconic snow-capped volcanic cone south of Shiribetsu River
        MountainSpec(cx = 189.2f, cy = 253.8f, width = 15.0f, height = 9.6f, hasSnowCap = true, snowDepth = 0.37f, peakOffsetFrac = 0.0f, treeCount = 6),
    )

    val path = Path()
    for (m in mountainRanges) {
        drawIllustratedMountain(
            spec = m,
            scratchPath = path,
            outlineStroke = outlineStroke,
            ridgeStroke = ridgeStroke,
            treeOutlineStroke = treeOutlineStroke,
        )
    }
}

private fun DrawScope.drawIllustratedMountain(
    spec: MountainSpec,
    scratchPath: Path,
    outlineStroke: Stroke,
    ridgeStroke: Stroke,
    treeOutlineStroke: Stroke,
) {
    val halfW = spec.width * 0.5f
    val peakX = spec.cx + spec.width * spec.peakOffsetFrac
    val peakY = spec.cy - spec.height
    val baseY = spec.cy
    val leftX = spec.cx - halfW
    val rightX = spec.cx + halfW

    val sunlitColor = if (spec.isBackgroundLayer) SunlitSlopeBack else SunlitSlopeFront
    val shadedColor = if (spec.isBackgroundLayer) ShadedSlopeBack else ShadedSlopeFront

    // Slight undulating foothill curve so the base never sits like a cut ruler
    val midBaseX = spec.cx + spec.width * 0.04f
    val midBaseY = baseY + spec.height * 0.09f

    // 1. Shaded right flank + full body fill
    scratchPath.reset()
    scratchPath.moveTo(leftX, baseY - spec.height * 0.03f)
    scratchPath.quadraticTo(
        spec.cx - halfW * 0.35f,
        peakY + spec.height * 0.42f,
        peakX,
        peakY,
    )
    scratchPath.quadraticTo(
        spec.cx + halfW * 0.35f,
        peakY + spec.height * 0.42f,
        rightX,
        baseY - spec.height * 0.03f,
    )
    scratchPath.quadraticTo(
        spec.cx + halfW * 0.52f,
        baseY + spec.height * 0.11f,
        midBaseX,
        midBaseY,
    )
    scratchPath.quadraticTo(
        spec.cx - halfW * 0.52f,
        baseY + spec.height * 0.11f,
        leftX,
        baseY - spec.height * 0.03f,
    )
    scratchPath.close()
    drawPath(path = scratchPath, color = shadedColor)

    // 2. Sunlit left facet separated cleanly by central curved ridge spine
    val spineMidX = peakX + spec.width * 0.05f
    val spineMidY = peakY + spec.height * 0.55f
    scratchPath.reset()
    scratchPath.moveTo(leftX, baseY - spec.height * 0.03f)
    scratchPath.quadraticTo(
        spec.cx - halfW * 0.35f,
        peakY + spec.height * 0.42f,
        peakX,
        peakY,
    )
    scratchPath.quadraticTo(
        spineMidX,
        spineMidY,
        midBaseX,
        midBaseY,
    )
    scratchPath.quadraticTo(
        spec.cx - halfW * 0.52f,
        baseY + spec.height * 0.11f,
        leftX,
        baseY - spec.height * 0.03f,
    )
    scratchPath.close()
    drawPath(path = scratchPath, color = sunlitColor)

    // 3. Optional jagged snow cap with left white / right cool-ice split
    if (spec.hasSnowCap) {
        val sd = spec.snowDepth
        val snowLx = peakX + (leftX - peakX) * sd * 0.85f
        val snowLy = peakY + spec.height * sd * 0.92f
        val snowRx = peakX + (rightX - peakX) * sd * 0.85f
        val snowRy = peakY + spec.height * sd * 0.92f
        val notch1X = peakX - (peakX - snowLx) * 0.35f
        val notch1Y = snowLy + spec.height * 0.08f
        val ridgeMidX = peakX + spec.width * 0.02f
        val ridgeMidY = snowLy - spec.height * 0.03f
        val notch2X = peakX + (snowRx - peakX) * 0.45f
        val notch2Y = snowRy + spec.height * 0.07f

        // Right snow ice half
        scratchPath.reset()
        scratchPath.moveTo(peakX, peakY)
        scratchPath.lineTo(snowRx, snowRy)
        scratchPath.lineTo(notch2X, notch2Y)
        scratchPath.lineTo(ridgeMidX, ridgeMidY)
        scratchPath.close()
        drawPath(path = scratchPath, color = SnowCrownIce)

        // Left bright white snow half
        scratchPath.reset()
        scratchPath.moveTo(peakX, peakY)
        scratchPath.lineTo(ridgeMidX, ridgeMidY)
        scratchPath.lineTo(notch1X, notch1Y)
        scratchPath.lineTo(snowLx, snowLy)
        scratchPath.close()
        drawPath(path = scratchPath, color = SnowCrownWhite)

        // Crisp snowline zigzag ink border
        scratchPath.reset()
        scratchPath.moveTo(snowLx, snowLy)
        scratchPath.lineTo(notch1X, notch1Y)
        scratchPath.lineTo(ridgeMidX, ridgeMidY)
        scratchPath.lineTo(notch2X, notch2Y)
        scratchPath.lineTo(snowRx, snowRy)
        drawPath(path = scratchPath, color = MapMountainOutline, style = ridgeStroke)
    }

    // 4. Outer silhouette & inner ridgeline ink contour
    scratchPath.reset()
    scratchPath.moveTo(leftX, baseY - spec.height * 0.03f)
    scratchPath.quadraticTo(
        spec.cx - halfW * 0.35f,
        peakY + spec.height * 0.42f,
        peakX,
        peakY,
    )
    scratchPath.quadraticTo(
        spec.cx + halfW * 0.35f,
        peakY + spec.height * 0.42f,
        rightX,
        baseY - spec.height * 0.03f,
    )
    scratchPath.quadraticTo(
        spec.cx + halfW * 0.52f,
        baseY + spec.height * 0.11f,
        midBaseX,
        midBaseY,
    )
    scratchPath.quadraticTo(
        spec.cx - halfW * 0.52f,
        baseY + spec.height * 0.11f,
        leftX,
        baseY - spec.height * 0.03f,
    )
    drawPath(path = scratchPath, color = MapMountainOutline, style = outlineStroke)

    scratchPath.reset()
    scratchPath.moveTo(peakX, peakY)
    scratchPath.quadraticTo(spineMidX, spineMidY, midBaseX, midBaseY)
    drawPath(path = scratchPath, color = MapMountainOutline, style = ridgeStroke)

    // 5. Scalloped foothill forest tree puffs anchoring base cleanly (2-pass outline + fill for unified canopy)
    if (spec.treeCount > 0) {
        val span = spec.width * 0.72f
        val startTx = spec.cx - span * 0.5f
        val puffStrokePad = treeOutlineStroke.width * 0.85f
        for (i in 0 until spec.treeCount) {
            val f = if (spec.treeCount == 1) 0.5f else i / (spec.treeCount - 1).toFloat()
            val tx = startTx + span * f
            val ty = baseY + spec.height * (if (i % 2 == 0) 0.06f else 0.01f)
            val tr = spec.height * (if (i % 2 == 0) 0.16f else 0.13f)
            drawCircle(color = MapMountainOutline, radius = tr + puffStrokePad, center = Offset(tx, ty))
        }
        for (i in 0 until spec.treeCount) {
            val f = if (spec.treeCount == 1) 0.5f else i / (spec.treeCount - 1).toFloat()
            val tx = startTx + span * f
            val ty = baseY + spec.height * (if (i % 2 == 0) 0.06f else 0.01f)
            val tr = spec.height * (if (i % 2 == 0) 0.16f else 0.13f)
            val treeColor = if (i % 2 == 0) FoothillTreeBright else FoothillTreeDark
            drawCircle(color = treeColor, radius = tr, center = Offset(tx, ty))
        }
    }
}
