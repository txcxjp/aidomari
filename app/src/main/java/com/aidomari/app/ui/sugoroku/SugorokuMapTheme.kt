package com.aidomari.app.ui.sugoroku

import androidx.compose.ui.graphics.Color
import com.aidomari.app.domain.model.HighwayCategory

/**
 * Visual styling theme for the Hokkaido Sugoroku Map.
 * Provides unified color palettes with gentle storybook watercolor tones,
 * and allows clean switching for future day/night or seasonal variations.
 */
data class SugorokuMapTheme(
    val landColor: Color = Color(0xFFFBF8EE), // Warm drawing-paper cream base
    val beachColor: Color = Color(0xFFF4E4BE), // Warm sunny sandy shore & riverbank trim
    val waveColor: Color = Color(0xFFCCF2FF), // Trial-C playful cyan-white water ripple foam
    val borderColor: Color = Color(0xFF23282E), // Fineliner charcoal ink matching landmark outlines
    val lakeWaterColor: Color = Color(0xFF79CDF7), // Bright Trial-C marker sky-blue river & lake
    val oceanColor: Color = Color(0xFF79CDF7), // Bright Trial-C marker sky-blue sea
    val travelRouteColor: Color = Color(0xFFF39C12), // Warm golden-amber route highlight (overview)
    val travelRouteBorderColor: Color = Color(0xFF2C2520), // Crisp hand-drawn pen ink trail border
    val travelRouteBedColor: Color = Color(0xFFFFF2D4), // Warm sunlit footpath cream surface
    val nationalHighwayColor: Color = Color(0xFFD4A373), // Warm ochre auxiliary highway
    val scenicRoadColor: Color = Color(0xFFA3B18A), // Soft sage auxiliary road
    val prefecturalRoadColor: Color = Color(0xFFD6C7B2), // Warm sand-taupe auxiliary road
    val standardRoadBedColor: Color = Color(0xFFFAF6EC), // Subtle paper-toned auxiliary road
    val standardRoadBorderColor: Color = Color(0xFFD8D2C2), // Soft auxiliary road guide border
) {
    fun roadColor(category: HighwayCategory): Color = when (category) {
        HighwayCategory.TRAVEL_ROUTE -> travelRouteColor
        HighwayCategory.NATIONAL_HIGHWAY -> nationalHighwayColor
        HighwayCategory.SCENIC_ROAD -> scenicRoadColor
        HighwayCategory.PREFECTURAL_ROAD -> prefecturalRoadColor
    }

    fun roadBorderColor(category: HighwayCategory): Color = when (category) {
        HighwayCategory.TRAVEL_ROUTE -> travelRouteBorderColor
        else -> standardRoadBorderColor
    }

    fun roadBedColor(category: HighwayCategory): Color = when (category) {
        HighwayCategory.TRAVEL_ROUTE -> travelRouteBedColor
        else -> standardRoadBedColor
    }

    companion object {
        val Default = SugorokuMapTheme()

        val Evening = SugorokuMapTheme(
            landColor = Color(0xFF9EBA8D),
            oceanColor = Color(0xFF78909C),
            lakeWaterColor = Color(0xFF78909C),
            travelRouteColor = Color(0xFFFFB74D),
            travelRouteBorderColor = Color(0xFFD84315),
        )

        val Night = SugorokuMapTheme(
            landColor = Color(0xFF37474F),
            oceanColor = Color(0xFF263238),
            lakeWaterColor = Color(0xFF263238),
            borderColor = Color(0xFF455A64),
            beachColor = Color(0xFF546E7A),
            waveColor = Color(0xFF37474F),
            travelRouteColor = Color(0xFFFFD54F),
            travelRouteBorderColor = Color(0xFFFF8F00),
        )
    }
}
