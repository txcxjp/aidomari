package com.aidomari.app.domain.model

data class SugorokuProgress(
    val id: String = "default_progress",
    val currentStepIndex: Int = 0,
    val currentProgressInStep: Int = 0,
    val targetQuestionsPerStep: Int = 1,
    val totalQuestionsAnswered: Int = 0,
    val totalDistanceMeters: Float = 0.0f,
    val visitedNodeIds: Set<String> = setOf("hakodateyama"),
    val updatedAt: Long = System.currentTimeMillis(),
    val lastCelebratedStepIndex: Int = 0,
) {
    val progressRatioInStep: Float
        get() = if (targetQuestionsPerStep > 0) {
            (currentProgressInStep.toFloat() / targetQuestionsPerStep).coerceIn(0f, 1f)
        } else {
            0f
        }

    fun resetProgress(): SugorokuProgress = copy(
        currentStepIndex = 0,
        currentProgressInStep = 0,
        totalDistanceMeters = 0.0f,
        totalQuestionsAnswered = 0,
        visitedNodeIds = setOf(HokkaidoAct1Route.startNode.id),
        updatedAt = System.currentTimeMillis(),
        lastCelebratedStepIndex = 0,
    )

    fun advanceByQuestions(
        questionsDelta: Int,
        maxStepIndex: Int = HokkaidoAct1Route.maxStepIndex,
    ): SugorokuProgress {
        if (questionsDelta <= 0) return this

        val target = targetQuestionsPerStep.coerceAtLeast(1)
        val totalAnswered = totalQuestionsAnswered + questionsDelta
        val accumulated = currentProgressInStep + questionsDelta
        val stepsToAdvance = accumulated / target
        val remainder = accumulated % target

        val newStep = (currentStepIndex + stepsToAdvance).coerceAtMost(maxStepIndex)
        val newVisited = visitedNodeIds.toMutableSet()
        for (s in currentStepIndex..newStep) {
            HokkaidoAct1Route.getNodeByStepIndex(s)?.let {
                newVisited.add(it.id)
            }
        }

        val finalProgressInStep = if (newStep >= maxStepIndex) 0 else remainder

        return copy(
            currentStepIndex = newStep,
            currentProgressInStep = finalProgressInStep,
            totalQuestionsAnswered = totalAnswered,
            visitedNodeIds = newVisited,
            updatedAt = System.currentTimeMillis(),
        )
    }

    companion object {
        fun serializeVisitedNodeIdsJson(ids: Set<String>): String =
            if (ids.isEmpty()) {
                "[]"
            } else {
                ids.joinToString(prefix = "[\"", separator = "\",\"", postfix = "\"]")
            }

        fun parseVisitedNodeIdsJson(raw: String): Set<String> = try {
            val trimmed = raw.trim().removePrefix("[").removeSuffix("]")
            if (trimmed.isBlank()) {
                emptySet()
            } else {
                trimmed.split(",")
                    .map { it.trim().removeSurrounding("\"") }
                    .filter { it.isNotBlank() }
                    .toSet()
            }
        } catch (_: Exception) {
            emptySet()
        }
    }
}
