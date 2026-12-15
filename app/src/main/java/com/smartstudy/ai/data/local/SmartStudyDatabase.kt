package com.smartstudy.ai.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.smartstudy.ai.data.local.dao.ChallengeDao
import com.smartstudy.ai.data.local.dao.CodingDao
import com.smartstudy.ai.data.local.dao.ContentDao
import com.smartstudy.ai.data.local.dao.DocumentDao
import com.smartstudy.ai.data.local.dao.InsightDao
import com.smartstudy.ai.data.local.dao.NotificationLogDao
import com.smartstudy.ai.data.local.dao.PaperDao
import com.smartstudy.ai.data.local.dao.ExamDao
import com.smartstudy.ai.data.local.dao.HierarchyDao
import com.smartstudy.ai.data.local.dao.LearningCardDao
import com.smartstudy.ai.data.local.dao.ProgressDao
import com.smartstudy.ai.data.local.dao.RevisionDao
import com.smartstudy.ai.data.local.dao.UserDao
import com.smartstudy.ai.data.local.entity.AcademicYearEntity
import com.smartstudy.ai.data.local.entity.AchievementEntity
import com.smartstudy.ai.data.local.entity.AnswerEvaluationEntity
import com.smartstudy.ai.data.local.entity.CodingSubmissionEntity
import com.smartstudy.ai.data.local.entity.DailyChallengeEntity
import com.smartstudy.ai.data.local.entity.DailyChallengeItemEntity
import com.smartstudy.ai.data.local.entity.DefinitionEntity
import com.smartstudy.ai.data.local.entity.DocumentEntity
import com.smartstudy.ai.data.local.entity.DocumentPageEntity
import com.smartstudy.ai.data.local.entity.ExamPaperEntity
import com.smartstudy.ai.data.local.entity.ExamQuestionEntity
import com.smartstudy.ai.data.local.entity.FacultyEntity
import com.smartstudy.ai.data.local.entity.FlashcardEntity
import com.smartstudy.ai.data.local.entity.LearningCardEntity
import com.smartstudy.ai.data.local.entity.LearningSessionEntity
import com.smartstudy.ai.data.local.entity.MarkingGuideEntity
import com.smartstudy.ai.data.local.entity.ModuleEntity
import com.smartstudy.ai.data.local.entity.NotificationLogEntity
import com.smartstudy.ai.data.local.entity.PerformanceStatEntity
import com.smartstudy.ai.data.local.entity.ProgrammeEntity
import com.smartstudy.ai.data.local.entity.QuestionAttemptEntity
import com.smartstudy.ai.data.local.entity.RevisionScheduleEntity
import com.smartstudy.ai.data.local.entity.SemesterEntity
import com.smartstudy.ai.data.local.entity.StudyGoalEntity
import com.smartstudy.ai.data.local.entity.TopicEntity
import com.smartstudy.ai.data.local.entity.UniversityEntity
import com.smartstudy.ai.data.local.entity.UserEntity
import com.smartstudy.ai.data.local.entity.UserPreferencesEntity
import com.smartstudy.ai.data.local.entity.XpTransactionEntity

/**
 * 29 tables. Version 1 ships in Phase 1; every later schema change adds a numbered
 * Migration in [Migrations] and a MigrationTestHelper test — never destructive fallback.
 */
@Database(
    version = 1,
    exportSchema = true,
    entities = [
        UserEntity::class, UserPreferencesEntity::class,
        UniversityEntity::class, FacultyEntity::class, ProgrammeEntity::class,
        AcademicYearEntity::class, SemesterEntity::class, ModuleEntity::class,
        DocumentEntity::class, DocumentPageEntity::class, TopicEntity::class, DefinitionEntity::class,
        LearningCardEntity::class, FlashcardEntity::class,
        ExamPaperEntity::class, ExamQuestionEntity::class, MarkingGuideEntity::class,
        DailyChallengeEntity::class, DailyChallengeItemEntity::class,
        QuestionAttemptEntity::class, AnswerEvaluationEntity::class, CodingSubmissionEntity::class,
        RevisionScheduleEntity::class, LearningSessionEntity::class, StudyGoalEntity::class,
        NotificationLogEntity::class, AchievementEntity::class, XpTransactionEntity::class,
        PerformanceStatEntity::class,
    ],
)
abstract class SmartStudyDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun hierarchyDao(): HierarchyDao
    abstract fun learningCardDao(): LearningCardDao
    abstract fun revisionDao(): RevisionDao
    abstract fun examDao(): ExamDao
    abstract fun challengeDao(): ChallengeDao
    abstract fun progressDao(): ProgressDao
    abstract fun documentDao(): DocumentDao
    abstract fun contentDao(): ContentDao
    abstract fun paperDao(): PaperDao
    abstract fun notificationLogDao(): NotificationLogDao
    abstract fun insightDao(): InsightDao
    abstract fun codingDao(): CodingDao

    companion object {
        const val NAME = "smartstudy.db"
    }
}

/** Register new migrations here as the schema grows (MIGRATION_1_2, ...). */
object Migrations {
    val ALL: Array<androidx.room.migration.Migration> = emptyArray()
}
