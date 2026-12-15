package com.smartstudy.ai.work

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import androidx.hilt.work.HiltWorker
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.data.remote.ApiClient
import com.smartstudy.ai.data.remote.ApiException
import com.smartstudy.ai.data.remote.PushBody
import com.smartstudy.ai.data.remote.SyncRow
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Backs up and restores study data through the server. Rows are copied column by column, so
 * new columns sync without code changes. The newer row (by its change time) wins.
 * Order matters: parents before children, so foreign keys hold on restore.
 */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val db: SmartStudyDatabase,
    private val api: ApiClient,
    private val settings: AppSettings,
) : CoroutineWorker(context, params) {

    private data class Spec(val table: String, val keys: List<String>, val changedAt: String)

    private val specs = listOf(
        Spec("universities", listOf("id"), "updatedAt"), Spec("faculties", listOf("id"), "updatedAt"),
        Spec("programmes", listOf("id"), "updatedAt"), Spec("academic_years", listOf("id"), "updatedAt"),
        Spec("semesters", listOf("id"), "updatedAt"), Spec("modules", listOf("id"), "updatedAt"),
        Spec("user_preferences", listOf("userId"), "updatedAt"), Spec("topics", listOf("id"), "updatedAt"),
        Spec("learning_cards", listOf("id"), "updatedAt"), Spec("flashcards", listOf("id"), "updatedAt"),
        Spec("exam_papers", listOf("id"), "updatedAt"), Spec("exam_questions", listOf("id"), "updatedAt"),
        Spec("marking_guides", listOf("id"), "updatedAt"),
        Spec("question_attempts", listOf("id"), "startedAt"), Spec("answer_evaluations", listOf("id"), "createdAt"),
        Spec("revision_schedules", listOf("itemType", "itemId"), "lastReviewedAt"),
        Spec("xp_transactions", listOf("id"), "createdAt"), Spec("achievements", listOf("id"), "unlockedAt"),
        Spec("study_goals", listOf("id"), "updatedAt"),
    )
    private val order = specs.withIndex().associate { it.value.table to it.index }

    override suspend fun doWork(): Result {
        if (!api.isSignedIn || settings.currentUserId.first() == null) return Result.success()
        val userId = settings.requireUserId()
        val prefs = applicationContext.getSharedPreferences("sync_state", Context.MODE_PRIVATE)
        val sql = db.openHelper.writableDatabase
        return try {
            // Push everything changed since the last successful push.
            val since = prefs.getLong("pushed_until", 0L)
            val startedAt = System.currentTimeMillis()
            val rows = specs.flatMap { spec -> read(sql, spec, since) }
            rows.chunked(500).forEach { api.push(PushBody(it)) }
            prefs.edit().putLong("pushed_until", startedAt).apply()

            // Pull changes made on other devices.
            var seq = settings.syncSeq()
            do {
                val page = api.pull(seq)
                db.runInTransaction {
                    page.rows.sortedBy { order[it.table] ?: Int.MAX_VALUE }.forEach { r -> runCatching { write(sql, r, userId) } }
                }
                seq = page.serverSeq
                settings.setSyncSeq(seq)
            } while (page.hasMore)
            Result.success()
        } catch (e: ApiException) {
            if (e.offline) Result.retry() else Result.failure()
        }
    }

    private fun read(sql: SupportSQLiteDatabase, spec: Spec, since: Long): List<SyncRow> {
        val out = mutableListOf<SyncRow>()
        sql.query("SELECT * FROM ${spec.table} WHERE ${spec.changedAt} > ?", arrayOf<Any>(since)).use { c ->
            while (c.moveToNext()) {
                val map = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
                for (i in 0 until c.columnCount) {
                    map[c.getColumnName(i)] = when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> JsonNull
                        Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(c.getLong(i))
                        Cursor.FIELD_TYPE_FLOAT -> JsonPrimitive(c.getDouble(i))
                        Cursor.FIELD_TYPE_BLOB -> JsonNull // no blobs in synced tables
                        else -> JsonPrimitive(c.getString(i))
                    }
                }
                val id = spec.keys.joinToString("|") { (map[it] as? JsonPrimitive)?.content.orEmpty() }
                val changed = (map[spec.changedAt] as? JsonPrimitive)?.longOrNull ?: 0L
                out += SyncRow(spec.table, id, changed, data = JsonObject(map))
            }
        }
        return out
    }

    /** Update if present and older, else insert. Never REPLACE: that would cascade-delete children. */
    private fun write(sql: SupportSQLiteDatabase, row: SyncRow, localUserId: String) {
        val spec = specs.firstOrNull { it.table == row.table } ?: return
        val values = ContentValues()
        for ((k, v) in row.data) {
            when {
                k == "userId" -> values.put(k, localUserId) // restore onto this phone's profile
                v is JsonNull -> values.putNull(k)
                v is JsonPrimitive && v.isString -> values.put(k, v.content)
                v is JsonPrimitive && v.longOrNull != null -> values.put(k, v.longOrNull)
                v is JsonPrimitive && v.doubleOrNull != null -> values.put(k, v.doubleOrNull)
                v is JsonPrimitive && v.booleanOrNull != null -> values.put(k, if (v.booleanOrNull == true) 1 else 0)
            }
        }
        val where = spec.keys.joinToString(" AND ") { "$it = ?" }
        val args = spec.keys.map { values.getAsString(it) }.toTypedArray()
        val newer = "$where AND (${spec.changedAt} IS NULL OR ${spec.changedAt} < ?)"
        val updated = sql.update(spec.table, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE, values, newer, args + row.updatedAt.toString())
        if (updated == 0) sql.insert(spec.table, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE, values)
    }
}
