package com.aidomari.app.ui.sugoroku

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.aidomari.app.domain.model.Act1TravelRoute
import com.aidomari.app.domain.model.Act1TravelRouteProgressCalculator
import com.aidomari.app.domain.model.HokkaidoAct1Route
import com.aidomari.app.domain.model.SugorokuProgress
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h851dp-xxhdpi")
class SugorokuMapScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun captureSugorokuMap_initialState() {
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = 0),
                    currentNode = HokkaidoAct1Route.startNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_initial.png")
    }

    @Test
    fun captureSugorokuMap_continuousWalking_300m_onRoad() {
        val legs = Act1TravelRoute.getLegs()
        val routeProgress = Act1TravelRouteProgressCalculator.calculateProgress(300f, legs)

        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(totalDistanceMeters = 300f),
                    currentNode = HokkaidoAct1Route.startNode,
                    totalDistanceMeters = 300f,
                    playerWorldOffset = routeProgress.currentWorldOffset,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_walking_300m_road.png")
    }

    @Test
    fun captureSugorokuMap_zoomedIn() {
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = 0),
                    currentNode = HokkaidoAct1Route.startNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        // Click zoom in button
        composeTestRule.onNodeWithContentDescription("拡大").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_zoomed_in.png")
    }

    @Test
    fun captureSugorokuMap_hakodateZoomedOut() {
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = 0),
                    currentNode = HokkaidoAct1Route.startNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        repeat(5) {
            composeTestRule.onNodeWithContentDescription("縮小").performClick()
            composeTestRule.waitForIdle()
        }
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_hakodate_zoomed_out.png")
    }

    @Test
    fun captureSugorokuMap_step10_goryokaku() {
        val goryokakuNode = HokkaidoAct1Route.getNodeById("goryokaku") ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = goryokakuNode.stepIndex),
                    currentNode = goryokakuNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step10.png")
    }

    @Test
    fun captureSugorokuMap_step31_shin_hakodate_hokuto() {
        val shinkansenNode = HokkaidoAct1Route.nodes.firstOrNull { it.id == "shin_hakodate_hokuto_station" }
            ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = shinkansenNode.stepIndex),
                    currentNode = shinkansenNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step31_shin_hakodate_hokuto.png")
    }

    @Test
    fun captureSugorokuMap_step36_onuma_komagatake() {
        val higureNode = HokkaidoAct1Route.nodes.firstOrNull { it.id == "mt_higure" }
            ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = higureNode.stepIndex),
                    currentNode = higureNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step36_onuma_komagatake.png")
    }

    @Test
    fun captureSugorokuMap_step37_komagatake_onsen() {
        val akaigawaNode = HokkaidoAct1Route.nodes.firstOrNull { it.id == "akaigawa_station" }
            ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = akaigawaNode.stepIndex),
                    currentNode = akaigawaNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step37_komagatake_onsen.png")
    }

    @Test
    fun captureSugorokuMap_step43_washinoki_coast() {
        val washinokiNode = HokkaidoAct1Route.nodes.firstOrNull { it.id == "anchor_797ebdbf" }
            ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = washinokiNode.stepIndex),
                    currentNode = washinokiNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step43_washinoki_coast.png")
    }

    @Test
    fun captureSugorokuMap_step50_funkawan_yakumo() {
        val yakumoNode = HokkaidoAct1Route.nodes.firstOrNull { it.id == "funkawan_panorama_park" }
            ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = yakumoNode.stepIndex),
                    currentNode = yakumoNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step50_funkawan_yakumo.png")
    }

    @Test
    fun captureSugorokuMap_roadsideLandmark_cow_and_reaction() {
        val startNode = HokkaidoAct1Route.startNode
        val warehouseLandmark = com.aidomari.app.domain.model.RoadsideLandmark.ACT1_LANDMARKS.first { it.id == "kanemori_warehouse_row" }
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = startNode.stepIndex),
                    currentNode = startNode,
                    playerWorldOffset = androidx.compose.ui.geometry.Offset(warehouseLandmark.x + 0.25f, warehouseLandmark.y + 0.14f),
                    nearbyLandmark = warehouseLandmark,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_cow_reaction.png")
    }

    @Test
    fun captureSugorokuMap_step250_suttsu_area() {
        val suttsuNode = HokkaidoAct1Route.getNodeById("minatomare_suttsu_michinoeki")
            ?: HokkaidoAct1Route.nodes.firstOrNull { it.name.contains("寿都") }
            ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = suttsuNode.stepIndex),
                    currentNode = suttsuNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        // Unlock scroll restriction
        composeTestRule.onNodeWithTag("DebugScrollLockButton").performClick()
        composeTestRule.waitForIdle()

        // Zoom out 3 times to see highway network around Suttsu/Motsuta/Raiden
        repeat(3) {
            composeTestRule.onNodeWithContentDescription("縮小").performClick()
            composeTestRule.waitForIdle()
        }
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step250_suttsu_area.png")
    }

    @Test
    fun captureSugorokuMap_step377_kabuto_cape() {
        val kamuiNode = HokkaidoAct1Route.getNodeById("kamui_cape") ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = kamuiNode.stepIndex),
                    currentNode = kamuiNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step377_kabuto_cape.png")
    }

    @Test
    fun captureSugorokuMap_step1162_noshappu() {
        val noshappuNode = HokkaidoAct1Route.getNodeById("minato_no_yu_onsen")
            ?: HokkaidoAct1Route.getNodeById("anchor_98c6e368")
            ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = noshappuNode.stepIndex),
                    currentNode = noshappuNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step1162_noshappu.png")
    }

    @Test
    fun captureSugorokuMap_step1169_ferry_terminal() {
        val ferryNode = HokkaidoAct1Route.getNodeById("haboro_rose_garden")
            ?: HokkaidoAct1Route.getNodeById("haboro_hashi")
            ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = ferryNode.stepIndex),
                    currentNode = ferryNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step1169_ferry_terminal.png")
    }

    @Test
    fun captureSugorokuMap_step1495_saruru_cape() {
        val hinodeNode = HokkaidoAct1Route.getNodeById("saruru_cape")
            ?: HokkaidoAct1Route.getNodeById("la_luna_observatory")
            ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = hinodeNode.stepIndex),
                    currentNode = hinodeNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step1495_saruru_cape.png")
    }

    @Test
    fun captureSugorokuMap_step1218_soya() {
        val soyaNode = HokkaidoAct1Route.getNodeById("soya_cape") ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = soyaNode.stepIndex),
                    currentNode = soyaNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step1218_soya.png")
    }

    @Test
    fun captureSugorokuMap_step1218_soya_wide() {
        val soyaNode = HokkaidoAct1Route.getNodeById("soya_cape") ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = soyaNode.stepIndex),
                    currentNode = soyaNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        // Unlock scroll restriction
        composeTestRule.onNodeWithTag("DebugScrollLockButton").performClick()
        composeTestRule.waitForIdle()

        // Zoom out to see Soya Cape coastline
        repeat(6) {
            composeTestRule.onNodeWithContentDescription("縮小").performClick()
            composeTestRule.waitForIdle()
        }
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step1218_soya_wide.png")
    }

    @Test
    fun captureSugorokuMap_debugZoomedOut() {
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = 0),
                    currentNode = HokkaidoAct1Route.startNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        // Unlock scroll restriction
        composeTestRule.onNodeWithTag("DebugScrollLockButton").performClick()
        composeTestRule.waitForIdle()

        // Click zoom out button multiple times to reach minScale and see full Hokkaido
        repeat(30) {
            composeTestRule.onNodeWithContentDescription("縮小").performClick()
            composeTestRule.waitForIdle()
        }

        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_debug_zoomed_out.png")
    }

    @Test
    fun captureSugorokuMap_step_teshio_area() {
        val teshioRiverNode = HokkaidoAct1Route.getNodeById("teshio_river_mouth_bridge") ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = teshioRiverNode.stepIndex),
                    currentNode = teshioRiverNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step_teshio.png")
    }

    @Test
    fun captureSugorokuMap_step_mombetsu_area() {
        val garinkoNode = HokkaidoAct1Route.getNodeById("kani_no_tsume_object")
            ?: HokkaidoAct1Route.getNodeById("port_of_monbetsu")
            ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = garinkoNode.stepIndex),
                    currentNode = garinkoNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step_mombetsu.png")
    }

    @Test
    fun captureSugorokuMap_step311_otonrui_wind_farm() {
        val otonruiNode = HokkaidoAct1Route.nodes.firstOrNull { it.id == "otonrui_wind_farm" }
            ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = otonruiNode.stepIndex),
                    currentNode = otonruiNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step311_otonrui_wind_farm.png")
    }

    @Test
    fun captureSugorokuMap_step444_rausu_whale() {
        val whaleNode = HokkaidoAct1Route.nodes.firstOrNull { it.id == "whale_watching_hill_park" }
            ?: HokkaidoAct1Route.goalNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = whaleNode.stepIndex),
                    currentNode = whaleNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step444_rausu_whale.png")
    }

    @Test
    fun captureSugorokuMap_step1999_aidomari() {
        val aidomariNode = HokkaidoAct1Route.goalNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = aidomariNode.stepIndex),
                    currentNode = aidomariNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step1999_aidomari.png")
    }

    @Test
    fun captureSugorokuMap_step161_otaru_canal() {
        val otaruNode = HokkaidoAct1Route.getNodeById("otaru_canal") ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = otaruNode.stepIndex),
                    currentNode = otaruNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step161_otaru_canal.png")
    }

    @Test
    fun captureSugorokuMap_step213_sapporo_clock_tower() {
        val sapporoNode = HokkaidoAct1Route.getNodeById("sapporo_clock_tower") ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = sapporoNode.stepIndex),
                    currentNode = sapporoNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step213_sapporo_clock_tower.png")
    }

    @Test
    fun captureSugorokuMap_step398_abashiri_prison() {
        val abashiriNode = HokkaidoAct1Route.getNodeById("abashiri_prison_museum") ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = abashiriNode.stepIndex),
                    currentNode = abashiriNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step398_abashiri_prison.png")
    }

    @Test
    fun captureSugorokuMap_step432_shiretoko_five_lakes() {
        val shiretokoNode = HokkaidoAct1Route.getNodeById("shiretoko_five_lakes") ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = shiretokoNode.stepIndex),
                    currentNode = shiretokoNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step432_shiretoko_five_lakes.png")
    }

    @Test
    fun captureSugorokuMap_step434_shiretoko_pass() {
        val passNode = HokkaidoAct1Route.getNodeById("shiretoko_pass_observatory") ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = passNode.stepIndex),
                    currentNode = passNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_step434_shiretoko_pass.png")
    }

    @Test
    fun captureSugorokuMap_anchorArrivalCelebration() {
        val goryokakuNode = HokkaidoAct1Route.getNodeById("goryokaku") ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = goryokakuNode.stepIndex, totalDistanceMeters = 8400f),
                    currentNode = goryokakuNode,
                    arrivalCelebrationNode = goryokakuNode,
                    totalDistanceMeters = 8400f,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
                onDismissCelebration = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_anchor_arrival_celebration.png")
    }

    @Test
    fun captureSugorokuMap_wakkanai_dome() {
        val wakkanaiNode = HokkaidoAct1Route.getNodeById("anchor_98c6e368") ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = wakkanaiNode.stepIndex),
                    currentNode = wakkanaiNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_wakkanai_dome.png")
    }

    @Test
    fun captureSugorokuMap_otoppu_cape() {
        val otoppuNode = HokkaidoAct1Route.getNodeById("otoineppu_cape") ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = otoppuNode.stepIndex),
                    currentNode = otoppuNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_otoppu_cape.png")
    }

    @Test
    fun captureSugorokuMap_oshinkoshin_falls() {
        val oshinkoshinNode = HokkaidoAct1Route.getNodeById("oshinkoshinno_falls") ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = oshinkoshinNode.stepIndex),
                    currentNode = oshinkoshinNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_oshinkoshin_falls.png")
    }

    @Test
    fun captureSugorokuMap_sapporo_ramen_shop_card() {
        val hassamuNode = HokkaidoAct1Route.getNodeById("hassamu_chuo_station") ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = hassamuNode.stepIndex),
                    currentNode = hassamuNode,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("SugorokuLandmarkAnimCanvas").performTouchInput {
            click(Offset(centerX, centerY - 86.dp.toPx()))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_map_sapporo_ramen_card.png")
    }

    private fun captureBatch1aSpot(anchorId: String, fileName: String) {
        val node = HokkaidoAct1Route.getNodeById(anchorId) ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = node.stepIndex),
                    currentNode = node,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/$fileName")
    }

    @Test
    fun captureSugorokuMap_batch1a_onakayama() =
        captureBatch1aSpot("onakayama_station", "sugoroku_batch1a_01_onakayama.png")

    @Test
    fun captureSugorokuMap_batch1a_mochizuki() =
        captureBatch1aSpot("anchor_24fb4a9f", "sugoroku_batch1a_02_mochizuki.png")

    @Test
    fun captureSugorokuMap_batch1a_mori() =
        captureBatch1aSpot("you_yu_mori", "sugoroku_batch1a_05_mori.png")

    @Test
    fun captureSugorokuMap_batch1a_otoshibe() =
        captureBatch1aSpot("otoshibe_station", "sugoroku_batch1a_03_otoshibe.png")

    @Test
    fun captureSugorokuMap_batch1a_yakumo() =
        captureBatch1aSpot("yakumo_station", "sugoroku_batch1a_04_yakumo.png")

    @Test
    fun captureSugorokuMap_batch1b1_yawaragi() =
        captureBatch1aSpot("anchor_8090bd6c", "sugoroku_batch1b1_01_yawaragi.png")

    @Test
    fun captureSugorokuMap_batch1b1_kuroiwa() =
        captureBatch1aSpot("kuroiwa_station", "sugoroku_batch1b1_02_kuroiwa.png")

    @Test
    fun captureSugorokuMap_batch1b1_kunnui() =
        captureBatch1aSpot("kunnui_station", "sugoroku_batch1b1_03_kunnui.png")

    @Test
    fun captureSugorokuMap_batch1b1_oshamambe() =
        captureBatch1aSpot("oshamambe_station", "sugoroku_batch1b1_04_oshamambe.png")

    @Test
    fun captureSugorokuMap_batch1b1_shambedake() =
        captureBatch1aSpot("shambedake", "sugoroku_batch1b1_05_shambedake.png")

    @Test
    fun captureSugorokuMap_batch1b1_kuromatsunai() =
        captureBatch1aSpot("kuromatsunai_michinoeki", "sugoroku_batch1b1_06_kuromatsunai.png")

    @Test
    fun captureSugorokuMap_batch1b1_neppu() =
        captureBatch1aSpot("neppu_station", "sugoroku_batch1b1_07_neppu.png")

    @Test
    fun captureSugorokuMap_batch1b2_yubetsu() =
        captureBatch1aSpot("yubetsu_no_yu_onsen", "sugoroku_batch1b2_01_yubetsu.png")

    @Test
    fun captureSugorokuMap_batch1b2_suttsu() =
        captureBatch1aSpot("minatomare_suttsu_michinoeki", "sugoroku_batch1b2_02_suttsu.png")

    @Test
    fun captureSugorokuMap_batch1b2_rankoshi() =
        captureBatch1aSpot("anchor_1c34fc36", "sugoroku_batch1b2_03_rankoshi.png")

    @Test
    fun captureSugorokuMap_batch1b2_kannonyama() =
        captureBatch1aSpot("anchor_144e98d1", "sugoroku_batch1b2_04_kannonyama.png")

    @Test
    fun captureSugorokuMap_batch1b2_benkei() =
        captureBatch1aSpot("benkei_cape", "sugoroku_batch1b2_05_benkei.png")

    @Test
    fun captureSugorokuMap_batch1b2_kumanoyama() =
        captureBatch1aSpot("kumanoyama", "sugoroku_batch1b2_06_kumanoyama.png")

    @Test
    fun captureSugorokuMap_batch1b2_iwanai() =
        captureBatch1aSpot("anchor_5b0b7417", "sugoroku_batch1b2_07_iwanai.png")

    @Test
    fun captureSugorokuMap_batch1b3_iwanai_michinoeki() =
        captureBatch1aSpot("anchor_50650bcf", "sugoroku_batch1b3_01_iwanai_kyowa.png")

    @Test
    fun captureSugorokuMap_batch1b3_tomari_sakazuki() =
        captureBatch1aSpot("sakazuki_onsen_chokaso", "sugoroku_batch1b3_02_tomari.png")

    @Test
    fun captureSugorokuMap_batch1b3_kamoenai() =
        captureBatch1aSpot("anchor_cb97a679", "sugoroku_batch1b3_03_kamoenai.png")

    @Test
    fun captureSugorokuMap_batch1b3_shakotan_ogon() =
        captureBatch1aSpot("ogon_cape_shakotan", "sugoroku_batch1b3_04_shakotan_bikuni.png")

    @Test
    fun captureSugorokuMap_batch1b3_furubira() =
        captureBatch1aSpot("anchor_549550dc", "sugoroku_batch1b3_05_furubira.png")

    @Test
    fun captureSugorokuMap_batch1b4_yoichi() =
        captureBatch1aSpot("anchor_e36385e3", "sugoroku_batch1b4_01_yoichi.png")

    @Test
    fun captureSugorokuMap_batch1b4_ranshima() =
        captureBatch1aSpot("ranshima_station", "sugoroku_batch1b4_02_ranshima.png")

    @Test
    fun captureSugorokuMap_batch1b4_otaru_shukutsu() =
        captureBatch1aSpot("otaru_station", "sugoroku_batch1b4_03_otaru_shukutsu.png")

    @Test
    fun captureSugorokuMap_batch1b4_asari_hariusu() =
        captureBatch1aSpot("asari_station", "sugoroku_batch1b4_04_asari_hariusu.png")

    @Test
    fun captureSugorokuMap_batch1b4_zenibako_teine() =
        captureBatch1aSpot("anchor_7a95fce6", "sugoroku_batch1b4_05_zenibako_teine.png")

    @Test
    fun captureSugorokuMap_batch1b4_wao_zenibako() =
        captureBatch1aSpot("anchor_f802961e", "sugoroku_batch1b4_06_wao_zenibako.png")

    @Test
    fun captureSugorokuMap_batch1b5_tobetsu_roystown() =
        captureBatch1aSpot("roystown_station", "sugoroku_batch1b5_01_tobetsu_roystown.png")

    @Test
    fun captureSugorokuMap_batch1b5_atsuta() =
        captureBatch1aSpot("anchor_5c93e415", "sugoroku_batch1b5_02_atsuta.png")

    @Test
    fun captureSugorokuMap_batch1b5_hamamasu() =
        captureBatch1aSpot("anchor_cc69268c", "sugoroku_batch1b5_03_hamamasu.png")

    @Test
    fun captureSugorokuMap_batch1b5_ofuyu_akaiwa() =
        captureBatch1aSpot("akaiwamisaki", "sugoroku_batch1b5_04_ofuyu_akaiwa.png")

    @Test
    fun captureSugorokuMap_batch1b5_mashike() =
        captureBatch1aSpot("kunimare_brewery", "sugoroku_batch1b5_05_mashike.png")

    @Test
    fun captureSugorokuMap_batch1b5_rumoi() =
        captureBatch1aSpot("ogon_cape_beach_park", "sugoroku_batch1b5_06_rumoi.png")

    @Test
    fun captureSugorokuMap_batch1b5_rumoi_hill() =
        captureBatch1aSpot("shoyo_bridge", "sugoroku_batch1b5_07_rumoi_hill.png")

    @Test
    fun captureSugorokuMap_batch1b6_obira() =
        captureBatch1aSpot("choyo_bridge", "sugoroku_batch1b6_01_obira.png")

    @Test
    fun captureSugorokuMap_batch1b6_tomamae_bear() =
        captureBatch1aSpot("anchor_ba92a4c7", "sugoroku_batch1b6_02_tomamae_bear.png")

    @Test
    fun captureSugorokuMap_batch1b6_tomamae_haboro() =
        captureBatch1aSpot("haboro_hashi", "sugoroku_batch1b6_03_haboro_islands.png")

    @Test
    fun captureSugorokuMap_batch1b6_shosanbetsu() =
        captureBatch1aSpot("toyomisaki_konpira_shrine", "sugoroku_batch1b6_04_shosanbetsu.png")

    @Test
    fun captureSugorokuMap_batch1b6_enbetsu() =
        captureBatch1aSpot("enbetsu_fujimi_michinoeki", "sugoroku_batch1b6_05_enbetsu.png")

    @Test
    fun captureSugorokuMap_batch1b6_teshio() =
        captureBatch1aSpot("teshio_michinoeki", "sugoroku_batch1b6_06_teshio.png")

    @Test
    fun captureSugorokuMap_batch1b6_toyotomi() =
        captureBatch1aSpot("anchor_0edcd3c9", "sugoroku_batch1b6_07_toyotomi.png")

    @Test
    fun captureSugorokuMap_batch1b7_yuchi() =
        captureBatch1aSpot("yuchi_station", "sugoroku_batch1b7_01_yuchi.png")

    @Test
    fun captureSugorokuMap_batch1b7_wakkanai() =
        captureBatch1aSpot("anchor_98c6e368", "sugoroku_batch1b7_02_wakkanai.png")

    @Test
    fun captureSugorokuMap_batch1b7_soya() =
        captureBatch1aSpot("soya_cape", "sugoroku_batch1b7_03_soya.png")

    @Test
    fun captureSugorokuMap_batch1b7_soya_hills() =
        captureBatch1aSpot("mt_moima", "sugoroku_batch1b7_04_soya_hills.png")

    @Test
    fun captureSugorokuMap_batch1b7_sarufutsu() =
        captureBatch1aSpot("anchor_8ac53273", "sugoroku_batch1b7_05_sarufutsu.png")

    @Test
    fun captureSugorokuMap_batch1b7_esanuka() =
        captureBatch1aSpot("esanuka_line", "sugoroku_batch1b7_06_esanuka.png")

    @Test
    fun captureSugorokuMap_batch1b7_kitami_kamui() =
        captureBatch1aSpot("kitami_kamui_cape_lighthouse", "sugoroku_batch1b7_07_kitami_kamui.png")

    @Test
    fun captureSugorokuMap_batch1b7_minami_wakkanai() =
        captureBatch1aSpot("minami_wakkanai_station", "sugoroku_batch1b7_08_minami_wakkanai.png")

    @Test
    fun captureSugorokuMap_batch1b8_esashi_eclipse() =
        captureBatch1aSpot("anchor_10ef843c", "sugoroku_batch1b8_01_esashi.png")

    @Test
    fun captureSugorokuMap_batch1b8_oumu_sky_cabin() =
        captureBatch1aSpot("oumu_michinoeki", "sugoroku_batch1b8_02_oumu.png")

    @Test
    fun captureSugorokuMap_batch1b8_okoppe_saruru() =
        captureBatch1aSpot("okoppe_michinoeki", "sugoroku_batch1b8_03_okoppe.png")

    @Test
    fun captureSugorokuMap_batch1b8_mombetsu_harbor() =
        captureBatch1aSpot("port_of_monbetsu", "sugoroku_batch1b8_04_mombetsu.png")

    @Test
    fun captureSugorokuMap_batch1b8_yubetsu_ailand() =
        captureBatch1aSpot("anchor_ec64c2a5", "sugoroku_batch1b8_05_yubetsu.png")

    @Test
    fun captureSugorokuMap_batch1b8_saroma_observatories() =
        captureBatch1aSpot("saroma_lake_observatory", "sugoroku_batch1b8_06_saroma.png")

    @Test
    fun captureSugorokuMap_batch1b8_tokoro_wakka() =
        captureBatch1aSpot("futohoro_bridge", "sugoroku_batch1b8_07_tokoro.png")

    @Test
    fun captureSugorokuMap_batch1b8_wakka_sandspit() =
        captureBatch1aSpot("kimuaneppu_misaki_hamasaroma_line", "sugoroku_batch1b8_08_wakka.png")

    @Test
    fun captureSugorokuMap_batch1b8_saruru_beach() =
        captureBatch1aSpot("saruru_cape", "sugoroku_batch1b8_09_saruru.png")

    @Test
    fun captureSugorokuMap_batch1b9_abashiri_tentozan() =
        captureBatch1aSpot("tentozan_observatory", "sugoroku_batch1b9_01_abashiri.png")

    @Test
    fun captureSugorokuMap_batch1b9_kitahama_tofutsu() =
        captureBatch1aSpot("kitahama_station", "sugoroku_batch1b9_02_kitahama.png")

    @Test
    fun captureSugorokuMap_batch1b9_koshimizu_yamubetsu() =
        captureBatch1aSpot("furetoi_observatory", "sugoroku_batch1b9_03_koshimizu.png")

    @Test
    fun captureSugorokuMap_batch1b9_utoro_shiretoko() =
        captureBatch1aSpot("anchor_75b30268", "sugoroku_batch1b9_04_utoro.png")

    @Test
    fun captureSugorokuMap_batch1b9_shiretoko_furepe() =
        captureBatch1aSpot("furepe_waterfall_observatory", "sugoroku_batch1b9_05_furepe.png")

    @Test
    fun captureSugorokuMap_batch1b9_rausu_kumanoyu() =
        captureBatch1aSpot("shiretoko_rausu_visitor_center", "sugoroku_batch1b9_06_rausu.png")

    @Test
    fun captureSugorokuMap_batch1b9_rausu_michinoeki() =
        captureBatch1aSpot("rausu_michinoeki", "sugoroku_batch1b9_07_rausu_port.png")

    @Test
    fun captureSugorokuMap_batch1b9_seseki_aidomari() =
        captureBatch1aSpot("seseki_hot_spring_low_tide_only", "sugoroku_batch1b9_08_aidomari.png")

    @Test
    fun captureSugorokuMap_batch2a1_kuromatsunai_utasai() =
        captureBatch1aSpot("kuromatsunai_michinoeki", "sugoroku_batch2a1_01_kuromatsunai.png")

    @Test
    fun captureSugorokuMap_batch2a1_suttsu_utasutsu() =
        captureBatch1aSpot("benkei_cape", "sugoroku_batch2a1_02_suttsu_bay.png")

    @Test
    fun captureSugorokuMap_batch2a1_kyowa_horoni() =
        captureBatch1aSpot("horoni_railway_park", "sugoroku_batch2a1_03_kyowa.png")

    @Test
    fun captureSugorokuMap_batch2a1_tomari_kamoenai() =
        captureBatch1aSpot("ryujin_cape", "sugoroku_batch2a1_04_kamoenai.png")

    @Test
    fun captureSugorokuMap_batch2a1_shakotan_cape() =
        captureBatch1aSpot("misaki_no_yu_shakotan", "sugoroku_batch2a1_05_shakotan.png")

    @Test
    fun captureSugorokuMap_batch2a1_otaru_shioya() =
        captureBatch1aSpot("shioya_station", "sugoroku_batch2a1_06_shioya.png")

    @Test
    fun captureSugorokuMap_batch2a2_kyowa_sankaku() =
        captureBatch1aSpot("anchor_889bf6d8", "sugoroku_batch2a2_01_kyowa_sankaku.png")

    @Test
    fun captureSugorokuMap_batch2a2_shakotan_otengu() =
        captureBatch1aSpot("mt_ohtengu", "sugoroku_batch2a2_02_otengu.png")

    @Test
    fun captureSugorokuMap_batch2a2_shakotan_biyano() =
        captureBatch1aSpot("biyano_cape", "sugoroku_batch2a2_03_biyano.png")

    @Test
    fun captureSugorokuMap_batch2a2_yoichi_ebisu() =
        captureBatch1aSpot("ebisu_rock", "sugoroku_batch2a2_04_yoichi_ebisu.png")

    @Test
    fun captureSugorokuMap_batch2a3_kamui_gate() =
        captureBatch1aSpot("kamui_cape", "sugoroku_batch2a3_01_kamui_gate.png")

    @Test
    fun captureSugorokuMap_batch2a3_yoichi_takoana() =
        captureBatch1aSpot("takoana_no_misaki", "sugoroku_batch2a3_02_takoana.png")

    @Test
    fun captureSugorokuMap_batch2a3_funatoriyama_oshoro() =
        captureBatch1aSpot("funatoriyama", "sugoroku_batch2a3_03_oshoro.png")

    @Test
    fun captureSugorokuMap_batch2a3_tomari_tenguyama() =
        captureBatch1aSpot("anchor_15e7f6d0", "sugoroku_batch2a3_04_tomari_tengu.png")

    @Test
    fun captureSugorokuMap_batch2b1_asari() =
        captureBatch1aSpot("asari_station", "sugoroku_batch2b1_01_asari.png")

    @Test
    fun captureSugorokuMap_batch2b1_teine_inaho() =
        captureBatch1aSpot("anchor_be5d351a", "sugoroku_batch2b1_02_teine_inaho.png")

    @Test
    fun captureSugorokuMap_batch2b1_hassamu_shrine() =
        captureBatch1aSpot("anchor_03aa47b3", "sugoroku_batch2b1_03_hassamu.png")

    @Test
    fun captureSugorokuMap_batch2b1_okadama_nakanuma() =
        captureBatch1aSpot("nakanuma_tappy_park", "sugoroku_batch2b1_04_okadama_nakanuma.png")

    @Test
    fun captureSugorokuMap_batch2b1_atsuta_airoado() =
        captureBatch1aSpot("anchor_5c93e415", "sugoroku_batch2b1_05_atsuta_airoado.png")

    @Test
    fun captureSugorokuMap_batch2b1_hamamasu_pirika() =
        captureBatch1aSpot("anchor_43fa375b", "sugoroku_batch2b1_06_hamamasu_pirika.png")

    @Test
    fun captureSugorokuMap_batch2b2_yasosuke() =
        captureBatch1aSpot("mt_yasosuke", "sugoroku_batch2b2_01_yasosuke.png")

    @Test
    fun captureSugorokuMap_batch2b2_ofuyu() =
        captureBatch1aSpot("ofuyu_cape", "sugoroku_batch2b2_02_ofuyu.png")

    @Test
    fun captureSugorokuMap_batch2b2_otodome_dam() =
        captureBatch1aSpot("anchor_b3b60982", "sugoroku_batch2b2_03_otodome_dam.png")

    @Test
    fun captureSugorokuMap_batch2b2_tomamae_fuw() =
        captureBatch1aSpot("tomamae_michinoeki", "sugoroku_batch2b2_04_tomamae_fuw.png")

    @Test
    fun captureSugorokuMap_batch2b3_tamiyasu() =
        captureBatch1aSpot("mt_tamiyasu", "sugoroku_batch2b3_01_tamiyasu.png")

    @Test
    fun captureSugorokuMap_batch2b3_horonobe_n45() =
        captureBatch1aSpot("anchor_03c73480", "sugoroku_batch2b3_02_horonobe_n45.png")

    @Test
    fun captureSugorokuMap_batch2b3_toyotomi() =
        captureBatch1aSpot("toyotomi_station", "sugoroku_batch2b3_03_toyotomi.png")

    @Test
    fun captureSugorokuMap_batch2b3_tomiiso() =
        captureBatch1aSpot("anchor_1f9719fb", "sugoroku_batch2b3_04_tomiiso.png")

    @Test
    fun captureSugorokuMap_batch2b4_moima_higashiura() =
        captureBatch1aSpot("mt_moima", "sugoroku_batch2b4_01_moima.png")

    @Test
    fun captureSugorokuMap_batch2b4_sarufutsu() =
        captureBatch1aSpot("sarufutsu_bridge", "sugoroku_batch2b4_02_sarufutsu.png")

    @Test
    fun captureSugorokuMap_batch2b4_kutcharo() =
        captureBatch1aSpot("kutcharo_campground", "sugoroku_batch2b4_03_kutcharo.png")

    @Test
    fun captureSugorokuMap_batch2b4_toimaki() =
        captureBatch1aSpot("okhotsk_esashi_kita_fishing_port_toimaki", "sugoroku_batch2b4_04_toimaki.png")

    @Test
    fun captureSugorokuMap_batch2b5_okoppe() =
        captureBatch1aSpot("okoppe_michinoeki", "sugoroku_batch2b5_01_okoppe.png")

    @Test
    fun captureSugorokuMap_batch2b5_yubetsu_sango() =
        captureBatch1aSpot("sango_cape", "sugoroku_batch2b5_02_yubetsu_sango.png")

    @Test
    fun captureSugorokuMap_batch2b5_abashiri_masuura() =
        captureBatch1aSpot("masuura_station", "sugoroku_batch2b5_03_abashiri_masuura.png")

    @Test
    fun captureSugorokuMap_batch2b5_rausu_port() =
        captureBatch1aSpot("rausu_fishing_port", "sugoroku_batch2b5_04_rausu_port.png")

    @Test
    fun captureSugorokuMap_batch2c1_tomari_sakazuki() =
        captureBatch1aSpot("anchor_889bf6d8", "sugoroku_batch2c1_01_tomari_sakazuki.png")

    @Test
    fun captureSugorokuMap_batch2c1_ubaranai() =
        captureBatch1aSpot("anchor_85e34edb", "sugoroku_batch2c1_02_ubaranai.png")

    @Test
    fun captureSugorokuMap_batch2c1_iwaobetsu() =
        captureBatch1aSpot("anchor_a8337107", "sugoroku_batch2c1_03_iwaobetsu.png")

    @Test
    fun captureSugorokuMap_batch2c1_seseki() =
        captureBatch1aSpot("seseki_hot_spring", "sugoroku_batch2c1_04_seseki.png")

    @Test
    fun captureSugorokuMap_batch2c2_soya_port() =
        captureBatch1aSpot("soya_port", "sugoroku_batch2c2_01_soya_port.png")

    @Test
    fun captureSugorokuMap_batch2c2_reindeer() =
        captureBatch1aSpot("reindeer_ranch", "sugoroku_batch2c2_02_reindeer.png")

    @Test
    fun captureSugorokuMap_batch2c2_shari_chomin() =
        captureBatch1aSpot("shari_chomin_park", "sugoroku_batch2c2_03_shari_chomin.png")

    @Test
    fun captureSugorokuMap_batch2c2_obira_otodome() =
        captureBatch1aSpot("boyodai_observatory", "sugoroku_batch2c2_04_boyodai.png")

    @Test
    fun captureSugorokuMap_batch2c3_hamamasu_shelter() =
        captureBatch1aSpot("mt_poronai", "sugoroku_batch2c3_01_hamamasu_shelter.png")

    @Test
    fun captureSugorokuMap_batch2c3_obira_wheat() =
        captureBatch1aSpot("anchor_f8ef8af5", "sugoroku_batch2c3_02_obira_wheat.png")

    @Test
    fun captureSugorokuMap_batch2c4_hamamasu_mirror() =
        captureBatch1aSpot("anchor_cc69268c", "sugoroku_batch2c4_01_hamamasu_mirror.png")

    @Test
    fun captureSugorokuMap_batch2c4_shiretoko_pass_e() =
        captureBatch1aSpot("shiretoko_pass_observatory", "sugoroku_batch2c4_02_shiretoko_pass_e.png")

    @Test
    fun captureSugorokuMap_batch2c5_esashi_kelp() =
        captureBatch1aSpot("okhotsk_esashi_fishing_port_yamausu", "sugoroku_batch2c5_01_esashi_kelp.png")

    @Test
    fun captureSugorokuMap_batch2c5_furubira_tarako() =
        captureBatch1aSpot("anchor_855ab5e8", "sugoroku_batch2c5_02_furubira_tarako.png")

    @Test
    fun captureSugorokuMap_batch2c6_obira_snowplow() =
        captureBatch1aSpot("anchor_e9a4b320", "sugoroku_batch2c6_01_obira_snowplow.png")

    @Test
    fun captureSugorokuMap_batch2c6_horonobe_gentians() =
        captureBatch1aSpot("horonobe_visitor_center", "sugoroku_batch2c6_02_horonobe_gentians.png")

    @Test
    fun captureSugorokuMap_batch2c7_obira_rice_rack() =
        captureBatch1aSpot("anchor_b3b60982", "sugoroku_batch2c7_01_obira_rice_rack.png")

    @Test
    fun captureSugorokuMap_batch2c7_abashiri_futatsuiwa() =
        captureBatch1aSpot("anchor_b26344fd", "sugoroku_batch2c7_02_abashiri_futatsuiwa.png")

    @Test
    fun captureSugorokuMap_batch2c8_saroma_garland() =
        captureBatch1aSpot("piraoro_observatory", "sugoroku_batch2c8_01_saroma_garland.png")

    @Test
    fun captureSugorokuMap_batch2c8_sarufutsu_mizubasho() =
        captureBatch1aSpot("sarufutsu_bridge", "sugoroku_batch2c8_02_sarufutsu_mizubasho.png")

    @Test
    fun captureSugorokuMap_batch2c8_obira_log_bridge() =
        captureBatch1aSpot("anchor_9fcee01e", "sugoroku_batch2c8_03_obira_log_bridge.png")

    @Test
    fun captureSugorokuMap_batch2c9_atsuta_trillium() =
        captureBatch1aSpot("mt_yasosuke", "sugoroku_batch2c9_01_atsuta_trillium.png")

    @Test
    fun captureSugorokuMap_batch2c9_abashiri_ubaranai() =
        captureBatch1aSpot("anchor_85e34edb", "sugoroku_batch2c9_02_abashiri_ubaranai.png")

    @Test
    fun captureSugorokuMap_batch2c9_yubetsu_windmill() =
        captureBatch1aSpot("kamiyubetsu_tulip_park", "sugoroku_batch2c9_03_yubetsu_windmill.png")

    @Test
    fun captureSugorokuMap_batch2c10_monbetsu_ryuhyo() =
        captureBatch1aSpot("anchor_a97ec43f", "sugoroku_batch2c10_01_monbetsu_ryuhyo.png")

    @Test
    fun captureSugorokuMap_batch2c10_wakkanai_tomiiso() =
        captureBatch1aSpot("anchor_1f9719fb", "sugoroku_batch2c10_02_wakkanai_tomiiso.png")

    @Test
    fun captureSugorokuMap_batch2c10_esashi_otoineppu() =
        captureBatch1aSpot("otoineppu_cape", "sugoroku_batch2c10_03_esashi_otoineppu.png")

    @Test
    fun captureSugorokuMap_batch2c11_shari_oshinkoshin() =
        captureBatch1aSpot("oshinkoshinno_falls", "sugoroku_batch2c11_01_shari_oshinkoshin.png")

    @Test
    fun captureSugorokuMap_batch2c12_esashi_menashidomari() =
        captureBatch1aSpot("menashidomari_cape", "sugoroku_batch2c12_01_esashi_menashidomari.png")

    @Test
    fun captureSugorokuMap_batch2c12_okoppe_saruru() =
        captureBatch1aSpot("saruru_fishing_port", "sugoroku_batch2c12_02_okoppe_saruru.png")

    @Test
    fun captureSugorokuMap_batch2c13_tenpoku_sarukotsu() =
        captureBatch1aSpot("tenpoku_sarukotsu_bridge", "sugoroku_batch2c13_01_tenpoku_sarukotsu.png")

    @Test
    fun captureSugorokuMap_batch2c13_tokoro_futohoro() =
        captureBatch1aSpot("futohoro_bridge", "sugoroku_batch2c13_02_tokoro_futohoro.png")

    @Test
    fun captureSugorokuMap_phase1_kamoenai_ryujin() =
        captureBatch1aSpot("ryujin_cape", "sugoroku_phase1_01_kamoenai_ryujin.png")

    @Test
    fun captureSugorokuMap_phase1_abashiri_masuura() =
        captureBatch1aSpot("masuura_station", "sugoroku_phase1_02_abashiri_masuura.png")

    @Test
    fun captureSugorokuMap_prototypeRankoshiRegional() {
        val node = HokkaidoAct1Route.getNodeById("anchor_1c34fc36") ?: HokkaidoAct1Route.startNode
        composeTestRule.setContent {
            SugorokuMapContent(
                uiState = SugorokuMapUiState(
                    progress = SugorokuProgress(currentStepIndex = node.stepIndex),
                    currentNode = node,
                ),
                onBack = {},
                onSelectNode = {},
                onDismissDialog = {},
            )
        }
        composeTestRule.onNodeWithTag("DebugScrollLockButton").performClick()
        composeTestRule.waitForIdle()
        repeat(6) {
            composeTestRule.onNodeWithContentDescription("縮小").performClick()
            composeTestRule.waitForIdle()
        }
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_prototype_rankoshi_regional.png")

        repeat(8) {
            composeTestRule.onNodeWithContentDescription("縮小").performClick()
            composeTestRule.waitForIdle()
        }
        composeTestRule.onNodeWithTag("SugorokuLandmarkAnimCanvas").performTouchInput {
            swipe(
                start = Offset(centerX + 145.dp.toPx(), centerY + 60.dp.toPx()),
                end = Offset(centerX - 145.dp.toPx(), centerY - 60.dp.toPx()),
                durationMillis = 260,
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("build/outputs/roborazzi/sugoroku_prototype_rankoshi_yotei_wide.png")
    }
}
