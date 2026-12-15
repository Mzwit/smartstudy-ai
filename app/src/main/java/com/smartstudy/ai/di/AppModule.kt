package com.smartstudy.ai.di

import android.content.Context
import androidx.room.Room
import com.smartstudy.ai.data.local.Migrations
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.security.SecureStore
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import com.smartstudy.ai.data.repository.ChallengeRepositoryImpl
import com.smartstudy.ai.data.repository.ProfileRepositoryImpl
import com.smartstudy.ai.data.repository.ProgressRepositoryImpl
import com.smartstudy.ai.data.repository.StudyRepositoryImpl
import com.smartstudy.ai.domain.repository.ChallengeRepository
import com.smartstudy.ai.domain.repository.ProfileRepository
import com.smartstudy.ai.domain.repository.ProgressRepository
import com.smartstudy.ai.domain.repository.StudyRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context, keys: SecureStore): SmartStudyDatabase {
        // SQLCipher: the whole database file is AES-256 encrypted with a key held in the Keystore.
        System.loadLibrary("sqlcipher")
        return Room.databaseBuilder(context, SmartStudyDatabase::class.java, SmartStudyDatabase.NAME)
            .openHelperFactory(SupportOpenHelperFactory(keys.databasePassphrase()))
            .addMigrations(*Migrations.ALL)
            .build()
    }

    /** Injected so tests can fix "now"; also follows time-zone changes automatically. */
    @Provides
    fun clock(): Clock = Clock.systemDefaultZone()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds abstract fun profile(impl: ProfileRepositoryImpl): ProfileRepository
    @Binds abstract fun study(impl: StudyRepositoryImpl): StudyRepository
    @Binds abstract fun challenge(impl: ChallengeRepositoryImpl): ChallengeRepository
    @Binds abstract fun progress(impl: ProgressRepositoryImpl): ProgressRepository
}
