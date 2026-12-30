package com.auranotes.android.feature.sync

import com.auranotes.android.core.data.AuraJson
import com.auranotes.android.core.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Persistent OkHttp CookieJar storing Better Auth `aura.*` session cookies in DataStore.
 */
class PersistentCookieJar(private val settingsRepo: SettingsRepository) : CookieJar {
    private val lock = Any()
    private var loaded = false
    private val cookies = mutableListOf<Cookie>()

    private fun ensureLoaded() {
        if (loaded) return
        val stored = runBlocking { settingsRepo.loadPersistedCookies() }
        val now = System.currentTimeMillis()
        for (p in stored) {
            if (p.expiresAt <= now) continue
            val builder = Cookie.Builder()
                .name(p.name)
                .value(p.value)
                .path(p.path)
                .expiresAt(p.expiresAt)
            if (p.hostOnly) builder.hostOnlyDomain(p.domain) else builder.domain(p.domain)
            if (p.secure) builder.secure()
            if (p.httpOnly) builder.httpOnly()
            runCatching { cookies.add(builder.build()) }
        }
        loaded = true
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val snapshot: List<PersistedCookie>
        synchronized(lock) {
            ensureLoaded()
            val now = System.currentTimeMillis()
            for (c in cookies) {
                this.cookies.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
                if (c.expiresAt > now && c.value.isNotEmpty()) {
                    this.cookies.add(c)
                }
            }
            this.cookies.removeAll { it.expiresAt <= now }
            snapshot = this.cookies.map {
                PersistedCookie(
                    name = it.name,
                    value = it.value,
                    domain = it.domain,
                    path = it.path,
                    expiresAt = it.expiresAt,
                    secure = it.secure,
                    httpOnly = it.httpOnly,
                    hostOnly = it.hostOnly
                )
            }
        }
        runBlocking { settingsRepo.savePersistedCookies(snapshot) }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        synchronized(lock) {
            ensureLoaded()
            val now = System.currentTimeMillis()
            cookies.removeAll { it.expiresAt <= now }
            return cookies.filter { it.matches(url) }
        }
    }

    suspend fun clearAll() {
        synchronized(lock) {
            cookies.clear()
            loaded = true
        }
        settingsRepo.savePersistedCookies(emptyList())
    }
}

class AuraNetworkClient(private val settingsRepo: SettingsRepository) {
    val cookieJar = PersistentCookieJar(settingsRepo)

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    val watchClient: OkHttpClient = httpClient.newBuilder()
        .readTimeout(35, TimeUnit.SECONDS)
        .build()

    suspend fun baseOrigin(): String = settingsRepo.getSyncOriginOnce()

    suspend fun buildRequest(
        path: String,
        accountHeader: String? = null
    ): Request.Builder {
        val origin = baseOrigin()
        val bearer = settingsRepo.getBearerToken()
        val builder = Request.Builder()
            .url("$origin$path")
            .header("Accept", "application/json")
            .header("Origin", origin)
            .header("Referer", "$origin/")
        if (!bearer.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $bearer")
        }
        if (!accountHeader.isNullOrBlank()) {
            builder.header("X-Aura-Account", accountHeader)
        }
        return builder
    }

    companion object {
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}

/**
 * Better Auth client mirroring `src/services/authService.ts`.
 */
class AuthRepository(
    private val network: AuraNetworkClient,
    private val settingsRepo: SettingsRepository
) {
    suspend fun fetchAuthConfig(): AuthConfig = withContext(Dispatchers.IO) {
        runCatching {
            val req = network.buildRequest("/api/auth-config").get().build()
            network.httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use AuthConfig()
                val body = resp.body?.string() ?: return@use AuthConfig()
                AuraJson.decodeFromString<AuthConfig>(body)
            }
        }.getOrDefault(AuthConfig())
    }

    suspend fun fetchSession(): AuthSession = withContext(Dispatchers.IO) {
        runCatching {
            val req = network.buildRequest("/api/auth/get-session").get().build()
            network.httpClient.newCall(req).execute().use { resp ->
                if (resp.code == 401) {
                    settingsRepo.setCachedAuthUser(null)
                    return@use AuthSession.SignedOut
                }
                if (!resp.isSuccessful) return@use AuthSession.Unavailable
                val raw = resp.body?.string()?.trim() ?: return@use AuthSession.Unavailable
                if (raw == "null" || raw.isEmpty()) {
                    settingsRepo.setCachedAuthUser(null)
                    return@use AuthSession.SignedOut
                }
                val root = AuraJson.parseToJsonElement(raw).jsonObject
                val userEl = root["user"] ?: return@use AuthSession.SignedOut
                if (userEl.toString() == "null") {
                    settingsRepo.setCachedAuthUser(null)
                    return@use AuthSession.SignedOut
                }
                val uObj = userEl.jsonObject
                val id = uObj["id"]?.jsonPrimitive?.contentOrNull ?: return@use AuthSession.Unavailable
                val user = AuthUser(
                    id = id,
                    email = uObj["email"]?.jsonPrimitive?.contentOrNull ?: "",
                    name = uObj["name"]?.jsonPrimitive?.contentOrNull ?: "",
                    image = uObj["image"]?.jsonPrimitive?.contentOrNull,
                    emailVerified = uObj["emailVerified"]?.jsonPrimitive?.booleanOrNull == true
                )
                settingsRepo.setCachedAuthUser(user)
                AuthSession.SignedIn(user)
            }
        }.getOrDefault(AuthSession.Unavailable)
    }

    suspend fun signInWithEmail(email: String, password: String): AuthActionResult = withContext(Dispatchers.IO) {
        authPost(
            path = "/api/auth/sign-in/email",
            payload = """{"email":${quoteJson(email.trim())},"password":${quoteJson(password)}}""",
            fallbackError = "Invalid email or password."
        )
    }

    suspend fun signUpWithEmail(name: String, email: String, password: String): AuthActionResult = withContext(Dispatchers.IO) {
        authPost(
            path = "/api/auth/sign-up/email",
            payload = """{"name":${quoteJson(name.trim())},"email":${quoteJson(email.trim())},"password":${quoteJson(password)}}""",
            fallbackError = "Could not create your account. Please try again."
        )
    }

    suspend fun changePassword(currentPassword: String, newPassword: String): AuthActionResult = withContext(Dispatchers.IO) {
        authPost(
            path = "/api/auth/change-password",
            payload = """{"currentPassword":${quoteJson(currentPassword)},"newPassword":${quoteJson(newPassword)},"revokeOtherSessions":true}""",
            fallbackError = "Could not change your password."
        )
    }

    suspend fun requestGoogleOAuthUrl(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            // Open the Worker's native OAuth entrypoint directly inside Chrome Custom Tabs
            // so Chrome holds Better Auth's `aura.state` CSRF cookie across the Google
            // redirect and `/api/auth/native/complete` hands the session token back via
            // `auranotes://auth-callback#token=...`.
            "${network.baseOrigin()}/api/auth/native/google"
        }
    }

    suspend fun saveNativeBearerToken(token: String) {
        val clean = token.trim()
        if (clean.isNotEmpty()) {
            settingsRepo.setBearerToken(clean)
        }
    }

    suspend fun signOut(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val req = network.buildRequest("/api/auth/sign-out")
                .post("{}".toRequestBody(AuraNetworkClient.JSON_MEDIA))
                .build()
            network.httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 401) {
                    error("Sign out failed (${resp.code})")
                }
            }
            network.cookieJar.clearAll()
            settingsRepo.setBearerToken(null)
            settingsRepo.setCachedAuthUser(null)
        }
    }

    private suspend fun authPost(path: String, payload: String, fallbackError: String): AuthActionResult {
        return try {
            val req = network.buildRequest(path)
                .post(payload.toRequestBody(AuraNetworkClient.JSON_MEDIA))
                .build()
            network.httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string()
                if (!resp.isSuccessful) {
                    return AuthActionResult.Error(extractErrorMessage(raw, resp.code, fallbackError))
                }
                // Capture bearer token if Worker enables Better Auth bearer() plugin
                resp.header("set-auth-token")?.takeIf { it.isNotBlank() }?.let {
                    settingsRepo.setBearerToken(it)
                }
                AuthActionResult.Ok
            }
        } catch (e: Exception) {
            AuthActionResult.Error("Could not reach the server. Check your connection and try again.")
        }
    }

    private fun extractErrorMessage(raw: String?, code: Int, fallback: String): String {
        if (code == 429) return "Too many attempts. Please wait a minute and try again."
        if (!raw.isNullOrBlank()) {
            runCatching {
                val obj: JsonObject = AuraJson.parseToJsonElement(raw).jsonObject
                val msg = obj["message"]?.jsonPrimitive?.contentOrNull
                    ?: obj["error"]?.jsonPrimitive?.contentOrNull
                if (!msg.isNullOrBlank()) return msg
            }
        }
        return fallback
    }

    private fun quoteJson(value: String): String {
        val escaped = value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
        return "\"$escaped\""
    }
}
