package com.smartstudy.ai.domain.repository

import com.smartstudy.ai.domain.model.AcademicPath
import com.smartstudy.ai.domain.model.ChallengeQuestion
import com.smartstudy.ai.domain.model.CodeRun
import com.smartstudy.ai.domain.model.ExternalMark
import com.smartstudy.ai.domain.model.LearningSettings
import com.smartstudy.ai.domain.model.ModuleSummary
import com.smartstudy.ai.domain.model.NewModule
import com.smartstudy.ai.domain.model.OnboardingInput
import com.smartstudy.ai.domain.model.ProgressSummary
import com.smartstudy.ai.domain.model.Rating
import com.smartstudy.ai.domain.model.SelfMark
import com.smartstudy.ai.domain.model.StudyCard
import com.smartstudy.ai.domain.model.TodayChallenge
import com.smartstudy.ai.domain.model.UserProfile
import kotlinx.coroutines.flow.Flow

interface ProfileRepository {
    /** Null until onboarding has saved a profile. */
    fun observeProfile(): Flow<UserProfile?>
    fun observeSettings(): Flow<LearningSettings>
    suspend fun completeOnboarding(input: OnboardingInput)
    suspend fun updateSettings(settings: LearningSettings)
}

interface StudyRepository {
    fun observeModules(): Flow<List<ModuleSummary>>
    fun observeAcademicPath(): Flow<AcademicPath?>
    suspend fun addModule(module: NewModule): Result<Unit>
    suspend fun renameModule(id: String, name: String)
    suspend fun deleteModule(id: String)

    fun observeDueCardCount(): Flow<Int>
    suspend fun dueCards(limit: Int): List<StudyCard>
    suspend fun card(id: String): StudyCard?
    suspend fun bookmarkedCards(): List<StudyCard>
    suspend fun rateCard(cardId: String, rating: Rating, secondsSpent: Long)
    suspend fun setBookmarked(cardId: String, bookmarked: Boolean)
    suspend fun reportCard(cardId: String, note: String)

    /** Removes the sample module that older versions added, keeping the student's own modules. */
    suspend fun removeSampleModules()
}

interface ChallengeRepository {
    /** Builds today's challenge if it does not exist yet, then returns its id. */
    suspend fun ensureTodayChallenge(): String
    fun observeTodayChallenge(): Flow<TodayChallenge?>
    suspend fun submitAnswer(
        challengeId: String,
        questionId: String,
        answerText: String?,
        selectedOption: Int?,
        selfMark: SelfMark?,
        startedAt: Long,
        external: ExternalMark? = null,
        codeRun: CodeRun? = null,
    )
    suspend fun skipQuestion(challengeId: String, questionId: String)

    /** Unanswered questions from earlier days; answering one marks it in its own day's challenge. */
    fun observeCatchUp(): Flow<List<ChallengeQuestion>>

    /**
     * Fills a short question bank with clearly labelled AI practice questions made from the
     * student's lecture pages, then tops up today's challenge. Returns how many were added.
     */
    suspend fun generatePractice(): Result<Int>
}

interface ProgressRepository {
    fun observeSummary(): Flow<ProgressSummary>
}
