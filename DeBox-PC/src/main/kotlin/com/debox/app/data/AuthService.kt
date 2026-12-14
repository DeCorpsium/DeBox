package com.debox.app.data

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.awt.Desktop
import java.io.IOException
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

class AuthException(message: String) : Exception(message)

/**
 * Firebase Authentication through its REST API (the same accounts as the phone app).
 * Email + password, or Google through the browser (needs a "Desktop app" OAuth client).
 */
class AuthService(
    private val http: OkHttpClient,
    private val settings: SettingsRepository,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val tokenMutex = Mutex()
    @Volatile private var idToken: String? = null
    @Volatile private var idTokenExpiresAt: Long = 0

    val account = settings.account

    private val key get() = settings.firebaseApiKey

    private suspend fun post(url: String, body: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).post(body.toString().toRequestBody(jsonType)).build()
        http.newCall(req).execute().use { r ->
            val text = r.body?.string().orEmpty()
            val obj = runCatching { json.parseToJsonElement(text).jsonObject }.getOrElse { JsonObject(emptyMap()) }
            if (!r.isSuccessful) throw AuthException(friendlyError(obj, r.code))
            obj
        }
    }

    private fun friendlyError(obj: JsonObject, code: Int): String {
        val msg = (obj["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull ?: "HTTP $code"
        return when {
            msg.startsWith("EMAIL_EXISTS") -> "An account with this email already exists"
            msg.startsWith("INVALID_LOGIN_CREDENTIALS") || msg.startsWith("INVALID_PASSWORD") ||
                msg.startsWith("EMAIL_NOT_FOUND") -> "Wrong email or password"
            msg.startsWith("WEAK_PASSWORD") -> "The password is too weak"
            msg.startsWith("TOO_MANY_ATTEMPTS") -> "Too many attempts. Try again later."
            msg.startsWith("USER_DISABLED") -> "This account is disabled"
            msg.contains("blocked", ignoreCase = true) || msg.contains("API key", ignoreCase = true) ->
                "Firebase refused the API key. Paste the Web API key from Firebase → Project settings into Settings → Account."
            msg.startsWith("INVALID_IDP_RESPONSE") -> "Google sign-in was rejected by Firebase ($msg)"
            else -> msg
        }
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull

    private suspend fun finish(obj: JsonObject, provider: String, fallbackName: String? = null) {
        val uid = obj.str("localId") ?: throw AuthException("Sign-in failed")
        val email = obj.str("email").orEmpty()
        val refresh = obj.str("refreshToken") ?: throw AuthException("Sign-in failed")
        idToken = obj.str("idToken")
        idTokenExpiresAt = System.currentTimeMillis() + (obj.str("expiresIn")?.toLongOrNull() ?: 3600) * 1000
        settings.setAccount(
            SavedAccount(
                uid = uid,
                email = email,
                name = obj.str("displayName")?.ifBlank { null } ?: fallbackName ?: email.substringBefore('@'),
                photoUrl = obj.str("photoUrl"),
                provider = provider,
                refreshToken = refresh,
            )
        )
    }

    private fun validate(email: String, password: String) {
        if (!Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(email)) throw AuthException("Invalid email address")
        if (password.length < 6) throw AuthException("Password must be at least 6 characters")
    }

    suspend fun register(name: String, email: String, password: String, repeat: String): Result<Unit> = runCatching {
        val mail = email.trim().lowercase()
        if (name.isBlank()) throw AuthException("Enter your name")
        validate(mail, password)
        if (password != repeat) throw AuthException("Passwords don't match")
        val res = post(
            "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=$key",
            buildJsonObject { put("email", mail); put("password", password); put("returnSecureToken", true) },
        )
        val upd = runCatching {
            post(
                "https://identitytoolkit.googleapis.com/v1/accounts:update?key=$key",
                buildJsonObject {
                    put("idToken", res.str("idToken")); put("displayName", name.trim()); put("returnSecureToken", true)
                },
            )
        }.getOrNull()
        finish(JsonObject(res + (upd ?: emptyMap()) + mapOf("displayName" to JsonPrimitive(name.trim()))), "email")
    }

    suspend fun login(email: String, password: String): Result<Unit> = runCatching {
        val mail = email.trim().lowercase()
        validate(mail, password)
        val res = post(
            "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=$key",
            buildJsonObject { put("email", mail); put("password", password); put("returnSecureToken", true) },
        )
        finish(res, "email")
    }

    /**
     * Google sign-in: opens the browser, catches the answer on a local port,
     * then exchanges the Google ID token for a Firebase session.
     */
    suspend fun signInWithGoogle(): Result<Unit> = runCatching {
        val clientId = settings.googleClientId
        val secret = settings.googleClientSecret
        if (clientId.isBlank()) throw AuthException("GOOGLE_NOT_CONFIGURED")

        val verifier = ByteArray(32).also { SecureRandom().nextBytes(it) }.let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
        val challenge = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val state = ByteArray(16).also { SecureRandom().nextBytes(it) }.let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

        val code = CompletableDeferred<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            val params = (ex.requestURI.rawQuery ?: "").split('&').mapNotNull {
                val i = it.indexOf('=')
                if (i <= 0) null else it.substring(0, i) to URLDecoder.decode(it.substring(i + 1), "UTF-8")
            }.toMap()
            val ok = params["state"] == state && params["code"] != null
            val page = if (ok) "<h2 style='font-family:sans-serif'>Signed in to DeBox. You can close this tab.</h2>"
            else "<h2 style='font-family:sans-serif'>Sign-in failed: ${params["error"] ?: "unknown error"}</h2>"
            val bytes = page.toByteArray()
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
            if (ok) code.complete(params["code"]!!) else if (params.isNotEmpty()) code.completeExceptionally(AuthException("Google: ${params["error"] ?: "cancelled"}"))
        }
        server.start()
        try {
            val redirect = "http://127.0.0.1:${server.address.port}"
            val authUrl = "https://accounts.google.com/o/oauth2/v2/auth".toHttpUrl().newBuilder()
                .addQueryParameter("client_id", clientId)
                .addQueryParameter("redirect_uri", redirect)
                .addQueryParameter("response_type", "code")
                .addQueryParameter("scope", "openid email profile")
                .addQueryParameter("code_challenge", challenge)
                .addQueryParameter("code_challenge_method", "S256")
                .addQueryParameter("state", state)
                .addQueryParameter("prompt", "select_account")
                .build().toString()
            withContext(Dispatchers.IO) { Desktop.getDesktop().browse(URI(authUrl)) }

            val authCode = withTimeout(5 * 60_000) { code.await() }

            val googleIdToken = withContext(Dispatchers.IO) {
                val form = FormBody.Builder()
                    .add("code", authCode)
                    .add("client_id", clientId)
                    .add("client_secret", secret)
                    .add("redirect_uri", redirect)
                    .add("grant_type", "authorization_code")
                    .add("code_verifier", verifier)
                    .build()
                http.newCall(Request.Builder().url("https://oauth2.googleapis.com/token").post(form).build()).execute().use { r ->
                    val obj = json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject
                    if (!r.isSuccessful) throw AuthException("Google: ${obj.str("error_description") ?: obj.str("error") ?: r.code}")
                    obj.str("id_token") ?: throw AuthException("Google returned no ID token")
                }
            }

            val res = post(
                "https://identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key=$key",
                buildJsonObject {
                    put("postBody", "id_token=$googleIdToken&providerId=google.com")
                    put("requestUri", "http://localhost")
                    put("returnIdpCredential", true)
                    put("returnSecureToken", true)
                },
            )
            finish(res, "google", res.str("fullName"))
        } finally {
            server.stop(0)
        }
    }

    suspend fun logout() {
        idToken = null
        idTokenExpiresAt = 0
        settings.setAccount(null)
    }

    /** Valid Firebase ID token for Firestore (refreshed when it expires). */
    suspend fun token(): String = tokenMutex.withLock {
        val acc = settings.account.value ?: throw IOException("Not signed in")
        val cached = idToken
        if (cached != null && System.currentTimeMillis() < idTokenExpiresAt - 60_000) return@withLock cached
        val obj = withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", acc.refreshToken)
                .build()
            http.newCall(Request.Builder().url("https://securetoken.googleapis.com/v1/token?key=$key").post(form).build())
                .execute().use { r ->
                    val o = runCatching { json.parseToJsonElement(r.body?.string().orEmpty()).jsonObject }.getOrElse { JsonObject(emptyMap()) }
                    if (!r.isSuccessful) throw IOException("Session expired — sign in again")
                    o
                }
        }
        val t = obj.str("id_token") ?: throw IOException("Session expired — sign in again")
        idToken = t
        idTokenExpiresAt = System.currentTimeMillis() + (obj.str("expires_in")?.toLongOrNull() ?: 3600) * 1000
        obj.str("refresh_token")?.takeIf { it != acc.refreshToken }?.let { settings.setAccount(acc.copy(refreshToken = it)) }
        t
    }
}
