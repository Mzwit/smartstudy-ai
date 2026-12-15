package com.smartstudy.ai.data.repository

import androidx.room.withTransaction
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.local.entity.AcademicYearEntity
import com.smartstudy.ai.data.local.entity.FacultyEntity
import com.smartstudy.ai.data.local.entity.ModuleEntity
import com.smartstudy.ai.data.local.entity.ProgrammeEntity
import com.smartstudy.ai.data.local.entity.SemesterEntity
import com.smartstudy.ai.data.local.entity.UniversityEntity
import com.smartstudy.ai.data.local.entity.UserEntity
import com.smartstudy.ai.data.local.entity.UserPreferencesEntity
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.domain.model.LearningSettings
import com.smartstudy.ai.domain.model.OnboardingInput
import com.smartstudy.ai.domain.model.UserProfile
import com.smartstudy.ai.domain.repository.ProfileRepository
import com.smartstudy.ai.domain.repository.StudyRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.LocalTime
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class ProfileRepositoryImpl @Inject constructor(
    private val db: SmartStudyDatabase,
    private val settings: AppSettings,
    private val studyRepository: StudyRepository,
    private val clock: Clock,
) : ProfileRepository {

    private val userDao = db.userDao()
    private val hierarchyDao = db.hierarchyDao()

    override fun observeProfile(): Flow<UserProfile?> = settings.currentUserId.flatMapLatest { id ->
        if (id == null) flowOf(null)
        else userDao.observeUser(id).map { it?.let { u -> UserProfile(u.id, u.displayName) } }
    }

    override fun observeSettings(): Flow<LearningSettings> = settings.currentUserId.flatMapLatest { id ->
        if (id == null) flowOf(LearningSettings())
        else userDao.observePreferences(id).map { it?.toDomain() ?: LearningSettings() }
    }

    override suspend fun completeOnboarding(input: OnboardingInput) {
        require(input.displayName.isNotBlank()) { "Name is required" }
        val now = clock.millis()
        val userId = UUID.randomUUID().toString()
        db.withTransaction {
            userDao.upsertUser(UserEntity(userId, input.displayName.trim(), null, now, now))
            userDao.upsertPreferences(input.settings.toEntity(userId, now))

            val uni = UniversityEntity(newId(), userId, input.university.orDefault("My university"), now)
            val faculty = FacultyEntity(newId(), uni.id, input.faculty.orDefault("My faculty"), now)
            val programme = ProgrammeEntity(newId(), faculty.id, input.programme.orDefault("My programme"), now)
            val year = AcademicYearEntity(newId(), programme.id, input.academicYear.orDefault("Year 1"), now)
            val semester = SemesterEntity(newId(), year.id, input.semester.orDefault("Semester 1"), now)
            hierarchyDao.insertUniversity(uni)
            hierarchyDao.insertFaculty(faculty)
            hierarchyDao.insertProgramme(programme)
            hierarchyDao.insertAcademicYear(year)
            hierarchyDao.insertSemester(semester)

            input.modules
                .filter { it.code.isNotBlank() && it.name.isNotBlank() }
                .distinctBy { it.code.trim().uppercase() }
                .forEachIndexed { i, m ->
                    hierarchyDao.insertModule(
                        ModuleEntity(
                            id = newId(), semesterId = semester.id, code = m.code.trim().uppercase(),
                            name = m.name.trim(), isProgramming = m.isProgramming, colorIndex = i % 6,
                            createdAt = now, updatedAt = now,
                        ),
                    )
                }
        }
        // Sample content first: setting the user switches the UI to Home, which builds today's challenge.
        if (input.loadSampleContent) studyRepository.loadSampleContent()
        settings.setCurrentUser(userId)
    }

    override suspend fun updateSettings(settings: LearningSettings) {
        val userId = this.settings.requireUserId()
        userDao.upsertPreferences(settings.toEntity(userId, clock.millis()))
    }

    private fun newId() = UUID.randomUUID().toString()
    private fun String.orDefault(fallback: String) = trim().ifEmpty { fallback }
}

internal fun UserPreferencesEntity.toDomain() = LearningSettings(
    notificationsPerDay = notificationsPerDay,
    activeStart = minuteToTime(activeStartMinute),
    activeEnd = minuteToTime(activeEndMinute),
    quietStart = minuteToTime(quietStartMinute),
    quietEnd = minuteToTime(quietEndMinute),
    dailyQuestionTarget = dailyQuestionTarget,
    floatingCardsEnabled = floatingCardsEnabled,
)

internal fun LearningSettings.toEntity(userId: String, now: Long) = UserPreferencesEntity(
    userId = userId,
    notificationsPerDay = notificationsPerDay.coerceIn(1, 16),
    activeStartMinute = activeStart.toSecondOfDay() / 60,
    activeEndMinute = activeEnd.toSecondOfDay() / 60,
    quietStartMinute = quietStart.toSecondOfDay() / 60,
    quietEndMinute = quietEnd.toSecondOfDay() / 60,
    // The challenge engine enforces >= 10 too; storing it keeps the setting honest in the UI.
    dailyQuestionTarget = dailyQuestionTarget.coerceAtLeast(10),
    floatingCardsEnabled = floatingCardsEnabled,
    updatedAt = now,
)

private fun minuteToTime(m: Int): LocalTime = LocalTime.of(m / 60, m % 60)
