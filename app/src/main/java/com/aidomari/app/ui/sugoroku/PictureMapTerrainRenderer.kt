package com.aidomari.app.ui.sugoroku

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow

internal data class PictureTerrainZone(
    val name: String,
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float,
    val layers: Map<String, Path>,
) {
    fun intersectsSvg(rect: Rect): Boolean =
        maxX >= rect.left && minX <= rect.right && maxY >= rect.top && minY <= rect.bottom
}

internal object PictureTerrainRepository {
    @Volatile
    private var cachedZones: List<PictureTerrainZone>? = null

    fun getZones(context: Context? = null): List<PictureTerrainZone> {
        cachedZones?.let { return it }
        val stream: InputStream? = try {
            context?.assets?.open("picture_terrain_zones.bin")
                ?: javaClass.classLoader?.getResourceAsStream("assets/picture_terrain_zones.bin")
                ?: javaClass.classLoader?.getResourceAsStream("picture_terrain_zones.bin")
        } catch (_: Exception) {
            null
        }
        val parsed = stream?.use { parseBinary(it) }.orEmpty()
        if (parsed.isNotEmpty()) {
            cachedZones = parsed
        }
        return parsed
    }

    private fun parseBinary(inputStream: InputStream): List<PictureTerrainZone> {
        val bytes = inputStream.readBytes()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bytes.size < 10) return emptyList()
        val magic = ByteArray(8)
        buf.get(magic)
        if (String(magic, Charsets.UTF_8) != "PKTERR01") return emptyList()

        val numZones = buf.short.toInt() and 0xFFFF
        val zones = ArrayList<PictureTerrainZone>(numZones)
        for (z in 0 until numZones) {
            val nLen = buf.get().toInt() and 0xFF
            val nBytes = ByteArray(nLen)
            buf.get(nBytes)
            val zoneName = String(nBytes, Charsets.UTF_8)
            val minX = buf.float
            val minY = buf.float
            val maxX = buf.float
            val maxY = buf.float
            val numLayers = buf.short.toInt() and 0xFFFF
            val layerMap = HashMap<String, Path>(numLayers)
            for (l in 0 until numLayers) {
                val lLen = buf.get().toInt() and 0xFF
                val lBytes = ByteArray(lLen)
                buf.get(lBytes)
                val layerId = String(lBytes, Charsets.UTF_8)
                val numOps = buf.int
                val path = Path()
                for (op in 0 until numOps) {
                    when (buf.get().toInt() and 0xFF) {
                        0 -> path.moveTo(buf.float, buf.float)
                        1 -> path.lineTo(buf.float, buf.float)
                        2 -> path.quadraticTo(buf.float, buf.float, buf.float, buf.float)
                        3 -> path.close()
                    }
                }
                layerMap[layerId] = path
            }
            zones.add(PictureTerrainZone(zoneName, minX, minY, maxX, maxY, layerMap))
        }
        return zones
    }
}

/**
 * Generates a subtle 256x256 seamless illustration paper grain tile once in memory so flat
 * digital map surfaces take on soft printed picture-book tooth compatible with Trial C art.
 */
internal fun createIllustrationPaperBrush(): ShaderBrush {
    val size = 256
    val pixels = IntArray(size * size)
    var seed = 0x51A7F913
    for (y in 0 until size) {
        for (x in 0 until size) {
            seed = seed * 1664525 + 1013904223
            val fineNoise = ((seed ushr 24) and 0xFF) - 128
            // Gentle horizontal/vertical laid-paper rib feel + speckle
            val fiberH = if ((y and 3) == 0) 6 else -2
            val fiberV = if (((x + y * 2) and 7) == 0) -5 else 2
            val delta = (fineNoise / 18) + fiberH + fiberV
            val isDarkSpeck = delta < -3
            val alpha = if (isDarkSpeck) {
                ((-delta) * 2).coerceIn(4, 16)
            } else {
                (delta * 2).coerceIn(3, 14)
            }
            val rgb = if (isDarkSpeck) {
                (alpha shl 24) or 0x544C3D
            } else {
                (alpha shl 24) or 0xFFFDF5
            }
            pixels[y * size + x] = rgb
        }
    }
    val bmp = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    val shader = ImageShader(bmp.asImageBitmap(), TileMode.Repeated, TileMode.Repeated)
    return ShaderBrush(shader)
}

private data class RiverBridgeCrossing(
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
)

private val PROTOTYPE_RIVER_BRIDGES = listOf(
    // Minato-bashi / Shiribetsu River mouth crossing (Rankoshi)
    RiverBridgeCrossing(startX = 162.495f, startY = 247.752f, endX = 162.708f, endY = 247.610f),
    // Sapporo Ohashi / Ishikari River crossing (Tobetsu - Sapporo)
    RiverBridgeCrossing(startX = 229.585f, startY = 222.078f, endX = 230.335f, endY = 221.608f),
    // Yoichi River crossing (Yoichi)
    RiverBridgeCrossing(startX = 189.420f, startY = 220.095f, endX = 189.660f, endY = 220.415f),
    // Shubuto River crossing (north of Shambedake)
    RiverBridgeCrossing(startX = 165.740f, startY = 268.938f, endX = 166.065f, endY = 268.802f),
)

// Clean soft manga-assistant daylight colors harmonized with Trial C landmarks
private val SeaShallowAqua = Color(0xFFA2E6FF).copy(alpha = 0.55f)
private val SeaFoamWhite = Color(0xFFECFAFF)
private val SeaWaveCyan = Color(0xFF39BEF5).copy(alpha = 0.72f)
private val CoastBreakwaterFill = Color(0xFFEDE8DC)

private val ElevFill18 = Color(0xFFF0F6DA)
private val ElevFill55 = Color(0xFFE0EEBC)
private val ElevFill115 = Color(0xFFCCE39B)
private val ElevFill200 = Color(0xFFB5D57D)
private val ElevFill320 = Color(0xFF9EC568)
private val ElevFill460 = Color(0xFF8AB657)
private val ContourLineInk = Color(0xFF365236).copy(alpha = 0.34f)
private val CliffRockFill = Color(0xFFDCCCAE).copy(alpha = 0.72f)
private val CliffRockInk = Color(0xFF5D5246).copy(alpha = 0.50f)
private val SlopeHatchInk = Color(0xFF314432).copy(alpha = 0.46f)

private val UrbanGroundCream = Color(0xFFF6EFE0)
private val ParkLawnGreen = Color(0xFFC5EB8F)
private val ParkBorderInk = Color(0xFF476C42).copy(alpha = 0.42f)
private val FarmlandGold = Color(0xFFF2F3C9)
private val FarmlandFurrowInk = Color(0xFF8B9952).copy(alpha = 0.34f)
private val ForestCanopyGreen = Color(0xFF84BE5B).copy(alpha = 0.38f)
private val ForestCanopyInk = Color(0xFF2F5330).copy(alpha = 0.46f)
private val ForestInnerArcInk = Color(0xFF284D28).copy(alpha = 0.56f)
private val CreekStreamBlue = Color(0xFF73C0DB).copy(alpha = 0.85f)
private val SandSpeckInk = Color(0xFF8D784E).copy(alpha = 0.42f)

private val BldgWallShadow = Color(0xFFBAC3CA)
private val BldgRoofColors = listOf(
    Color(0xFFECD2C2), // muted terracotta
    Color(0xFFCFDEE6), // muted slate blue
    Color(0xFFEDE2C7), // warm pale ochre
    Color(0xFFD6E1D0), // muted sage
)
private val BldgOutlineInk = Color(0xFF4E5860).copy(alpha = 0.42f)
private val AuxStreetBorderInk = Color(0xFF6B757D).copy(alpha = 0.36f)
private val AuxStreetFillCream = Color(0xFFFCF9EE)
private val RailSteelInk = Color(0xFF394047).copy(alpha = 0.68f)
private val RailBedInk = Color(0xFFE7E2D4)
private val TunnelShelterFill = Color(0xFFD8D1C4).copy(alpha = 0.72f)
private val TunnelPortalInk = Color(0xFF283038)

/**
 * Computes normalized SVG viewport bounds with margin so zone drawing uses crisp frustum culling.
 */
internal fun viewportSvgRect(
    viewportWorld: Rect,
    worldScaleFactor: Float,
    padSvg: Float = 0.6f,
): Rect = Rect(
    left = viewportWorld.left / worldScaleFactor - padSvg,
    top = viewportWorld.top / worldScaleFactor - padSvg,
    right = viewportWorld.right / worldScaleFactor + padSvg,
    bottom = viewportWorld.bottom / worldScaleFactor + padSvg,
)

/**
 * Layer 1A (Sea & Outer Coast): shallow aqua shelf, crisp coastal foam, Trial-C offshore waves, breakwaters.
 */
internal fun DrawScope.drawPictureTerrainSeaZones(
    zones: List<PictureTerrainZone>,
    viewportSvg: Rect,
    worldScaleFactor: Float,
    zoomScale: Float,
) {
    if (zones.isEmpty() || zoomScale < 0.08f) return
    val comp = (1.0f / zoomScale.coerceIn(0.18f, 1.4f)).pow(0.42f)
    val waveStroke = Stroke(width = (1.45.dp.toPx() * comp) / worldScaleFactor, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val bwOutlineStroke = Stroke(width = (0.95.dp.toPx() * comp) / worldScaleFactor, cap = StrokeCap.Round, join = StrokeJoin.Round)

    for (zone in zones) {
        if (!zone.intersectsSvg(viewportSvg)) continue
        zone.layers["shallow_water"]?.let { drawPath(path = it, color = SeaShallowAqua) }
        zone.layers["surf_foam"]?.let { drawPath(path = it, color = SeaFoamWhite) }
        zone.layers["ocean_waves"]?.let { drawPath(path = it, color = SeaWaveCyan, style = waveStroke) }
        zone.layers["breakwater"]?.let {
            drawPath(path = it, color = CoastBreakwaterFill)
            drawPath(path = it, color = CliffRockInk, style = bwOutlineStroke)
        }
    }
}

/**
 * Layer 1B (Inside Mainland Clip): real z=13 DEM elevation steps, mountain slope hatches & cliff crags,
 * urban ground, parks, farmlands, scalloped forests, sandy beaches, creeks.
 */
internal fun DrawScope.drawPictureTerrainLandZones(
    zones: List<PictureTerrainZone>,
    viewportSvg: Rect,
    worldScaleFactor: Float,
    zoomScale: Float,
    theme: SugorokuMapTheme,
) {
    if (zones.isEmpty() || zoomScale < 0.08f) return
    val comp = (1.0f / zoomScale.coerceIn(0.16f, 1.4f)).pow(0.42f)
    val pxPerSvg = worldScaleFactor

    val contourStroke = Stroke(width = (0.85.dp.toPx() * comp) / pxPerSvg, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val hatchStroke = Stroke(width = (0.90.dp.toPx() * comp) / pxPerSvg, cap = StrokeCap.Round)
    val cliffStroke = Stroke(width = (0.95.dp.toPx() * comp) / pxPerSvg, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val forestOutlineStroke = Stroke(width = (0.95.dp.toPx() * comp) / pxPerSvg, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val parkOutlineStroke = Stroke(width = (0.85.dp.toPx() * comp) / pxPerSvg, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val furrowStroke = Stroke(width = (0.70.dp.toPx() * comp) / pxPerSvg, cap = StrokeCap.Round)
    val creekStroke = Stroke(width = (1.55.dp.toPx() * comp) / pxPerSvg, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val sandDotStroke = Stroke(width = (1.2.dp.toPx() * comp) / pxPerSvg, cap = StrokeCap.Round)

    val elevSteps = listOf(
        "elev_18" to ElevFill18,
        "elev_55" to ElevFill55,
        "elev_115" to ElevFill115,
        "elev_200" to ElevFill200,
        "elev_320" to ElevFill320,
        "elev_460" to ElevFill460,
    )

    for (zone in zones) {
        if (!zone.intersectsSvg(viewportSvg)) continue

        // 1. Progressive elevation terraces + delicate contour lines
        for ((key, fillColor) in elevSteps) {
            zone.layers[key]?.let { p ->
                drawPath(path = p, color = fillColor)
            }
        }

        // 1b. Translucent forest canopy shade underneath contours & ridges so mountain contours read cleanly
        zone.layers["forest_fill"]?.let {
            drawPath(path = it, color = ForestCanopyGreen)
            drawPath(path = it, color = ForestCanopyInk, style = forestOutlineStroke)
        }

        for ((key, _) in elevSteps) {
            zone.layers[key]?.let { p ->
                drawPath(path = p, color = ContourLineInk, style = contourStroke)
            }
        }

        // 2. Sunny town ground & pastoral farmlands
        zone.layers["urban_ground"]?.let { drawPath(path = it, color = UrbanGroundCream) }
        zone.layers["farmland_fill"]?.let { drawPath(path = it, color = FarmlandGold) }
        zone.layers["farmland_furrows"]?.let {
            if (zoomScale >= 0.25f) {
                drawPath(path = it, color = FarmlandFurrowInk, style = furrowStroke)
            }
        }

        // 3. Parks
        zone.layers["park_fill"]?.let {
            drawPath(path = it, color = ParkLawnGreen)
            drawPath(path = it, color = ParkBorderInk, style = parkOutlineStroke)
        }

        // 4. Sandy beaches + stipple texture
        zone.layers["sand_beach"]?.let { drawPath(path = it, color = theme.beachColor) }
        zone.layers["sand_dots"]?.let {
            if (zoomScale >= 0.30f) {
                drawPath(path = it, color = SandSpeckInk, style = sandDotStroke)
            }
        }

        // 5. Steep coastal/gorge crags & coherent manga-assistant hill comb-hatches
        zone.layers["cliff_polys"]?.let {
            drawPath(path = it, color = CliffRockFill)
            drawPath(path = it, color = CliffRockInk, style = cliffStroke)
        }
        zone.layers["slope_hatches"]?.let {
            if (zoomScale >= 0.22f) {
                drawPath(path = it, color = SlopeHatchInk, style = hatchStroke)
            }
        }

        // 6. Clustered hand-drawn forest tree crown arcs over wooded hillsides
        zone.layers["forest_strokes"]?.let {
            if (zoomScale >= 0.28f) {
                drawPath(path = it, color = ForestInnerArcInk, style = forestOutlineStroke)
            }
        }

        // 7. Tributary creeks
        zone.layers["creek_lines"]?.let { drawPath(path = it, color = CreekStreamBlue, style = creekStroke) }
    }
}

/**
 * Draws extended zone river fills (e.g., Yoichi River, Shubuto/Oshamambe Rivers) seamlessly over estuaries
 * so coastal sand & shoreline ink lines never wall off a river mouth.
 */
internal fun DrawScope.drawPictureTerrainZoneRivers(
    zones: List<PictureTerrainZone>,
    viewportSvg: Rect,
    worldScaleFactor: Float,
    zoomScale: Float,
    theme: SugorokuMapTheme,
    drawBordersOnly: Boolean,
) {
    if (zones.isEmpty() || zoomScale < 0.06f) return
    val comp = (1.0f / zoomScale.coerceIn(0.16f, 1.4f)).pow(0.42f)
    val bankStroke = Stroke(width = (1.35.dp.toPx() * comp) / worldScaleFactor, join = StrokeJoin.Round)
    val beachStroke = Stroke(width = (4.2.dp.toPx() * comp) / worldScaleFactor, join = StrokeJoin.Round)

    for (zone in zones) {
        if (!zone.intersectsSvg(viewportSvg)) continue
        zone.layers["river_fill"]?.let { rpath ->
            if (drawBordersOnly) {
                drawPath(path = rpath, color = theme.beachColor, style = beachStroke)
                drawPath(path = rpath, color = theme.borderColor, style = bankStroke)
            } else {
                drawPath(path = rpath, color = theme.lakeWaterColor)
            }
        }
    }
}

/**
 * Draws urban neighborhood side-streets, quiet 2.5D OSM town building footprints,
 * and MLIT JR railway tracks inside the walkable corridor.
 */
internal fun DrawScope.drawPictureTerrainTownBlocksAndRails(
    zones: List<PictureTerrainZone>,
    viewportSvg: Rect,
    worldScaleFactor: Float,
    zoomScale: Float,
    showAuxiliaryRoads: Boolean,
) {
    if (zones.isEmpty() || zoomScale < 0.14f) return
    val comp = (1.0f / zoomScale.coerceIn(0.20f, 1.4f)).pow(0.35f)
    val pxPerSvg = worldScaleFactor

    val auxBorderStroke = Stroke(width = (4.2.dp.toPx() * comp) / pxPerSvg, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val auxFillStroke = Stroke(width = (2.8.dp.toPx() * comp) / pxPerSvg, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val bldgStroke = Stroke(width = (0.70.dp.toPx() * comp) / pxPerSvg, cap = StrokeCap.Round, join = StrokeJoin.Round)

    val railBedStroke = Stroke(width = (2.6.dp.toPx() * comp) / pxPerSvg, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val railTrackStroke = Stroke(width = (1.15.dp.toPx() * comp) / pxPerSvg, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val railTieStroke = Stroke(width = (0.85.dp.toPx() * comp) / pxPerSvg, cap = StrokeCap.Round)

    for (zone in zones) {
        if (!zone.intersectsSvg(viewportSvg)) continue

        // 1. Neighborhood side streets in towns (shown cleanly when roads are enabled)
        if (showAuxiliaryRoads) {
            zone.layers["aux_streets"]?.let { st ->
                drawPath(path = st, color = AuxStreetBorderInk, style = auxBorderStroke)
                drawPath(path = st, color = AuxStreetFillCream, style = auxFillStroke)
            }
        }

        // 2. Real OSM building footprints with subtle 2.5D south wall depth & quiet pastel roofs
        if (zoomScale >= 0.30f) {
            zone.layers["bldg_walls"]?.let { drawPath(path = it, color = BldgWallShadow) }
            for (bi in 0..3) {
                zone.layers["bldg_roof_$bi"]?.let { bp ->
                    drawPath(path = bp, color = BldgRoofColors[bi])
                    drawPath(path = bp, color = BldgOutlineInk, style = bldgStroke)
                }
            }
        }

        // 3. MLIT Railways (JR Hokkaido main lines & tramways)
        zone.layers["rail_lines"]?.let { rl ->
            drawPath(path = rl, color = RailBedInk, style = railBedStroke)
            drawPath(path = rl, color = RailSteelInk, style = railTrackStroke)
        }
        zone.layers["rail_ties"]?.let { rt ->
            if (zoomScale >= 0.32f) {
                drawPath(path = rt, color = RailSteelInk, style = railTieStroke)
            }
        }
    }
}

/**
 * Draws highway mountain tunnels, avalanche rock-shed galleries (Ofuyu),
 * and illustrated vermilion-railed timber bridges where the travel route crosses rivers.
 */
internal fun DrawScope.drawPictureTerrainRoadDetailsAndBridges(
    zones: List<PictureTerrainZone>,
    viewportSvg: Rect,
    worldScaleFactor: Float,
    viewportWorld: Rect,
    zoomScale: Float,
    scratchPath: Path,
) {
    if (zoomScale >= 0.14f) {
        val comp = (1.0f / zoomScale.coerceIn(0.20f, 1.4f)).pow(0.35f)
        val shedBorder = Stroke(width = (9.8.dp.toPx() * comp) / worldScaleFactor, cap = StrokeCap.Butt, join = StrokeJoin.Round)
        val shedInner = Stroke(width = (7.4.dp.toPx() * comp) / worldScaleFactor, cap = StrokeCap.Butt, join = StrokeJoin.Round)
        val portalStroke = Stroke(width = (1.6.dp.toPx() * comp) / worldScaleFactor, cap = StrokeCap.Round)

        scale(worldScaleFactor, worldScaleFactor, pivot = Offset.Zero) {
            for (zone in zones) {
                if (!zone.intersectsSvg(viewportSvg)) continue
                zone.layers["tunnel_arcades"]?.let { ta ->
                    drawPath(path = ta, color = TunnelPortalInk.copy(alpha = 0.55f), style = shedBorder)
                    drawPath(path = ta, color = TunnelShelterFill, style = shedInner)
                }
                zone.layers["tunnel_portals"]?.let { tp ->
                    drawPath(path = tp, color = TunnelPortalInk.copy(alpha = 0.72f), style = portalStroke)
                }
            }
        }
    }

    drawPrototypeRiverBridges(
        worldScaleFactor = worldScaleFactor,
        viewportWorld = viewportWorld,
        zoomScale = zoomScale,
        scratchPath = scratchPath,
    )
}

/**
 * Draws illustrated vermilion-railed timber/stone picture-map bridges wherever TRAVEL_ROUTE
 * crosses the prototype rivers (Shiribetsu, Ishikari/Sapporo, Yoichi, Shubuto).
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
        if (maxX < viewportWorld.left ||
            minX > viewportWorld.right ||
            maxY < viewportWorld.top ||
            minY > viewportWorld.bottom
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
