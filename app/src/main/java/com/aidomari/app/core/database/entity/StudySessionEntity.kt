package com.aidomari.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import com.aidomari.app.domain.model.StudyDirection

@Entity(
    tableName = "study_sessions",
    primaryKeys = ["deck_id", "study_direction"],
    foreignKeys = [
        ForeignKey(
            entity = DeckEntity::class,
            parentColumns = ["id"],
            childColumns = ["deck_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class StudySessionEntity(
    @ColumnInfo(name = "deck_id")
    val deckId: String,
    @ColumnInfo(name = "part_index")
    val partIndex: Int = 0,
    @ColumnInfo(name = "current_card_index")
    val currentCardIndex: Int = 0,
    @ColumnInfo(name = "queue_card_ids_json")
    val queueCardIdsJson: String = "[]",
    @ColumnInfo(name = "retry_card_ids_json")
    val retryCardIdsJson: String = "[]",
    @ColumnInfo(name = "is_completed")
    val isCompleted: Boolean = false,
    @ColumnInfo(name = "last_studied_at")
    val lastStudiedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "completed_part_indices_json")
    val completedPartIndicesJson: String = "[]",
    @ColumnInfo(name = "study_direction", defaultValue = "TERM_TO_DESCRIPTION")
    val studyDirection: String = StudyDirection.TERM_TO_DESCRIPTION.name,
    @ColumnInfo(name = "is_retry_round")
    val isRetryRound: Boolean = false,
    @ColumnInfo(name = "carried_over_card_ids_json")
    val carriedOverCardIdsJson: String = "[]",
    @ColumnInfo(name = "round_total_count")
    val roundTotalCount: Int? = null,
    @ColumnInfo(name = "round_completed_count")
    val roundCompletedCount: Int? = null,
)
