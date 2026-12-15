package com.smartstudy.ai.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.Index
import androidx.room.PrimaryKey
import com.smartstudy.ai.domain.model.SyncState

/*
 * Identity and the University > Faculty > Programme > Year > Semester > Module tree.
 * Ids are device-generated UUID strings so offline inserts never collide with server rows.
 * Syncable rows carry updatedAt / deletedAt (soft delete) / syncState.
 */

@Entity(tableName = "users", indices = [Index(value = ["email"], unique = true)])
data class UserEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val email: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val syncState: SyncState = SyncState.LOCAL,
)

@Entity(
    tableName = "user_preferences",
    foreignKeys = [ForeignKey(UserEntity::class, ["id"], ["userId"], onDelete = CASCADE)],
)
data class UserPreferencesEntity(
    @PrimaryKey val userId: String,
    /** Learning interactions per day, 1..16. */
    val notificationsPerDay: Int = 10,
    /** Minutes after midnight. */
    val activeStartMinute: Int = 7 * 60,
    val activeEndMinute: Int = 21 * 60 + 30,
    val quietStartMinute: Int = 22 * 60,
    val quietEndMinute: Int = 6 * 60 + 30,
    /** Daily challenge size; the engine never goes below 10. */
    val dailyQuestionTarget: Int = 10,
    val dailyStudyMinutes: Int = 20,
    val floatingCardsEnabled: Boolean = false,
    val leaderboardOptIn: Boolean = false,
    val updatedAt: Long,
    val syncState: SyncState = SyncState.LOCAL,
)

@Entity(
    tableName = "universities",
    foreignKeys = [ForeignKey(UserEntity::class, ["id"], ["userId"], onDelete = CASCADE)],
    indices = [Index("userId"), Index(value = ["userId", "name"], unique = true)],
)
data class UniversityEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val name: String,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val syncState: SyncState = SyncState.LOCAL,
)

@Entity(
    tableName = "faculties",
    foreignKeys = [ForeignKey(UniversityEntity::class, ["id"], ["universityId"], onDelete = CASCADE)],
    indices = [Index("universityId"), Index(value = ["universityId", "name"], unique = true)],
)
data class FacultyEntity(
    @PrimaryKey val id: String,
    val universityId: String,
    val name: String,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val syncState: SyncState = SyncState.LOCAL,
)

@Entity(
    tableName = "programmes",
    foreignKeys = [ForeignKey(FacultyEntity::class, ["id"], ["facultyId"], onDelete = CASCADE)],
    indices = [Index("facultyId"), Index(value = ["facultyId", "name"], unique = true)],
)
data class ProgrammeEntity(
    @PrimaryKey val id: String,
    val facultyId: String,
    val name: String,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val syncState: SyncState = SyncState.LOCAL,
)

@Entity(
    tableName = "academic_years",
    foreignKeys = [ForeignKey(ProgrammeEntity::class, ["id"], ["programmeId"], onDelete = CASCADE)],
    indices = [Index("programmeId"), Index(value = ["programmeId", "label"], unique = true)],
)
data class AcademicYearEntity(
    @PrimaryKey val id: String,
    val programmeId: String,
    /** For example "Year 4" or "2026". */
    val label: String,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val syncState: SyncState = SyncState.LOCAL,
)

@Entity(
    tableName = "semesters",
    foreignKeys = [ForeignKey(AcademicYearEntity::class, ["id"], ["academicYearId"], onDelete = CASCADE)],
    indices = [Index("academicYearId"), Index(value = ["academicYearId", "label"], unique = true)],
)
data class SemesterEntity(
    @PrimaryKey val id: String,
    val academicYearId: String,
    val label: String,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val syncState: SyncState = SyncState.LOCAL,
)

@Entity(
    tableName = "modules",
    foreignKeys = [ForeignKey(SemesterEntity::class, ["id"], ["semesterId"], onDelete = CASCADE)],
    indices = [Index("semesterId"), Index(value = ["semesterId", "code"], unique = true)],
)
data class ModuleEntity(
    @PrimaryKey val id: String,
    val semesterId: String,
    val code: String,
    val name: String,
    @ColumnInfo(defaultValue = "0") val isProgramming: Boolean = false,
    /** Index into the theme's module accent palette. */
    val colorIndex: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val syncState: SyncState = SyncState.LOCAL,
)
