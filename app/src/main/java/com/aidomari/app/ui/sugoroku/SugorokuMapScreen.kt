package com.aidomari.app.ui.sugoroku

import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Typeface
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aidomari.app.R
import com.aidomari.app.core.debug.SugorokuDebugPreferences
import com.aidomari.app.domain.model.HighwayCategory
import com.aidomari.app.domain.model.HokkaidoAct1Route
import com.aidomari.app.domain.model.HokkaidoRoadNetwork
import com.aidomari.app.domain.model.RoadsideLandmark
import com.aidomari.app.domain.model.SugorokuNode
import com.aidomari.app.domain.model.SugorokuNodeType
import com.aidomari.app.domain.model.TravelerCompanion
import com.aidomari.app.domain.util.SugorokuWalkingCalculator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.pow
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SugorokuMapScreen(
    viewModel: SugorokuMapViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsState()
    SugorokuMapContent(
        uiState = uiState,
        onBack = onBack,
        onSelectNode = { viewModel.selectNode(it) },
        onDismissDialog = { viewModel.clearSelectedNode() },
        onDismissCelebration = { viewModel.dismissCelebration() },
        onTestCelebration = { viewModel.triggerCelebration() },
        onAddDistance = { viewModel.addDistance(it) },
        onAdvanceToNextAnchor = { viewModel.advanceToNextAnchor() },
        onResetProgress = { viewModel.resetProgress() },
        onSetSpeedMultiplier = { viewModel.setSpeedMultiplier(it) },
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SugorokuMapContent(
    uiState: SugorokuMapUiState,
    onBack: () -> Unit,
    onSelectNode: (SugorokuNode) -> Unit,
    onDismissDialog: () -> Unit,
    onDismissCelebration: () -> Unit = {},
    onTestCelebration: () -> Unit = {},
    onAddDistance: (Float) -> Unit = {},
    onAdvanceToNextAnchor: () -> Unit = {},
    onResetProgress: () -> Unit = {},
    onSetSpeedMultiplier: (Float) -> Unit = {},
    initialShowAuxiliaryRoads: Boolean = true,
    theme: SugorokuMapTheme = SugorokuMapTheme.Default,
    modifier: Modifier = Modifier,
) {
    val allNodes = HokkaidoAct1Route.nodes
    val tileCentersDp = HokkaidoBoardTrack.tileCenters
    val density = LocalDensity.current.density
    val context = LocalContext.current

    // Lazy LruCache bitmap loader for roadside landmarks so off-screen assets never decode on startup
    val companionBitmap = remember(uiState.companion.drawableResId) {
        BitmapFactory.decodeResource(context.resources, uiState.companion.drawableResId)?.asImageBitmap()
    }
    val landmarkBitmapCache = remember(context) {
        object : LruCache<Int, ImageBitmap>(64) {}
    }
    val getLandmarkBitmap: (Int) -> ImageBitmap? = remember(context, landmarkBitmapCache) {
        { resId ->
            landmarkBitmapCache.get(resId)
                ?: BitmapFactory.decodeResource(context.resources, resId)
                    ?.asImageBitmap()
                    ?.also { landmarkBitmapCache.put(resId, it) }
        }
    }
    val umigarasuFrames = remember(context) {
        listOf(
            R.drawable.sky_umigarasu_f1,
            R.drawable.sky_umigarasu_f2,
            R.drawable.sky_umigarasu_f3,
        ).mapNotNull { resId ->
            BitmapFactory.decodeResource(context.resources, resId)?.asImageBitmap()
        }
    }

    // Pre-parse official GSI Hokkaido coastline paths
    val mainlandPath = remember { PathParser().parsePathString(HokkaidoSvgPaths.MAINLAND_D).toPath() }
    val okushiriPath = remember { PathParser().parsePathString(HokkaidoSvgPaths.OKUSHIRI_D).toPath() }
    val rishiriPath = remember { PathParser().parsePathString(HokkaidoSvgPaths.RISHIRI_D).toPath() }
    val rebunPath = remember { PathParser().parsePathString(HokkaidoSvgPaths.REBUN_D).toPath() }
    val teuriPath = remember { PathParser().parsePathString(HokkaidoSvgPaths.TEURI_D).toPath() }
    val yagishiriPath = remember { PathParser().parsePathString(HokkaidoSvgPaths.YAGISHIRI_D).toPath() }
    val hokkaidoPaths = remember { listOf(mainlandPath, okushiriPath, rishiriPath, rebunPath, teuriPath, yagishiriPath) }

    // Pre-parse official MLIT Hokkaido major inland lake paths
    val lakesPath = remember {
        PathParser().parsePathString(HokkaidoSvgPaths.LAKES_D).toPath().apply {
            fillType = PathFillType.EvenOdd
        }
    }

    // Prototype (#116): Variable-width picture-map major river polygons & current sparkle lines
    val prototypeRiversFillPath = remember {
        PathParser().parsePathString(HokkaidoPictureTerrainPaths.PROTOTYPE_RIVERS_FILL_D).toPath()
    }
    val prototypeRiversFlowPath = remember {
        PathParser().parsePathString(HokkaidoPictureTerrainPaths.PROTOTYPE_RIVERS_FLOW_D).toPath()
    }

    // Pre-build spatially indexed road paths + pre-merged wide/mini-map SVG paths once
    val highDensityRoadSegments = remember(context) { HokkaidoRoadNetwork.getHighDensitySegments(context) }
    val worldScaleFactor = HokkaidoBoardTrack.WORLD_SCALE * density
    val roadPathCache = remember(highDensityRoadSegments, worldScaleFactor) {
        val grouped = HashMap<HighwayCategory, MutableList<CachedHighwayPath>>(4)
        val mergedWide = HashMap<HighwayCategory, Path>(4)
        for (cat in HighwayCategory.values()) {
            grouped[cat] = ArrayList()
            mergedWide[cat] = Path()
        }
        for (segment in highDensityRoadSegments) {
            val pts = segment.waypoints
            if (pts.isEmpty()) continue
            var svgLen = 0f
            val segPath = Path()
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            val firstX = pts[0].x * worldScaleFactor
            val firstY = pts[0].y * worldScaleFactor
            segPath.moveTo(firstX, firstY)
            minX = minOf(minX, firstX)
            minY = minOf(minY, firstY)
            maxX = maxOf(maxX, firstX)
            maxY = maxOf(maxY, firstY)
            for (i in 1 until pts.size) {
                svgLen += kotlin.math.hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
                val px = pts[i].x * worldScaleFactor
                val py = pts[i].y * worldScaleFactor
                segPath.lineTo(px, py)
                if (px < minX) minX = px
                if (py < minY) minY = py
                if (px > maxX) maxX = px
                if (py > maxY) maxY = py
            }
            val isPictureMainRoad = segment.category != HighwayCategory.PREFECTURAL_ROAD ||
                !(segment.name == "ランプ路" && svgLen < 0.08f)
            if (isPictureMainRoad) {
                val merged = mergedWide.getValue(segment.category)
                merged.moveTo(firstX, firstY)
                for (i in 1 until pts.size) {
                    merged.lineTo(pts[i].x * worldScaleFactor, pts[i].y * worldScaleFactor)
                }
            }
            grouped.getValue(segment.category).add(
                CachedHighwayPath(
                    category = segment.category,
                    path = segPath,
                    minX = minX,
                    minY = minY,
                    maxX = maxX,
                    maxY = maxY,
                    isPictureMainRoad = isPictureMainRoad,
                ),
            )
        }
        Pair(grouped, mergedWide)
    }
    val groupedHighwayPaths = roadPathCache.first
    val mergedWideHighwayPaths = roadPathCache.second

    val miniMapRoadPaths = remember(highDensityRoadSegments) {
        val nationalPath = Path()
        val scenicPath = Path()
        for (segment in highDensityRoadSegments) {
            val target = when (segment.category) {
                HighwayCategory.NATIONAL_HIGHWAY -> nationalPath
                HighwayCategory.SCENIC_ROAD -> scenicPath
                else -> continue
            }
            val pts = segment.waypoints
            if (pts.isEmpty()) continue
            target.moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) {
                target.lineTo(pts[i].x, pts[i].y)
            }
        }
        nationalPath to scenicPath
    }

    val renderCache = remember(worldScaleFactor, density) {
        SugorokuRenderCache(worldScaleFactor = worldScaleFactor, density = density)
    }
    val pictureTerrainZones = remember(context) {
        PictureTerrainRepository.getZones(context)
    }
    val illustrationPaperBrush = remember {
        createIllustrationPaperBrush()
    }
    val landmarkScratchPath = remember { Path() }
    val terrainScratchPath = remember { Path() }

    // Unified zoom scale: applied uniformly to entire canvas via withTransform
    var zoomScale by remember { mutableFloatStateOf(1.0f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var hasCenteredInitially by remember { mutableStateOf(false) }
    var isDebugScrollUnlocked by remember { mutableStateOf(false) }
    var showAuxiliaryRoads by remember(initialShowAuxiliaryRoads) {
        mutableStateOf(initialShowAuxiliaryRoads)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "北海道すごろく旅",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                        )
                        Text(
                            text = "旅路: ${SugorokuWalkingCalculator.formatDistance(uiState.totalDistanceMeters)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("SugorokuMapBackButton"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "戻る",
                        )
                    }
                },
                actions = {
                    if (com.aidomari.app.BuildConfig.DEBUG) {
                        var showSpeedMenu by remember { mutableStateOf(false) }
                        Box {
                            TextButton(
                                onClick = { showSpeedMenu = true },
                                modifier = Modifier.testTag("DebugSpeedMultiplierButton"),
                            ) {
                                Text(
                                    text = "${uiState.speedMultiplier.toInt()}倍速",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            DropdownMenu(
                                expanded = showSpeedMenu,
                                onDismissRequest = { showSpeedMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("🎉 到着演出テスト") },
                                    onClick = {
                                        onTestCelebration()
                                        showSpeedMenu = false
                                    },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(if (showAuxiliaryRoads) "補助道路を隠す" else "補助道路を表示")
                                    },
                                    onClick = {
                                        showAuxiliaryRoads = !showAuxiliaryRoads
                                        showSpeedMenu = false
                                    },
                                )
                                SugorokuDebugPreferences.AVAILABLE_SPEED_MULTIPLIERS.forEach { mult ->
                                    DropdownMenuItem(
                                        text = { Text("${mult.toInt()}倍速") },
                                        onClick = {
                                            onSetSpeedMultiplier(mult)
                                            showSpeedMenu = false
                                        },
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = { onAddDistance(500f) },
                            modifier = Modifier.testTag("DebugAdd500mButton"),
                        ) {
                            Text(
                                text = "+500m",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        IconButton(
                            onClick = onAdvanceToNextAnchor,
                            modifier = Modifier.testTag("DebugNextAnchorButton"),
                        ) {
                            Text(
                                text = "次へ",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        IconButton(
                            onClick = onResetProgress,
                            modifier = Modifier.testTag("DebugResetButton"),
                        ) {
                            Text(
                                text = "初期化",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }

                        IconButton(
                            onClick = { isDebugScrollUnlocked = !isDebugScrollUnlocked },
                            modifier = Modifier.testTag("DebugScrollLockButton"),
                        ) {
                            Text(
                                text = if (isDebugScrollUnlocked) "全域" else "制限",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isDebugScrollUnlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(theme.oceanColor), // Calm blue ocean as base backdrop
        ) {
            val containerWidth = constraints.maxWidth.toFloat()
            val containerHeight = constraints.maxHeight.toFloat()

            val currentStep = uiState.progress.currentStepIndex
            val currentNode = uiState.currentNode

            // Clamp pan offset so camera cannot scroll too far outside Hokkaido
            fun clampPan(offset: Offset, scale: Float): Offset {
                if (tileCentersDp.isEmpty()) return offset
                val (minX, maxX, minY, maxY) = if (isDebugScrollUnlocked) {
                    listOf(
                        0f,
                        HokkaidoSvgPaths.SVG_WIDTH * HokkaidoBoardTrack.WORLD_SCALE * density,
                        0f,
                        HokkaidoSvgPaths.SVG_HEIGHT * HokkaidoBoardTrack.WORLD_SCALE * density,
                    )
                } else {
                    val allowedScrollStep = (currentStep + 16).coerceAtMost(tileCentersDp.lastIndex)
                    val visiblePts = tileCentersDp.subList(0, allowedScrollStep + 1)
                    listOf(
                        visiblePts.minOf { it.x * density },
                        visiblePts.maxOf { it.x * density },
                        visiblePts.minOf { it.y * density },
                        visiblePts.maxOf { it.y * density },
                    )
                }

                val margin = if (isDebugScrollUnlocked) 400f * density else 320f
                val screenMinX = containerWidth - (maxX * scale) - margin
                val screenMaxX = -(minX * scale) + containerWidth + margin
                val screenMinY = containerHeight - (maxY * scale) - margin
                val screenMaxY = -(minY * scale) + containerHeight + margin

                val clampedX = offset.x.coerceIn(
                    minOf(screenMinX, screenMaxX),
                    maxOf(screenMinX, screenMaxX),
                )
                val clampedY = offset.y.coerceIn(
                    minOf(screenMinY, screenMaxY),
                    maxOf(screenMinY, screenMaxY),
                )
                return Offset(clampedX, clampedY)
            }

            fun centerOnPlayer() {
                val targetWorldOffset = uiState.playerWorldOffset
                val targetX = targetWorldOffset.x * worldScaleFactor * zoomScale
                val targetY = targetWorldOffset.y * worldScaleFactor * zoomScale
                val newPan = Offset(
                    x = containerWidth / 2f - targetX,
                    y = containerHeight / 2f - targetY,
                )
                panOffset = clampPan(newPan, zoomScale)
            }

            fun centerOnStep(stepIndex: Int) {
                val ptDp = tileCentersDp.getOrNull(stepIndex) ?: Offset.Zero
                val targetX = ptDp.x * density * zoomScale
                val targetY = ptDp.y * density * zoomScale
                val newPan = Offset(
                    x = containerWidth / 2f - targetX,
                    y = containerHeight / 2f - targetY,
                )
                panOffset = clampPan(newPan, zoomScale)
            }

            // Smooth zoom centered at screen pivot point (pinch centroid or screen center)
            fun zoomAt(pivot: Offset, factor: Float, panDelta: Offset = Offset.Zero) {
                val oldScale = zoomScale
                val minScale = if (isDebugScrollUnlocked) 0.003f else 0.40f
                val maxScale = 1.60f
                val newScale = (oldScale * factor).coerceIn(minScale, maxScale)
                val scaleRatio = newScale / oldScale
                val targetPan = pivot - (pivot - panOffset) * scaleRatio + panDelta
                zoomScale = newScale
                panOffset = clampPan(targetPan, newScale)
            }

            var birdPatrolCenter by remember { mutableStateOf(Offset.Unspecified) }
            var birdPhaseOffset by remember { mutableFloatStateOf(0f) }
            var birdEnterFromLeft by remember { mutableStateOf(true) }

            // Centering on initial load: waits until player progress is loaded and layout has valid dimensions
            LaunchedEffect(uiState.isProgressLoaded, containerWidth, containerHeight) {
                if (!hasCenteredInitially && uiState.isProgressLoaded && containerWidth > 0 && containerHeight > 0) {
                    centerOnPlayer()
                    val centeredWorldX = (-panOffset.x + containerWidth / 2f) / zoomScale
                    val centeredWorldY = (-panOffset.y + containerHeight / 2f) / zoomScale
                    birdPatrolCenter = Offset(
                        x = centeredWorldX - 10f * density,
                        y = centeredWorldY - 95f * density,
                    )
                    birdPhaseOffset = 0f
                    hasCenteredInitially = true
                }
            }

            // Floating breathing animation & 12s cycle read ONLY inside draw scopes (zero 60fps recomposition!)
            val infiniteTransition = rememberInfiniteTransition(label = "player_piece_anim")
            val playerFloatYState = infiniteTransition.animateFloat(
                initialValue = -3f,
                targetValue = 3f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1000),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "player_float_y",
            )
            val animPhaseState = infiniteTransition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 12000, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "living_map_phase",
            )

            val coroutineScope = rememberCoroutineScope()
            var tappedLandmark by remember { mutableStateOf<RoadsideLandmark?>(null) }
            var tapSequence by remember { mutableIntStateOf(0) }
            val tapPopAnim = remember { Animatable(0f) }

            fun triggerLandmarkTap(landmark: RoadsideLandmark) {
                tappedLandmark = landmark
                val currentSeq = ++tapSequence
                coroutineScope.launch {
                    tapPopAnim.snapTo(0f)
                    tapPopAnim.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 480),
                    )
                    tapPopAnim.snapTo(0f)
                    delay(1800)
                    if (tapSequence == currentSeq) {
                        tappedLandmark = null
                    }
                }
            }

            val visibleTrackStep = if (isDebugScrollUnlocked) {
                allNodes.lastIndex
            } else {
                (currentStep + 40).coerceAtMost(allNodes.lastIndex)
            }

            // Viewport in world coordinates for Frustum Culling & world-space Umigarasu patrol
            val viewLeft = -panOffset.x / zoomScale
            val viewTop = -panOffset.y / zoomScale
            val viewRight = (containerWidth - panOffset.x) / zoomScale
            val viewBottom = (containerHeight - panOffset.y) / zoomScale
            val viewportWorld = Rect(viewLeft, viewTop, viewRight, viewBottom)

            val activeBirdPatrolCenter = if (birdPatrolCenter == Offset.Unspecified) {
                Offset(
                    x = viewportWorld.center.x - 10f * density,
                    y = viewportWorld.center.y - 95f * density,
                )
            } else {
                birdPatrolCenter
            }

            LaunchedEffect(viewportWorld, hasCenteredInitially, containerWidth, containerHeight) {
                if (hasCenteredInitially && containerWidth > 0f && containerHeight > 0f) {
                    // Debounce while scrolling/zooming so an Umigarasu never materializes mid-screen
                    delay(900L)
                    val zoomComp = if (zoomScale < 1.0f) {
                        zoomScale.coerceIn(0.10f, 1.0f).pow(-0.55f)
                    } else {
                        1.0f
                    }
                    val offscreenPad = 210f * density * zoomComp
                    val effectivePhase = (animPhaseState.value + birdPhaseOffset).mod(1f)
                    val curBird = computeWorldUmigarasu(effectivePhase)
                    val isCenterOffscreen = birdPatrolCenter == Offset.Unspecified ||
                        birdPatrolCenter.x < viewportWorld.left - offscreenPad ||
                        birdPatrolCenter.x > viewportWorld.right + offscreenPad ||
                        birdPatrolCenter.y < viewportWorld.top - offscreenPad ||
                        birdPatrolCenter.y > viewportWorld.bottom + offscreenPad
                    val isBirdOffscreen = if (birdPatrolCenter == Offset.Unspecified) {
                        true
                    } else {
                        val bx = birdPatrolCenter.x + curBird.offsetXDp * density
                        val by = birdPatrolCenter.y + curBird.offsetYDp * density
                        bx < viewportWorld.left - offscreenPad * 0.7f ||
                            bx > viewportWorld.right + offscreenPad * 0.7f ||
                            by < viewportWorld.top - offscreenPad * 0.7f ||
                            by > viewportWorld.bottom + offscreenPad * 0.7f
                    }
                    if (isCenterOffscreen && isBirdOffscreen) {
                        val placement = computeEdgeEntryPatrolCenter(
                            viewportWorld = viewportWorld,
                            currentPhase = animPhaseState.value,
                            density = density,
                            zoomScale = zoomScale,
                            enterFromLeft = birdEnterFromLeft,
                        )
                        birdPatrolCenter = placement.patrolCenterWorld
                        birdPhaseOffset = placement.phaseOffset
                        birdEnterFromLeft = !birdEnterFromLeft
                    }
                }
            }

            // Performance-isolated layered Canvas stack:
            // static terrain/roads & tiles never redraw during 60fps landmark/bird animations.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("SugorokuCanvas")
                    .pointerInput(Unit) {
                        detectTransformGestures { centroid, pan, zoom, _ ->
                            zoomAt(centroid, zoom, pan)
                        }
                    }
                    .pointerInput(
                        tileCentersDp,
                        zoomScale,
                        panOffset,
                        currentStep,
                        isDebugScrollUnlocked,
                        uiState.roadsideLandmarks,
                    ) {
                        detectTapGestures { tapOffset ->
                            val worldX = (tapOffset.x - panOffset.x) / zoomScale
                            val worldY = (tapOffset.y - panOffset.y) / zoomScale
                            val threshold = (28.dp.toPx() / zoomScale).coerceIn(24.dp.toPx(), 72.dp.toPx())

                            val maxVisibleTrackStep = if (isDebugScrollUnlocked) {
                                allNodes.lastIndex
                            } else {
                                (currentStep + 40).coerceAtMost(allNodes.lastIndex)
                            }
                            var hitTile = false
                            for (i in 0..maxVisibleTrackStep) {
                                val ptDp = tileCentersDp[i]
                                val sx = ptDp.x * density
                                val sy = ptDp.y * density
                                val dx = worldX - sx
                                val dy = worldY - sy
                                if (dx * dx + dy * dy <= threshold * threshold) {
                                    onSelectNode(allNodes[i])
                                    hitTile = true
                                    break
                                }
                            }

                            if (!hitTile && zoomScale >= 0.06f) {
                                val zoomComp = if (zoomScale < 1.0f) {
                                    zoomScale.coerceIn(0.10f, 1.0f).pow(-0.55f)
                                } else {
                                    1.0f
                                }
                                for (landmark in uiState.roadsideLandmarks.sortedByDescending { it.y }) {
                                    val cx = landmark.x * worldScaleFactor
                                    val cy = landmark.y * worldScaleFactor
                                    val halfW = landmark.type.baseDisplayWidthDp.dp.toPx() *
                                        landmark.scale * zoomComp * 0.5f
                                    val halfH = landmark.type.baseDisplayHeightDp.dp.toPx() *
                                        landmark.scale * zoomComp * 0.5f
                                    if (worldX in (cx - halfW)..(cx + halfW) &&
                                        worldY in (cy - halfH)..(cy + halfH)
                                    ) {
                                        triggerLandmarkTap(landmark)
                                        break
                                    }
                                }
                            }
                        }
                    },
            ) {
                // Layer 1 (Static Geography + Corridor Illustrations + Town Blocks + Roads + Bridges)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    withTransform({
                        translate(panOffset.x, panOffset.y)
                        scale(zoomScale, zoomScale, Offset.Zero)
                    }) {
                        val viewportSvg = viewportSvgRect(
                            viewportWorld = viewportWorld,
                            worldScaleFactor = worldScaleFactor,
                        )
                        drawHokkaidoRealLandscape(
                            paths = hokkaidoPaths,
                            lakesPath = lakesPath,
                            prototypeRiversFillPath = prototypeRiversFillPath,
                            prototypeRiversFlowPath = prototypeRiversFlowPath,
                            pictureTerrainZones = pictureTerrainZones,
                            viewportSvg = viewportSvg,
                            renderCache = renderCache,
                            zoomScale = zoomScale,
                            theme = theme,
                        )
                        if (zoomScale >= 0.16f) {
                            val paperAlpha = ((zoomScale - 0.16f) / 0.24f).coerceIn(0f, 1f)
                            drawRect(
                                brush = illustrationPaperBrush,
                                topLeft = viewportWorld.topLeft,
                                size = viewportWorld.size,
                                alpha = paperAlpha,
                            )
                        }
                        if (pictureTerrainZones.isNotEmpty()) {
                            scale(worldScaleFactor, worldScaleFactor, pivot = Offset.Zero) {
                                drawPictureTerrainTownBlocksAndRails(
                                    zones = pictureTerrainZones,
                                    viewportSvg = viewportSvg,
                                    worldScaleFactor = worldScaleFactor,
                                    zoomScale = zoomScale,
                                    showAuxiliaryRoads = showAuxiliaryRoads,
                                )
                            }
                        }
                        drawHokkaidoRoadNetwork(
                            groupedHighwayPaths = groupedHighwayPaths,
                            mergedWideHighwayPaths = mergedWideHighwayPaths,
                            viewportWorld = viewportWorld,
                            renderCache = renderCache,
                            zoomScale = zoomScale,
                            showAuxiliaryRoads = showAuxiliaryRoads,
                            theme = theme,
                        )
                        drawPictureTerrainRoadDetailsAndBridges(
                            zones = pictureTerrainZones,
                            viewportSvg = viewportSvg,
                            worldScaleFactor = worldScaleFactor,
                            viewportWorld = viewportWorld,
                            zoomScale = zoomScale,
                            scratchPath = terrainScratchPath,
                        )
                    }
                }

                // Layer 2 (Animated Roadside Landmarks & Ambient Effects)
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("SugorokuLandmarkAnimCanvas"),
                ) {
                    withTransform({
                        translate(panOffset.x, panOffset.y)
                        scale(zoomScale, zoomScale, Offset.Zero)
                    }) {
                        drawAnimatedRoadsideLandmarks(
                            landmarks = uiState.roadsideLandmarks,
                            getBitmap = getLandmarkBitmap,
                            ropewayGondolaResId = R.drawable.landmark_ropeway_gondola,
                            worldScaleFactor = worldScaleFactor,
                            viewportWorld = viewportWorld,
                            zoomScale = zoomScale,
                            animPhase = animPhaseState.value,
                            tappedLandmarkId = tappedLandmark?.id,
                            tapPopProgress = tapPopAnim.value,
                            scratchPath = landmarkScratchPath,
                        )
                    }
                }

                // Layer 3 (Sugoroku Square Tiles): static above landmarks, invalidates on pan/zoom/step
                Canvas(modifier = Modifier.fillMaxSize()) {
                    withTransform({
                        translate(panOffset.x, panOffset.y)
                        scale(zoomScale, zoomScale, Offset.Zero)
                    }) {
                        drawSugorokuTiles(
                            nodes = allNodes,
                            tileCentersDp = tileCentersDp,
                            currentStep = currentStep,
                            visibleStepCount = visibleTrackStep + 1,
                            density = density,
                            zoomScale = zoomScale,
                            viewportWorld = viewportWorld,
                            renderCache = renderCache,
                        )
                    }
                }

                // Layer 4 (Animated Player Marker, Speech Bubbles & World-Space 1.0x Umigarasu)
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("SugorokuPlayerOverlayCanvas"),
                ) {
                    val playerFloatY = playerFloatYState.value
                    val animPhase = animPhaseState.value
                    withTransform({
                        translate(panOffset.x, panOffset.y)
                        scale(zoomScale, zoomScale, Offset.Zero)
                    }) {
                        val playerWorldOffset = uiState.playerWorldOffset
                        val curX = playerWorldOffset.x * worldScaleFactor
                        val curY = playerWorldOffset.y * worldScaleFactor

                        if (zoomScale < 0.05f) {
                            val beaconRadius = 7.dp.toPx() / zoomScale
                            val ringWidth = 2.dp.toPx() / zoomScale
                            val haloRadius = 12.dp.toPx() / zoomScale

                            drawCircle(
                                color = Color(0xFFFF9800).copy(alpha = 0.35f),
                                radius = haloRadius,
                                center = Offset(curX, curY),
                            )
                            drawCircle(
                                color = Color.White,
                                radius = beaconRadius + ringWidth,
                                center = Offset(curX, curY),
                            )
                            drawCircle(
                                color = Color(0xFFE65100),
                                radius = beaconRadius,
                                center = Offset(curX, curY),
                            )
                            drawCircle(
                                color = Color(0xFFFFF3E0),
                                radius = beaconRadius * 0.45f,
                                center = Offset(curX, curY),
                            )
                        } else {
                            drawCompanionPiece(
                                x = curX,
                                y = curY + 12.dp.toPx() + playerFloatY * 1.5f,
                                shadowY = curY + 14.dp.toPx(),
                                companionBitmap = companionBitmap,
                                companion = uiState.companion,
                            )

                            uiState.nearbyLandmark?.let { landmark ->
                                drawSpeechBubble(
                                    text = landmark.reactionDialogue,
                                    x = curX,
                                    bubbleY = curY - 26.dp.toPx() + playerFloatY * 1.5f,
                                    renderCache = renderCache,
                                )
                            }

                            tappedLandmark?.let { tapped ->
                                if (tapped.id != uiState.nearbyLandmark?.id &&
                                    tapped.type.tapPreviewDrawableResId == null
                                ) {
                                    val zoomComp = if (zoomScale < 1.0f) {
                                        zoomScale.coerceIn(0.10f, 1.0f).pow(-0.55f)
                                    } else {
                                        1.0f
                                    }
                                    val tappedCx = tapped.x * worldScaleFactor
                                    val tappedCy = tapped.y * worldScaleFactor
                                    val halfH = tapped.type.baseDisplayHeightDp.dp.toPx() *
                                        tapped.scale * zoomComp * 0.5f
                                    drawSpeechBubble(
                                        text = tapped.reactionDialogue,
                                        x = tappedCx,
                                        bubbleY = tappedCy - halfH * 0.85f,
                                        renderCache = renderCache,
                                    )
                                }
                            }
                        }

                        // Single world-space Umigarasu gliding at 1.0x map rate with shadow directly underneath
                        drawWorldSpaceUmigarasu(
                            birdFrames = umigarasuFrames,
                            patrolCenterWorld = activeBirdPatrolCenter,
                            phase = (animPhase + birdPhaseOffset).mod(1f),
                            zoomScale = zoomScale,
                        )
                    }
                }
            }

            // Top Status Bar (No spoilers: Only current location & walked steps)
            Card(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("SugorokuStatusCard"),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.MyLocation,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(18.dp)
                                    .padding(end = 4.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = currentNode.name,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Text(
                            text = if (currentNode.roadName.isNotEmpty()) {
                                "${currentNode.municipality}・${currentNode.roadName}"
                            } else {
                                "${currentNode.municipality} を旅しています"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "歩んだ道のり",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                text = SugorokuWalkingCalculator.formatDistance(uiState.totalDistanceMeters),
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }

            // Readable shop specialty spotlight popup when tapping a shop/stall landmark
            val activePreviewLandmark = tappedLandmark?.takeIf { it.type.tapPreviewDrawableResId != null }
            activePreviewLandmark?.let { shop ->
                val previewResId = shop.type.tapPreviewDrawableResId!!
                Card(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(top = 86.dp, start = 10.dp, end = 10.dp)
                        .clickable { tappedLandmark = null },
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFFFFFBF2).copy(alpha = 0.97f),
                    ),
                    border = BorderStroke(1.5.dp, Color(0xFFFFB74D)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Image(
                            painter = painterResource(id = previewResId),
                            contentDescription = shop.name,
                            modifier = Modifier.size(80.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = shop.name,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleSmall,
                                color = Color(0xFF181A1F),
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = shop.reactionDialogue,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF3A3E48),
                            )
                        }
                    }
                }
            }

            // Bottom-Left Hokkaido Overall Mini-Map
            HokkaidoMiniMap(
                currentStepIndex = currentStep,
                totalSteps = allNodes.size,
                hokkaidoPaths = hokkaidoPaths,
                lakesPath = lakesPath,
                miniMapNationalRoadPath = miniMapRoadPaths.first,
                miniMapScenicRoadPath = miniMapRoadPaths.second,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = 20.dp),
                onMiniMapClick = {
                    centerOnPlayer()
                },
            )

            // Right Bottom Controls (Re-center & Zoom adjustment)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FloatingActionButton(
                    onClick = {
                        centerOnPlayer()
                    },
                    modifier = Modifier
                        .size(46.dp)
                        .testTag("SugorokuCenterButton"),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape,
                ) {
                    Icon(
                        imageVector = Icons.Default.MyLocation,
                        contentDescription = "現在地に戻る",
                        modifier = Modifier.size(20.dp),
                    )
                }

                FloatingActionButton(
                    onClick = {
                        zoomAt(Offset(containerWidth / 2f, containerHeight / 2f), 1.20f)
                    },
                    modifier = Modifier.size(42.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    shape = CircleShape,
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "拡大",
                        modifier = Modifier.size(20.dp),
                    )
                }

                FloatingActionButton(
                    onClick = {
                        zoomAt(Offset(containerWidth / 2f, containerHeight / 2f), 1f / 1.20f)
                    },
                    modifier = Modifier.size(42.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    shape = CircleShape,
                ) {
                    Icon(
                        imageVector = Icons.Default.Remove,
                        contentDescription = "縮小",
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }

    // Step Detail Dialog when tapping any visible step
    uiState.selectedNode?.let { node ->
        val isReached = node.stepIndex <= uiState.progress.currentStepIndex
        AlertDialog(
            onDismissRequest = onDismissDialog,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val badge = when {
                        node.type == SugorokuNodeType.START_HAKODATE -> "[出発] "
                        node.type == SugorokuNodeType.GOAL_AIDOMARI -> "[終着] "
                        node.isAnchor -> "[アンカー] "
                        node.type == SugorokuNodeType.SCENIC_SPOT -> "[名所] "
                        node.type == SugorokuNodeType.TOWN_CENTER -> "[街] "
                        node.type == SugorokuNodeType.REST_AREA -> "[休憩] "
                        else -> ""
                    }
                    if (badge.isNotEmpty()) {
                        Text(
                            text = badge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.secondary,
                            fontSize = 13.sp,
                        )
                    }
                    Text(
                        text = node.name,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            text = {
                Column {
                    Text(
                        text = if (node.roadName.isNotEmpty()) {
                            "自治体: ${node.municipality} (${node.roadName})"
                        } else {
                            "自治体: ${node.municipality}"
                        },
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (isReached) "到達済み（足跡が刻まれています）" else "未踏の地（これから進む道）",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isReached) Color(0xFF2E7D32) else Color(0xFF757575),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = node.description,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissDialog) {
                    Text("閉じる")
                }
            },
        )
    }

    // Anchor Arrival Celebration Presentation (Issue #76)
    uiState.arrivalCelebrationNode?.let { node ->
        AnchorArrivalCelebrationDialog(
            node = node,
            totalDistanceMeters = uiState.totalDistanceMeters,
            onDismiss = onDismissCelebration,
        )
    }
}

internal data class CachedHighwayPath(
    val category: HighwayCategory,
    val path: Path,
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float,
    val isPictureMainRoad: Boolean = true,
)

internal fun CachedHighwayPath.intersects(rect: Rect): Boolean =
    maxX >= rect.left && minX <= rect.right && maxY >= rect.top && minY <= rect.bottom

private class SugorokuRenderCache(
    val worldScaleFactor: Float,
    val density: Float,
) {
    private val cornerRadiusWorld = 3.5f * density / worldScaleFactor
    private val coastCornerEffect = PathEffect.cornerPathEffect(cornerRadiusWorld)

    val landBeachStroke = Stroke(width = 4.6f * density / worldScaleFactor, join = StrokeJoin.Round, pathEffect = coastCornerEffect)
    val landWaveStroke = Stroke(width = 2.2f * density / worldScaleFactor, join = StrokeJoin.Round, pathEffect = coastCornerEffect)
    val landBorderStroke = Stroke(width = 1.45f * density / worldScaleFactor, join = StrokeJoin.Round, pathEffect = coastCornerEffect)

    val lakeBeachStroke = Stroke(width = 2.8f * density / worldScaleFactor, join = StrokeJoin.Round, pathEffect = coastCornerEffect)
    val lakeWaveStroke = Stroke(width = 1.3f * density / worldScaleFactor, join = StrokeJoin.Round, pathEffect = coastCornerEffect)
    val lakeBorderStroke = Stroke(width = 1.15f * density / worldScaleFactor, join = StrokeJoin.Round, pathEffect = coastCornerEffect)

    val riverBeachStroke = Stroke(width = 4.8f * density / worldScaleFactor, join = StrokeJoin.Round)
    val riverBorderStroke = Stroke(width = 1.45f * density / worldScaleFactor, join = StrokeJoin.Round)
    val riverFlowStroke = Stroke(width = 1.25f * density / worldScaleFactor, cap = StrokeCap.Round, join = StrokeJoin.Round)

    val travelTrailShoulderStroke = Stroke(width = 14.2f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val roadBorderStrokes: Map<HighwayCategory, Stroke> = mapOf(
        HighwayCategory.TRAVEL_ROUTE to Stroke(width = 17.4f * density, cap = StrokeCap.Round, join = StrokeJoin.Round),
        HighwayCategory.NATIONAL_HIGHWAY to Stroke(width = 4.6f * density, cap = StrokeCap.Round, join = StrokeJoin.Round),
        HighwayCategory.SCENIC_ROAD to Stroke(width = 3.8f * density, cap = StrokeCap.Round, join = StrokeJoin.Round),
        HighwayCategory.PREFECTURAL_ROAD to Stroke(width = 3.2f * density, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    val roadSurfaceStrokes: Map<HighwayCategory, Stroke> = mapOf(
        HighwayCategory.TRAVEL_ROUTE to Stroke(width = 10.6f * density, cap = StrokeCap.Round, join = StrokeJoin.Round),
        HighwayCategory.NATIONAL_HIGHWAY to Stroke(width = 3.2f * density, cap = StrokeCap.Round, join = StrokeJoin.Round),
        HighwayCategory.SCENIC_ROAD to Stroke(width = 2.6f * density, cap = StrokeCap.Round, join = StrokeJoin.Round),
        HighwayCategory.PREFECTURAL_ROAD to Stroke(width = 2.1f * density, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    val highwayDashStroke = Stroke(
        width = 0.5f * density,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f * density, 5f * density)),
    )
    val travelDashStroke = Stroke(
        width = 1.4f * density,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f * density, 7f * density)),
    )

    val labelPaint = Paint().apply {
        color = android.graphics.Color.rgb(33, 33, 33)
        textSize = 10f * density
        isAntiAlias = true
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    val stepNumberPaint = Paint().apply {
        color = android.graphics.Color.rgb(120, 144, 156)
        textSize = 8.5f * density
        isAntiAlias = true
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    val badgePaint = Paint().apply {
        color = android.graphics.Color.rgb(33, 33, 33)
        textSize = 10f * density
        isAntiAlias = true
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    val bubbleTextPaint = Paint().apply {
        color = android.graphics.Color.rgb(33, 33, 33)
        textSize = 9.5f * density
        isAntiAlias = true
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    val bubbleFillPaint = Paint().apply {
        color = android.graphics.Color.rgb(255, 255, 255)
        isAntiAlias = true
        style = Paint.Style.FILL
    }
    val bubbleBorderPaint = Paint().apply {
        color = android.graphics.Color.rgb(255, 183, 77)
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
    }
    val bubbleTextBounds = android.graphics.Rect()
    val bubbleRectF = android.graphics.RectF()
    val bubbleTailPath = android.graphics.Path()
}

/**
 * Draws real Hokkaido landmass and inland lakes traced directly from official GSI and MLIT data.
 * Outer area remains ocean backdrop; inner paths become lush land with sand beach & coastal surf.
 * Inland lakes are carved out with blue water, sandy beaches, wave foam, and coastline borders.
 */
private fun DrawScope.drawHokkaidoRealLandscape(
    paths: List<Path>,
    lakesPath: Path,
    prototypeRiversFillPath: Path,
    prototypeRiversFlowPath: Path,
    pictureTerrainZones: List<PictureTerrainZone>,
    viewportSvg: Rect,
    renderCache: SugorokuRenderCache,
    zoomScale: Float,
    theme: SugorokuMapTheme = SugorokuMapTheme.Default,
) {
    val scaleFactor = renderCache.worldScaleFactor
    val wideInkComp = if (zoomScale < 0.45f) {
        (0.45f / zoomScale.coerceAtLeast(0.022f)).pow(0.65f)
    } else {
        1.0f
    }
    val coastBorderStroke = if (wideInkComp > 1.02f) {
        Stroke(
            width = (1.45f * renderCache.density * wideInkComp) / scaleFactor,
            join = StrokeJoin.Round,
        )
    } else {
        renderCache.landBorderStroke
    }
    val riverBorderStroke = if (wideInkComp > 1.02f) {
        Stroke(
            width = (1.45f * renderCache.density * wideInkComp.coerceAtMost(4.5f)) / scaleFactor,
            join = StrokeJoin.Round,
        )
    } else {
        renderCache.riverBorderStroke
    }

    scale(scaleFactor, scaleFactor, pivot = Offset.Zero) {
        drawPictureTerrainSeaZones(
            zones = pictureTerrainZones,
            viewportSvg = viewportSvg,
            worldScaleFactor = scaleFactor,
            zoomScale = zoomScale,
        )

        paths.forEach { path ->
            drawPath(path = path, color = theme.landColor)
        }

        paths.firstOrNull()?.let { mainland ->
            clipPath(mainland) {
                drawPictureTerrainLandZones(
                    zones = pictureTerrainZones,
                    viewportSvg = viewportSvg,
                    worldScaleFactor = scaleFactor,
                    zoomScale = zoomScale,
                    theme = theme,
                )
                drawPath(path = prototypeRiversFillPath, color = theme.beachColor, style = renderCache.riverBeachStroke)
                drawPath(path = prototypeRiversFillPath, color = theme.borderColor, style = riverBorderStroke)
                drawPictureTerrainZoneRivers(
                    zones = pictureTerrainZones,
                    viewportSvg = viewportSvg,
                    worldScaleFactor = scaleFactor,
                    zoomScale = zoomScale,
                    theme = theme,
                    drawBordersOnly = true,
                )
            }
        }

        paths.forEach { path ->
            drawPath(path = path, color = theme.beachColor, style = renderCache.landBeachStroke)
            drawPath(path = path, color = theme.waveColor, style = renderCache.landWaveStroke)
            drawPath(path = path, color = theme.borderColor, style = coastBorderStroke)
        }

        // Merge river water cleanly across coastal sand & shoreline ink strokes at estuaries
        drawPath(path = prototypeRiversFillPath, color = theme.lakeWaterColor)
        drawPictureTerrainZoneRivers(
            zones = pictureTerrainZones,
            viewportSvg = viewportSvg,
            worldScaleFactor = scaleFactor,
            zoomScale = zoomScale,
            theme = theme,
            drawBordersOnly = false,
        )
        paths.firstOrNull()?.let { mainland ->
            clipPath(mainland) {
                drawPath(
                    path = prototypeRiversFlowPath,
                    color = Color(0xFFE6FAFF).copy(alpha = 0.85f),
                    style = renderCache.riverFlowStroke,
                )
            }
        }

        drawPath(path = lakesPath, color = theme.lakeWaterColor)
        drawPath(path = lakesPath, color = theme.beachColor, style = renderCache.lakeBeachStroke)
        drawPath(path = lakesPath, color = theme.waveColor, style = renderCache.lakeWaveStroke)
        drawPath(path = lakesPath, color = theme.borderColor, style = renderCache.lakeBorderStroke)
    }
}

/**
 * Draws the real highway network across Hokkaido using pre-merged wide-view paths and
 * viewport frustum culling for detailed zoom so panning remains fast across all 18,981 segments.
 */
private fun DrawScope.drawHokkaidoRoadNetwork(
    groupedHighwayPaths: Map<HighwayCategory, List<CachedHighwayPath>>,
    mergedWideHighwayPaths: Map<HighwayCategory, Path>,
    viewportWorld: Rect,
    renderCache: SugorokuRenderCache,
    zoomScale: Float,
    showAuxiliaryRoads: Boolean = false,
    theme: SugorokuMapTheme = SugorokuMapTheme.Default,
) {
    if (groupedHighwayPaths.isEmpty()) return

    val hierarchy = if (showAuxiliaryRoads) {
        listOf(
            HighwayCategory.PREFECTURAL_ROAD,
            HighwayCategory.SCENIC_ROAD,
            HighwayCategory.NATIONAL_HIGHWAY,
            HighwayCategory.TRAVEL_ROUTE,
        )
    } else {
        listOf(HighwayCategory.TRAVEL_ROUTE)
    }

    if (zoomScale < 0.05f) {
        for (targetCat in hierarchy) {
            val merged = mergedWideHighwayPaths[targetCat] ?: continue
            val strokeWidth = when (targetCat) {
                HighwayCategory.TRAVEL_ROUTE -> 3.5.dp.toPx() / zoomScale
                HighwayCategory.NATIONAL_HIGHWAY -> 0.8.dp.toPx() / zoomScale
                HighwayCategory.SCENIC_ROAD -> 0.7.dp.toPx() / zoomScale
                HighwayCategory.PREFECTURAL_ROAD -> 0.5.dp.toPx() / zoomScale
            }
            drawPath(
                path = merged,
                color = theme.roadColor(targetCat),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        return
    }

    val pad = 32.dp.toPx()
    val culledRect = Rect(
        left = viewportWorld.left - pad,
        top = viewportWorld.top - pad,
        right = viewportWorld.right + pad,
        bottom = viewportWorld.bottom + pad,
    )

    val visibleByCategory = HashMap<HighwayCategory, List<CachedHighwayPath>>(4)
    for (targetCat in hierarchy) {
        val list = groupedHighwayPaths[targetCat].orEmpty()
        visibleByCategory[targetCat] = list.filter { it.isPictureMainRoad && it.intersects(culledRect) }
    }

    // PASS 1: Roadbeds / fineliner borders
    for (targetCat in hierarchy) {
        val borderStroke = renderCache.roadBorderStrokes.getValue(targetCat)
        val borderColor = theme.roadBorderColor(targetCat)
        for (seg in visibleByCategory.getValue(targetCat)) {
            drawPath(path = seg.path, color = borderColor, style = borderStroke)
        }
    }

    // PASS 1.5: Warm ochre footpath shoulder along the walking route
    val travelSegments = visibleByCategory[HighwayCategory.TRAVEL_ROUTE].orEmpty()
    val trailShoulderColor = Color(0xFFE79B42)
    for (seg in travelSegments) {
        drawPath(path = seg.path, color = trailShoulderColor, style = renderCache.travelTrailShoulderStroke)
    }

    // PASS 2: Seamless inner road / footpath surfaces
    for (targetCat in hierarchy) {
        val surfaceStroke = renderCache.roadSurfaceStrokes.getValue(targetCat)
        val surfaceColor = theme.roadBedColor(targetCat)
        for (seg in visibleByCategory.getValue(targetCat)) {
            drawPath(path = seg.path, color = surfaceColor, style = surfaceStroke)
        }
    }

    // PASS 3: Optional dashed centerlines for auxiliary highways + warm trail stitching on walking route
    if (showAuxiliaryRoads) {
        val dashColor = Color.White.copy(alpha = 0.58f)
        for (seg in visibleByCategory[HighwayCategory.NATIONAL_HIGHWAY].orEmpty()) {
            drawPath(path = seg.path, color = dashColor, style = renderCache.highwayDashStroke)
        }
    }

    val travelStitchColor = Color(0xFFC57B2C).copy(alpha = 0.72f)
    for (seg in travelSegments) {
        drawPath(path = seg.path, color = travelStitchColor, style = renderCache.travelDashStroke)
    }
}

/**
 * Draws the 46dp square Sugoroku tiles.
 * Supports frustum culling to render only visible tiles for optimal performance.
 * When zoomed out deeply, draws prominent landmark pins instead of microscopic tiles.
 */
private fun DrawScope.drawSugorokuTiles(
    nodes: List<SugorokuNode>,
    tileCentersDp: List<Offset>,
    currentStep: Int,
    visibleStepCount: Int,
    density: Float,
    zoomScale: Float,
    viewportWorld: Rect,
    renderCache: SugorokuRenderCache,
) {
    val count = visibleStepCount.coerceAtMost(tileCentersDp.size)

    // If zoomed out to whole prefecture overview, skip individual tile rendering
    if (zoomScale < 0.05f) {
        return
    }

    // Dynamic tile scale compensation:
    // When zooming in (> 1.0f), strictly compensates with 1/zoomScale so on-screen size never grows giant.
    // When zooming out (< 1.0f), smoothly compensates with inverse power so tiles remain legible without crowding.
    val tileScale = if (zoomScale >= 1.0f) {
        1.0f / zoomScale
    } else {
        (1.0f / zoomScale).pow(0.55f).coerceAtMost(2.2f)
    }

    val tileSizePx = HokkaidoBoardTrack.TILE_SIZE_DP.dp.toPx()
    val halfTile = tileSizePx / 2f
    val cornerRadius = CornerRadius(11.dp.toPx(), 11.dp.toPx())

    val labelPaint = renderCache.labelPaint
    val stepNumberPaint = renderCache.stepNumberPaint
    val badgePaint = renderCache.badgePaint

    // Viewport bounds with padding expanded for tileScale
    val pad = tileSizePx * tileScale * 2f
    val vLeft = viewportWorld.left - pad
    val vTop = viewportWorld.top - pad
    val vRight = viewportWorld.right + pad
    val vBottom = viewportWorld.bottom + pad

    // Adaptive milestone density at wide zoom levels to prevent overlapping
    val fullTileStride = when {
        zoomScale >= 0.65f -> 1
        zoomScale >= 0.45f -> 2
        zoomScale >= 0.28f -> 4
        else -> 8
    }

    for (i in 0 until count) {
        val ptDp = tileCentersDp[i]
        val cx = ptDp.x * density
        val cy = ptDp.y * density

        // Frustum Culling
        if (cx < vLeft || cx > vRight || cy < vTop || cy > vBottom) {
            continue
        }

        val node = nodes[i]
        val isVisited = i < currentStep
        val isCurrent = i == currentStep

        val shouldDrawFullTile = isCurrent ||
            (zoomScale >= 0.65f) ||
            node.rank >= 2 ||
            node.type == SugorokuNodeType.SCENIC_SPOT ||
            i == 0 ||
            i == count - 1 ||
            (i % fullTileStride == 0)

        withTransform({
            scale(tileScale, tileScale, pivot = Offset(cx, cy))
        }) {
            if (shouldDrawFullTile) {
                val left = cx - halfTile
                val top = cy - halfTile

                // 1. Soft drop shadow beneath tile
                drawRoundRect(
                    color = Color(0x38000000),
                    topLeft = Offset(left + 1.5.dp.toPx(), top + 2.5.dp.toPx()),
                    size = Size(tileSizePx, tileSizePx),
                    cornerRadius = cornerRadius,
                )

                // 2. Tile background & border colors
                val (bgColor, borderColor, borderWidth) = when {
                    isCurrent -> Triple(Color(0xFFFFF176), Color(0xFFF57F17), 3.dp.toPx())
                    isVisited && node.isAnchor -> Triple(Color(0xFFE1BEE7), Color(0xFF8E24AA), 2.5.dp.toPx())
                    isVisited -> Triple(Color(0xFFFFE0B2), Color(0xFFFB8C00), 1.8.dp.toPx())
                    node.isAnchor -> Triple(Color(0xFFEDE7F6), Color(0xFF7B1FA2), 2.5.dp.toPx())
                    node.type == SugorokuNodeType.SCENIC_SPOT -> Triple(Color(0xFFFFF9C4), Color(0xFFFBC02D), 2.2.dp.toPx())
                    else -> Triple(Color(0xFFFFFFFF), Color(0xFFB0BEC5), 1.5.dp.toPx())
                }

                // Draw tile body
                drawRoundRect(
                    color = bgColor,
                    topLeft = Offset(left, top),
                    size = Size(tileSizePx, tileSizePx),
                    cornerRadius = cornerRadius,
                )
                // Draw tile border
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(left, top),
                    size = Size(tileSizePx, tileSizePx),
                    cornerRadius = cornerRadius,
                    style = Stroke(width = borderWidth),
                )

                // 3. Tile Contents: Step number on top
                drawContext.canvas.nativeCanvas.drawText(
                    "#${i + 1}",
                    cx,
                    top + 12.dp.toPx(),
                    stepNumberPaint,
                )

                if (isCurrent) {
                    // For current tile: floating pill badge beneath tile
                    val badgeText = node.name
                    val textWidth = badgePaint.measureText(badgeText)
                    val badgeWidth = textWidth + 12.dp.toPx()
                    val badgeHeight = 17.dp.toPx()
                    val badgeLeft = cx - badgeWidth / 2f
                    val badgeTop = top + tileSizePx + 4.dp.toPx()

                    // Badge shadow & white pill background
                    drawRoundRect(
                        color = Color(0x33000000),
                        topLeft = Offset(badgeLeft + 1.dp.toPx(), badgeTop + 1.5.dp.toPx()),
                        size = Size(badgeWidth, badgeHeight),
                        cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                    )
                    drawRoundRect(
                        color = Color(0xFFFFFFFF),
                        topLeft = Offset(badgeLeft, badgeTop),
                        size = Size(badgeWidth, badgeHeight),
                        cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                    )
                    drawRoundRect(
                        color = Color(0xFFF57F17),
                        topLeft = Offset(badgeLeft, badgeTop),
                        size = Size(badgeWidth, badgeHeight),
                        cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                        style = Stroke(width = 1.2.dp.toPx()),
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        badgeText,
                        cx,
                        badgeTop + 12.dp.toPx(),
                        badgePaint,
                    )
                } else {
                    // Normal tile: name cleanly centered vertically
                    drawTileLabel(
                        text = node.name,
                        cx = cx,
                        cy = top + 29.dp.toPx(),
                        maxTextWidthPx = 48.dp.toPx(),
                        baseTextSizePx = 10.dp.toPx(),
                        paint = labelPaint,
                    )

                    // Subtle anchor indicator (elegant diamond/dot without preset emojis)
                    if (node.isAnchor) {
                        drawCircle(
                            color = if (isVisited) Color(0xFF8E24AA) else Color(0xFFAB47BC),
                            radius = 2.2.dp.toPx(),
                            center = Offset(cx, top + 41.5.dp.toPx()),
                        )
                    }
                }
            } else {
                // Sleek Milestone Pip at wide zooms for uncluttered clarity
                val (pipBg, pipBorder) = when {
                    isVisited && node.isAnchor -> Color(0xFFE1BEE7) to Color(0xFF8E24AA)
                    isVisited -> Color(0xFFFFE0B2) to Color(0xFFFB8C00)
                    node.isAnchor -> Color(0xFFEDE7F6) to Color(0xFF7B1FA2)
                    node.type == SugorokuNodeType.SCENIC_SPOT -> Color(0xFFFFF9C4) to Color(0xFFFBC02D)
                    else -> Color(0xFFFFFFFF) to Color(0xFF90A4AE)
                }
                val pipRadius = 7.dp.toPx()

                // Pip shadow
                drawCircle(
                    color = Color(0x33000000),
                    radius = pipRadius + 0.5.dp.toPx(),
                    center = Offset(cx + 0.8.dp.toPx(), cy + 1.2.dp.toPx()),
                )
                // Pip body & border
                drawCircle(
                    color = pipBg,
                    radius = pipRadius,
                    center = Offset(cx, cy),
                )
                drawCircle(
                    color = pipBorder,
                    radius = pipRadius,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.6.dp.toPx()),
                )
                // Pip center accent dot
                drawCircle(
                    color = pipBorder,
                    radius = 2.2.dp.toPx(),
                    center = Offset(cx, cy),
                )
            }
        }
    }
}

/**
 * Draws tile label text gracefully without truncation or horizontal overflow,
 * wrapping into 2-3 balanced lines and auto-scaling to strictly fit within [maxTextWidthPx].
 */
private fun DrawScope.drawTileLabel(
    text: String,
    cx: Float,
    cy: Float,
    maxTextWidthPx: Float,
    baseTextSizePx: Float,
    paint: Paint,
) {
    paint.textSize = baseTextSizePx
    if (paint.measureText(text) <= maxTextWidthPx) {
        drawContext.canvas.nativeCanvas.drawText(text, cx, cy, paint)
        return
    }

    val twoLines = splitJapaneseTileName(text)
    paint.textSize = (baseTextSizePx * 0.85f).coerceAtLeast(8.dp.toPx())
    val twoMaxW = maxOf(paint.measureText(twoLines.first), paint.measureText(twoLines.second))

    val lines = if (twoMaxW > maxTextWidthPx * 1.1f || twoLines.first.length > 6 || twoLines.second.length > 6) {
        buildBalancedTileLines(twoLines)
    } else {
        listOf(twoLines.first, twoLines.second)
    }

    paint.textSize = if (lines.size >= 3) {
        (baseTextSizePx * 0.66f).coerceAtLeast(6.5.dp.toPx())
    } else {
        (baseTextSizePx * 0.85f).coerceAtLeast(8.dp.toPx())
    }

    val maxLw = lines.maxOf { paint.measureText(it) }
    if (maxLw > maxTextWidthPx) {
        // Never allow labels to exceed the tile inner width even for very long anchor names.
        paint.textSize = (paint.textSize * (maxTextWidthPx / maxLw)).coerceAtLeast(4.2.dp.toPx())
    }

    val lineHeight = paint.fontSpacing * if (lines.size >= 3) 0.84f else 0.88f
    val firstOffset = -((lines.size - 1) * 0.5f - 0.08f)
    lines.forEachIndexed { idx, line ->
        val yOffset = (firstOffset + idx) * lineHeight
        drawContext.canvas.nativeCanvas.drawText(line, cx, cy + yOffset, paint)
    }
}

private fun buildBalancedTileLines(twoLines: Pair<String, String>): List<String> {
    val (l1, l2) = twoLines
    return when {
        l2.length >= l1.length && l2.length > 6 -> {
            val (a, b) = splitJapaneseTileName(l2)
            listOf(l1, a, b)
        }
        l1.length > 6 -> {
            val (a, b) = splitJapaneseTileName(l1)
            listOf(a, b, l2)
        }
        else -> listOf(l1, l2)
    }
}

/**
 * Gracefully splits Japanese landmark and street names at natural word boundaries.
 */
private fun splitJapaneseTileName(text: String): Pair<String, String> {
    val trimmed = text.trim()
    if (trimmed.startsWith("道の駅")) {
        val rest = trimmed.removePrefix("道の駅").trimStart()
        if (rest.isNotEmpty()) {
            return Pair("道の駅", rest)
        }
    }
    val customSplits = mapOf(
        "北緯45度モニュメント" to Pair("北緯45度", "モニュメント"),
        "ガリンコ号のりば" to Pair("ガリンコ号", "のりば"),
        "カニの爪オブジェ" to Pair("カニの爪", "オブジェ"),
        "常呂カーリング" to Pair("常呂", "カーリング"),
        "ウスタイベ千畳岩" to Pair("ウスタイベ", "千畳岩"),
        "小清水原生花園" to Pair("小清水", "原生花園"),
        "みなとま〜れ寿都" to Pair("みなとま〜れ", "寿都"),
        "よってけ！島牧" to Pair("よってけ！", "島牧"),
        "オスコイ！かもえない" to Pair("オスコイ！", "かもえない"),
        "オスコイ!かもえない" to Pair("オスコイ!", "かもえない"),
        "あいろーど厚田" to Pair("あいろーど", "厚田"),
        "おびら鰊番屋" to Pair("おびら", "鰊番屋"),
        "風Wとままえ" to Pair("風W", "とままえ"),
        "三毛別羆事件跡" to Pair("三毛別", "羆事件跡"),
        "留萌 黄金岬" to Pair("留萌", "黄金岬"),
        "流氷街道網走" to Pair("流氷街道", "網走"),
        "オホーツク紋別" to Pair("オホーツク", "紋別"),
        "愛ランド湧別" to Pair("愛ランド", "湧別"),
        "天に続く道" to Pair("天に", "続く道"),
        "大沼国定公園" to Pair("大沼", "国定公園"),
        "浜益海浜公園" to Pair("浜益", "海浜公園"),
        "雄冬岬展望台" to Pair("雄冬岬", "展望台"),
        "北見神威岬" to Pair("北見", "神威岬"),
        "キムアネップ岬" to Pair("キムアネップ", "岬"),
    )
    customSplits[trimmed]?.let { return it }

    val spaceIdx = trimmed.indexOf(' ')
    if (spaceIdx in 2 until trimmed.length - 1) {
        return Pair(trimmed.substring(0, spaceIdx), trimmed.substring(spaceIdx + 1).trimStart())
    }

    val keywords = listOf(
        "キャンプ場", "タワー前", "交差点", "公園前", "駅前通", "本町通", "温泉街", "市街地",
        "タワー", "公園", "駅前", "本町", "温泉", "案内所", "展望台", "灯台", "漁港", "海岸", "通り", "神社", "寺院", "岬", "峠", "湖", "運河", "線", "岩", "河口", "原野", "蒸溜所", "酒造",
    )
    for (kw in keywords) {
        val idx = trimmed.indexOf(kw)
        if (idx in 2..5 && idx != trimmed.length - 1) {
            return Pair(trimmed.substring(0, idx), trimmed.substring(idx))
        } else if (idx > 0 && idx == trimmed.length - kw.length && trimmed.length > 4) {
            return Pair(trimmed.substring(0, idx), trimmed.substring(idx))
        }
    }
    val mid = (trimmed.length + 1) / 2
    return Pair(trimmed.substring(0, mid), trimmed.substring(mid))
}

/**
 * Draws the cute traveler companion piece (Shima-enaga etc.) with soft shadow.
 */
private fun DrawScope.drawCompanionPiece(
    x: Float,
    y: Float,
    shadowY: Float,
    companionBitmap: ImageBitmap?,
    companion: TravelerCompanion,
) {
    val sizeDp = 34.dp.toPx() * companion.defaultScale

    // 1. Soft oval shadow on the road
    drawOval(
        color = Color(0x38000000),
        topLeft = Offset(x - sizeDp * 0.42f, shadowY - 4.dp.toPx()),
        size = Size(sizeDp * 0.84f, 8.dp.toPx()),
    )

    // 2. Storybook companion sprite
    if (companionBitmap != null) {
        val wPx = (sizeDp * 0.88f).roundToInt()
        val hPx = sizeDp.roundToInt()
        drawImage(
            image = companionBitmap,
            dstOffset = IntOffset(
                x = (x - wPx / 2f).roundToInt(),
                y = (y - hPx).roundToInt(),
            ),
            dstSize = IntSize(wPx, hPx),
        )
    } else {
        // Fallback placeholder
        drawCircle(
            color = Color(0xFFFFF9C4),
            radius = sizeDp * 0.35f,
            center = Offset(x, y - sizeDp * 0.4f),
        )
    }
}

/**
 * Draws a charming storybook speech bubble above the companion's head when near a landmark.
 */
private fun DrawScope.drawSpeechBubble(
    text: String,
    x: Float,
    bubbleY: Float,
    renderCache: SugorokuRenderCache,
) {
    val textPaint = renderCache.bubbleTextPaint
    val bubblePaint = renderCache.bubbleFillPaint
    val borderPaint = renderCache.bubbleBorderPaint
    val textBounds = renderCache.bubbleTextBounds

    textPaint.getTextBounds(text, 0, text.length, textBounds)
    val fullWidth = textBounds.width().toFloat()
    val lineHeight = (textBounds.height().toFloat()).coerceAtLeast(textPaint.textSize)
    val maxLineWidth = 190.dp.toPx()

    val breakIndex = if (fullWidth > maxLineWidth && text.length > 6) {
        findSpeechBubbleBreakIndex(text)
    } else {
        -1
    }

    val textWidth: Float
    val textBlockHeight: Float
    val lineGap = 3.dp.toPx()
    if (breakIndex in 1 until text.length) {
        val line1W = textPaint.measureText(text, 0, breakIndex)
        val line2W = textPaint.measureText(text, breakIndex, text.length)
        textWidth = maxOf(line1W, line2W)
        textBlockHeight = lineHeight * 2f + lineGap
    } else {
        textWidth = fullWidth
        textBlockHeight = lineHeight
    }

    val padH = 10.dp.toPx()
    val padV = 6.dp.toPx()
    val bubbleWidth = textWidth + padH * 2
    val bubbleHeight = textBlockHeight + padV * 2

    val left = x - bubbleWidth / 2f
    val top = bubbleY - bubbleHeight
    val right = x + bubbleWidth / 2f
    val bottom = bubbleY

    val bubbleRect = renderCache.bubbleRectF
    bubbleRect.set(left, top, right, bottom)
    drawContext.canvas.nativeCanvas.drawRoundRect(bubbleRect, 9.dp.toPx(), 9.dp.toPx(), bubblePaint)
    drawContext.canvas.nativeCanvas.drawRoundRect(bubbleRect, 9.dp.toPx(), 9.dp.toPx(), borderPaint)

    val tailPath = renderCache.bubbleTailPath
    tailPath.reset()
    tailPath.moveTo(x - 3.5.dp.toPx(), bottom)
    tailPath.lineTo(x, bottom + 4.5.dp.toPx())
    tailPath.lineTo(x + 3.5.dp.toPx(), bottom)
    tailPath.close()
    drawContext.canvas.nativeCanvas.drawPath(tailPath, bubblePaint)
    drawContext.canvas.nativeCanvas.drawPath(tailPath, borderPaint)

    val firstBaselineY = top + padV + lineHeight * 0.88f
    if (breakIndex in 1 until text.length) {
        drawContext.canvas.nativeCanvas.drawText(text, 0, breakIndex, x, firstBaselineY, textPaint)
        drawContext.canvas.nativeCanvas.drawText(
            text,
            breakIndex,
            text.length,
            x,
            firstBaselineY + lineHeight + lineGap,
            textPaint,
        )
    } else {
        drawContext.canvas.nativeCanvas.drawText(text, 0, text.length, x, firstBaselineY, textPaint)
    }
}

private fun findSpeechBubbleBreakIndex(text: String): Int {
    val minBreak = (text.length * 0.3f).toInt().coerceAtLeast(3)
    val maxBreak = (text.length * 0.72f).toInt().coerceAtMost(text.length - 3)
    val mid = text.length / 2
    var bestIdx = -1
    var bestDist = Int.MAX_VALUE
    for (i in minBreak..maxBreak) {
        val ch = text[i - 1]
        if (ch == '！' || ch == '。' || ch == '、' || ch == ' ') {
            val dist = kotlin.math.abs(i - mid)
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = i
            }
        }
    }
    return if (bestIdx > 0) bestIdx else mid
}
