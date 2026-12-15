package com.smartstudy.ai.data.remote

import com.smartstudy.ai.BuildConfig
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.data.security.SecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Authenticator
import okhttp3.CertificatePinner
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** A failed call. [offline] means no network or server; the app then falls back to on-device features. */
class ApiException(val code: Int, message: String, val offline: Boolean = false) : Exception(message)

@OptIn(ExperimentalSerializationApi::class)
@Singleton
class ApiClient @Inject constructor(private val settings: AppSettings, private val store: SecureStore) {

    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
        namingStrategy = JsonNamingStrategy.SnakeCase
    }
    private val jsonType = "application/json".toMediaType()
    @Volatile private var baseUrl: String = BuildConfig.DEFAULT_API_URL

    /** On a 401, trade the refresh token for new tokens once, then retry; otherwise sign out. */
    private val refresher = Authenticator { _: Route?, response: Response ->
        if (response.request.url.encodedPath.startsWith("/auth/") || response.priorResponse != null) return@Authenticator null
        synchronized(this) {
            val refresh = store.refreshToken ?: return@Authenticator null
            val body = json.encodeToString(RefreshBody.serializer(), RefreshBody(refresh)).toRequestBody(jsonType)
            val res = runCatching { plain.newCall(Request.Builder().url("$baseUrl/auth/refresh").post(body).build()).execute() }.getOrNull()
                ?: return@Authenticator null
            res.use {
                if (!it.isSuccessful) { store.clearTokens(); return@Authenticator null }
                val t = json.decodeFromString(Tokens.serializer(), it.body!!.string())
                store.accessToken = t.accessToken; store.refreshToken = t.refreshToken
                response.request.newBuilder().header("Authorization", "Bearer ${t.accessToken}").build()
            }
        }
    }

    private val pinner: CertificatePinner = if (BuildConfig.API_HOST.isNotEmpty() && BuildConfig.API_PIN.isNotEmpty())
        CertificatePinner.Builder().add(BuildConfig.API_HOST, BuildConfig.API_PIN).build() else CertificatePinner.DEFAULT

    private val plain = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS)
        .certificatePinner(pinner).build()
    private val authed = plain.newBuilder().authenticator(refresher).build()

    val isSignedIn: Boolean get() = store.refreshToken != null

    suspend fun <I, O> call(
        method: String, path: String, body: I?, inSer: kotlinx.serialization.KSerializer<I>?,
        outSer: kotlinx.serialization.KSerializer<O>?, auth: Boolean = true,
    ): O? = withContext(Dispatchers.IO) {
        baseUrl = settings.device.first().serverUrl.trimEnd('/')
        val reqBody = if (body != null && inSer != null) json.encodeToString(inSer, body).toRequestBody(jsonType) else null
        val builder = Request.Builder().url(baseUrl + path).method(method, reqBody ?: if (method == "POST") ByteArray(0).toRequestBody(null) else null)
        if (auth) store.accessToken?.let { builder.header("Authorization", "Bearer $it") }
            ?: throw ApiException(401, "Sign in to use online features")
        val response = try {
            (if (auth) authed else plain).newCall(builder.build()).execute()
        } catch (e: java.net.SocketTimeoutException) {
            // Free hosting sleeps when idle and takes about a minute to wake up.
            throw ApiException(0, "The server is waking up. Try again in a minute.", offline = true)
        } catch (e: IOException) {
            throw ApiException(0, "You are offline or the server cannot be reached", offline = true)
        }
        response.use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val detail = runCatching { json.parseToJsonElement(text).jsonObject["detail"]?.jsonPrimitive?.content }.getOrNull()
                throw ApiException(r.code, detail ?: "Server error ${r.code}", offline = r.code == 503)
            }
            if (outSer == null || text.isBlank()) null else json.decodeFromString(outSer, text)
        }
    }

    suspend inline fun <reified I, reified O> post(path: String, body: I, auth: Boolean = true): O =
        call("POST", path, body, kotlinx.serialization.serializer<I>(), kotlinx.serialization.serializer<O>(), auth)!!

    suspend inline fun <reified O> get(path: String): O =
        call<Unit, O>("GET", path, null, null, kotlinx.serialization.serializer<O>())!!

    // ---- accounts -------------------------------------------------------------------------
    suspend fun register(email: String, password: String, name: String) = saveTokens(post<RegisterBody, Tokens>("/auth/register", RegisterBody(email, password, name), auth = false))
    suspend fun login(email: String, password: String) = saveTokens(post<LoginBody, Tokens>("/auth/login", LoginBody(email, password), auth = false))
    suspend fun me(): Me = get("/auth/me")
    suspend fun updateMe(patch: MePatch): Me = call("PATCH", "/auth/me", patch, MePatch.serializer(), Me.serializer())!!
    suspend fun deleteAccount() { call<Unit, Unit>("DELETE", "/auth/me", null, null, null); store.clearTokens() }
    fun signOut() = store.clearTokens()
    private fun saveTokens(t: Tokens) { store.accessToken = t.accessToken; store.refreshToken = t.refreshToken }

    // ---- AI -------------------------------------------------------------------------------
    suspend fun aiStatus(): AiStatus = call<Unit, AiStatus>("GET", "/ai/status", null, null, AiStatus.serializer(), auth = false)!!
    suspend fun extract(body: ExtractBody): ExtractResult = post("/ai/extract", body)
    suspend fun parsePaper(body: PaperBody): PaperResult = post("/ai/parse-paper", body)
    suspend fun mark(body: MarkBody): MarkResult = post("/ai/mark", body)
    suspend fun tutor(body: TutorBody): TutorResult = post("/ai/tutor", body)
    suspend fun generate(body: GenerateBody): GenerateResult = post("/ai/generate-questions", body)
    suspend fun runCode(body: RunBody): RunResult = post("/code/run", body)

    // ---- sync and social --------------------------------------------------------------------
    suspend fun push(body: PushBody): PushResult = post("/sync/push", body)
    suspend fun pull(since: Long): PullResult = get("/sync/pull?since=$since&limit=500")
    suspend fun reportXp(week: String, xp: Int) { call<XpBody, Unit>("PUT", "/social/xp", XpBody(week, xp), XpBody.serializer(), null) }
    suspend fun addFriend(code: String): FriendAdded = post("/social/friends", FriendBody(code))
    suspend fun leaderboard(): List<LeaderEntry> = get("/social/leaderboard")
}
