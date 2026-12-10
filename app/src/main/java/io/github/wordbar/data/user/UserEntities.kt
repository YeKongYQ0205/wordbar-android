package io.github.wordbar.data.user

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "word_progress",
    indices = [
        Index(value = ["mastery"], name = "idx_progress_mastery"),
        Index(value = ["is_favorite"], name = "idx_progress_favorite"),
    ],
)
data class WordProgressEntity(
    @PrimaryKey
    @ColumnInfo(name = "word_lower")
    val wordLower: String,
    @ColumnInfo(name = "mastery")
    val mastery: String, // NEW | UNKNOWN | KNOWN
    @ColumnInfo(name = "is_favorite")
    val isFavorite: Boolean,
    @ColumnInfo(name = "seen_count")
    val seenCount: Int,
    @ColumnInfo(name = "unknown_streak")
    val unknownStreak: Int,
    @ColumnInfo(name = "last_updated_millis")
    val lastUpdatedMillis: Long,
)

@Entity(tableName = "daily_stats")
data class DailyStatEntity(
    @PrimaryKey
    @ColumnInfo(name = "date_key")
    val dateKey: String,
    @ColumnInfo(name = "shown_count")
    val shownCount: Int,
    @ColumnInfo(name = "marked_count")
    val markedCount: Int,
)

@Entity(tableName = "custom_books")
data class CustomBookEntity(
    @PrimaryKey
    @ColumnInfo(name = "dict_key")
    val dictKey: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "word_count")
    val wordCount: Int,
    @ColumnInfo(name = "created_millis")
    val createdMillis: Long,
)

@Entity(
    tableName = "custom_words",
    indices = [
        Index(value = ["dict_key", "seq_index"], name = "idx_custom_dict_seq"),
        Index(value = ["word_lower"], name = "idx_custom_word_lower"),
    ],
)
data class CustomWordEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,
    @ColumnInfo(name = "dict_key")
    val dictKey: String,
    @ColumnInfo(name = "seq_index")
    val seqIndex: Int,
    @ColumnInfo(name = "word")
    val word: String,
    @ColumnInfo(name = "word_lower")
    val wordLower: String,
    @ColumnInfo(name = "us_phonetic")
    val usPhonetic: String,
    @ColumnInfo(name = "uk_phonetic")
    val ukPhonetic: String,
    @ColumnInfo(name = "trans_json")
    val transJson: String,
    @ColumnInfo(name = "sents_json")
    val sentsJson: String,
    @ColumnInfo(name = "exams_json")
    val examsJson: String,
)
