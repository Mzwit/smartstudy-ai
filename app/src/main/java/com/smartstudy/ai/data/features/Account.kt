package com.smartstudy.ai.data.features

import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.data.remote.ApiClient
import com.smartstudy.ai.data.remote.LeaderEntry
import com.smartstudy.ai.data.remote.Me
import com.smartstudy.ai.data.remote.MePatch
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.LocalDate
import java.time.temporal.IsoFields
import javax.inject.Inject
import javax.inject.Singleton

/** Optional online account: needed only for AI features, backup/sync and the friends leaderboard. */
@Singleton
class AccountService @Inject constructor(
    private val api: ApiClient,
    private val settings: AppSettings,
    private val db: SmartStudyDatabase,
    private val clock: Clock,
) {
    val isSignedIn get() = api.isSignedIn

    suspend fun signIn(email: String, password: String, createAccount: Boolean, displayName: String): Result<Me> = runCatching {
        if (createAccount) api.register(email.trim(), password, displayName) else api.login(email.trim(), password)
        val me = api.me()
        settings.update { it.copy(signedInEmail = me.email) }
        me
    }

    suspend fun me(): Result<Me> = runCatching { api.me() }

    suspend fun signOut() {
        api.signOut()
        settings.update { it.copy(signedInEmail = null) }
    }

    suspend fun aiStatus(): String = runCatching { api.aiStatus() }.map { if (it.aiEnabled) "AI: ${it.provider}" else "AI off on server (rules only)" }
        .getOrDefault("Server not reachable")

    suspend fun setLeaderboard(optIn: Boolean): Result<Me> = runCatching { api.updateMe(MePatch(leaderboardOptIn = optIn)) }
    suspend fun addFriend(code: String): Result<String> = runCatching { api.addFriend(code.trim().uppercase()).displayName }

    suspend fun leaderboard(): Result<List<LeaderEntry>> = runCatching {
        val userId = settings.requireUserId()
        val today = LocalDate.now(clock)
        val monday = today.with(java.time.DayOfWeek.MONDAY).atStartOfDay(clock.zone).toInstant().toEpochMilli()
        val week = "%d-W%02d".format(today.get(IsoFields.WEEK_BASED_YEAR), today.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
        api.reportXp(week, db.insightDao().xpSince(userId, monday))
        api.leaderboard()
    }

    suspend fun deleteServerAccount(): Result<Unit> = runCatching { if (api.isSignedIn) api.deleteAccount() }

    suspend fun serverUrl() = settings.device.first().serverUrl
}
