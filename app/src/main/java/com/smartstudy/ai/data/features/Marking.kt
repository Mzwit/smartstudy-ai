package com.smartstudy.ai.data.features

import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.data.remote.ApiClient
import com.smartstudy.ai.data.remote.MarkBody
import com.smartstudy.ai.data.remote.MarkResult
import com.smartstudy.ai.data.remote.RunBody
import com.smartstudy.ai.data.remote.RunResult
import com.smartstudy.ai.domain.model.ChallengeQuestion
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** Online examiner and code sandbox. Callers fall back to on-device marking when these fail. */
@Singleton
class MarkingService @Inject constructor(private val api: ApiClient, private val settings: AppSettings) {
    suspend fun available(): Boolean = api.isSignedIn && settings.device.first().aiEnabled

    suspend fun run(language: String, code: String, stdin: String = ""): Result<RunResult> = runCatching { api.runCode(RunBody(language, code, stdin)) }

    suspend fun mark(q: ChallengeQuestion, answer: String, run: RunResult?): Result<MarkResult> = runCatching {
        api.mark(MarkBody(
            question = q.text, type = q.type.name, marks = q.marks, answer = answer, expectedAnswer = q.expectedAnswer,
            rubric = q.keyTerms.ifEmpty { null }, language = q.programmingLanguage,
            runOutput = run?.let { "compiled=${it.compiled} exit=${it.exitCode}\nstdout:\n${it.stdout}\nstderr:\n${it.stderr}" },
        ))
    }
}
