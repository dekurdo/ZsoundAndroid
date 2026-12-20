package app.zsound.android.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.zsound.android.BuildConfig
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class AccountSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long,
    val userId: String,
    val email: String? = null,
    val displayName: String? = null,
    val avatarUrl: String? = null
) {
    val label: String
        get() = displayName ?: email ?: "Compte Zsound"

    val initials: String
        get() = label.split(' ', '.', '@').filter { it.isNotBlank() }.take(2)
            .joinToString("") { it.first().uppercase() }.ifEmpty { "Z" }
}

data class AccountState(
    val session: AccountSession? = null,
    val lastSyncAtMs: Long = 0L,
    val isSyncing: Boolean = false,
    val error: String? = null,
    val configured: Boolean = false
)

/**
 * Optional account (Apple / Google through Supabase OAuth + PKCE) and silent library sync.
 * Guest mode stays the default. Only lightweight JSON goes to the cloud: no audio files, disk cache or artwork.
 */
class AccountManager(context: Context, private val repo: LibraryRepository) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val anonKey = BuildConfig.SUPABASE_ANON_KEY
    private val prefs = context.getSharedPreferences("zs_account", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val syncMutex = Mutex()
    private var debounceJob: Job? = null
    @Volatile private var resyncPending = false

    private val _state = MutableStateFlow(
        AccountState(
            session = loadSession(),
            lastSyncAtMs = prefs.getLong(KEY_LAST_SYNC, 0L),
            configured = baseUrl.isNotEmpty() && anonKey.isNotEmpty()
        )
    )
    val state: StateFlow<AccountState> = _state.asStateFlow()

    init {
        scope.launch { repo.localChanges.drop(1).collect { scheduleSync() } }
    }

    // region Sign in / out

    /** Browser intent for the provider's sign-in page, or null when the account is not configured. */
    fun signInIntent(provider: String): Intent? {
        if (!_state.value.configured) {
            _state.update { it.copy(error = "La connexion n'est pas encore configurée dans cette version.") }
            return null
        }
        val verifier = randomVerifier()
        prefs.edit().putString(KEY_VERIFIER, verifier).apply()
        val uri = Uri.parse("$baseUrl/auth/v1/authorize").buildUpon()
            .appendQueryParameter("provider", provider)
            .appendQueryParameter("redirect_to", REDIRECT)
            .appendQueryParameter("code_challenge", challenge(verifier))
            .appendQueryParameter("code_challenge_method", "s256")
            .build()
        _state.update { it.copy(error = null) }
        return Intent(Intent.ACTION_VIEW, uri)
    }

    /** Handles zsound://auth-callback?code=… coming back from the browser. */
    fun handleCallback(uri: Uri?): Boolean {
        if (uri == null || uri.scheme != "zsound" || uri.host != "auth-callback") return false
        val code = uri.getQueryParameter("code")
        val verifier = prefs.getString(KEY_VERIFIER, null)
        if (code == null || verifier == null) {
            _state.update { it.copy(error = uri.getQueryParameter("error_description") ?: "Connexion refusée.") }
            return true
        }
        prefs.edit().remove(KEY_VERIFIER).apply()
        scope.launch {
            runCatching { tokenRequest("pkce", mapOf("auth_code" to code, "code_verifier" to verifier)) }
                .onSuccess { session ->
                    setSession(session)
                    prefs.edit().remove(KEY_REMOTE_SEEN).apply() // first sync merges cloud and local
                    syncNow()
                }
                .onFailure { _state.update { it.copy(error = "Connexion impossible. Réessaie.") } }
        }
        return true
    }

    /** Signs out without touching the local library. */
    fun signOut() {
        val token = _state.value.session?.accessToken
        if (token != null && baseUrl.isNotEmpty()) {
            scope.launch {
                runCatching {
                    val req = Request.Builder().url("$baseUrl/auth/v1/logout").authorized(token)
                        .post(ByteArray(0).toRequestBody(null)).build()
                    http.newCall(req).execute().close()
                }
            }
        }
        debounceJob?.cancel()
        setSession(null)
        prefs.edit().remove(KEY_REMOTE_SEEN).remove(KEY_LAST_SYNC).apply()
        _state.update { it.copy(lastSyncAtMs = 0L) }
    }

    private fun setSession(session: AccountSession?) {
        if (session == null) {
            prefs.edit().remove(KEY_SESSION).apply()
        } else {
            runCatching { prefs.edit().putString(KEY_SESSION, SessionCrypto.encrypt(json.encodeToString(session))).apply() }
        }
        _state.update { it.copy(session = session) }
    }

    private fun loadSession(): AccountSession? = runCatching {
        val blob = prefs.getString(KEY_SESSION, null) ?: return null
        json.decodeFromString<AccountSession>(SessionCrypto.decrypt(blob))
    }.getOrNull()

    // endregion

    // region Sync

    /** Debounced sync after a local change or when the app comes back to the foreground. */
    fun scheduleSync(delayMs: Long = 5_000L) {
        if (_state.value.session == null || !_state.value.configured) return
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(delayMs)
            syncNow()
        }
    }

    fun syncNowAsync() {
        scope.launch { syncNow() }
    }

    /** Pull (merge only what another device changed), then push this library. */
    suspend fun syncNow() {
        if (_state.value.session == null || !_state.value.configured) return
        if (!syncMutex.tryLock()) {
            resyncPending = true
            return
        }
        _state.update { it.copy(isSyncing = true) }
        try {
            val token = validToken()
            val uid = _state.value.session?.userId ?: return
            val pull = Request.Builder()
                .url("$baseUrl/rest/v1/zsound_library?select=payload,updated_at&user_id=eq.$uid")
                .authorized(token)
                .get()
                .build()
            val rows = http.newCall(pull).execute().use { resp ->
                if (!resp.isSuccessful) throw HttpError(resp.code)
                json.decodeFromString<List<CloudRow>>(resp.body?.string().orEmpty())
            }
            val row = rows.firstOrNull()
            if (row?.payload != null && row.updatedAt != prefs.getString(KEY_REMOTE_SEEN, null)) {
                val remoteMs = parseTimestamp(row.updatedAt)
                repo.mergeCloudBackup(row.payload, applyPreferences = remoteMs > repo.lastPrefsChangeAtMs)
            }

            val local = BackupManager.buildPortableBackup(repo.library.value, repo.prefs.value, emptyList())
            val body = json.encodeToString(CloudUpsert(uid, local.copy(playLog = local.playLog.takeLast(500))))
            val push = Request.Builder()
                .url("$baseUrl/rest/v1/zsound_library?on_conflict=user_id")
                .authorized(token)
                .header("Prefer", "resolution=merge-duplicates,return=representation")
                .post(body.toRequestBody(JSON_TYPE))
                .build()
            val stamp = http.newCall(push).execute().use { resp ->
                if (!resp.isSuccessful) throw HttpError(resp.code)
                json.decodeFromString<List<CloudStamp>>(resp.body?.string().orEmpty()).firstOrNull()?.updatedAt
            }
            val now = System.currentTimeMillis()
            prefs.edit().putString(KEY_REMOTE_SEEN, stamp).putLong(KEY_LAST_SYNC, now).apply()
            _state.update { it.copy(lastSyncAtMs = now, error = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Offline or server hiccup: retry quietly later.
            scheduleSync(60_000L)
        } finally {
            _state.update { it.copy(isSyncing = false) }
            syncMutex.unlock()
            if (resyncPending) {
                resyncPending = false
                scheduleSync()
            }
        }
    }

    // endregion

    // region Supabase REST

    @Serializable
    private data class CloudRow(
        val payload: ZsoundPortableBackup? = null,
        @SerialName("updated_at") val updatedAt: String
    )

    @Serializable
    private data class CloudStamp(@SerialName("updated_at") val updatedAt: String)

    @Serializable
    private data class CloudUpsert(
        @SerialName("user_id") val userId: String,
        val payload: ZsoundPortableBackup
    )

    @Serializable
    private data class TokenResponse(
        @SerialName("access_token") val accessToken: String,
        @SerialName("refresh_token") val refreshToken: String,
        @SerialName("expires_in") val expiresIn: Long = 3600,
        val user: TokenUser
    )

    @Serializable
    private data class TokenUser(
        val id: String,
        val email: String? = null,
        @SerialName("user_metadata") val meta: TokenMeta? = null
    )

    @Serializable
    private data class TokenMeta(
        @SerialName("full_name") val fullName: String? = null,
        val name: String? = null,
        @SerialName("avatar_url") val avatarUrl: String? = null,
        val picture: String? = null
    )

    private class HttpError(val code: Int) : Exception("HTTP $code")

    private fun Request.Builder.authorized(token: String): Request.Builder =
        header("apikey", anonKey).header("Authorization", "Bearer $token")

    private fun tokenRequest(grant: String, body: Map<String, String>): AccountSession {
        val req = Request.Builder()
            .url("$baseUrl/auth/v1/token?grant_type=$grant")
            .header("apikey", anonKey)
            .post(json.encodeToString(body).toRequestBody(JSON_TYPE))
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw HttpError(resp.code)
            val t = json.decodeFromString<TokenResponse>(resp.body?.string().orEmpty())
            return AccountSession(
                accessToken = t.accessToken,
                refreshToken = t.refreshToken,
                expiresAtMs = System.currentTimeMillis() + t.expiresIn * 1000L,
                userId = t.user.id,
                email = t.user.email,
                displayName = t.user.meta?.fullName ?: t.user.meta?.name,
                avatarUrl = t.user.meta?.avatarUrl ?: t.user.meta?.picture
            )
        }
    }

    private fun validToken(): String {
        val s = _state.value.session ?: throw HttpError(401)
        if (s.expiresAtMs - System.currentTimeMillis() > 60_000L) return s.accessToken
        return try {
            tokenRequest("refresh_token", mapOf("refresh_token" to s.refreshToken)).also { setSession(it) }.accessToken
        } catch (e: HttpError) {
            // Refresh token revoked: back to guest mode, local data untouched.
            setSession(null)
            _state.update { it.copy(error = "Session expirée : reconnecte-toi pour synchroniser.") }
            throw e
        }
    }

    // endregion

    companion object {
        const val REDIRECT = "zsound://auth-callback"
        private const val KEY_SESSION = "session"
        private const val KEY_VERIFIER = "verifier"
        private const val KEY_REMOTE_SEEN = "remoteSeen"
        private const val KEY_LAST_SYNC = "lastSync"
        private val JSON_TYPE = "application/json".toMediaType()

        private fun base64Url(bytes: ByteArray): String =
            Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

        private fun randomVerifier(): String = base64Url(ByteArray(32).also { SecureRandom().nextBytes(it) })

        private fun challenge(verifier: String): String =
            base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

        /** Supabase returns timestamptz in UTC ("2026-12-20T21:14:03.123456+00:00"); seconds are enough here. */
        fun parseTimestamp(raw: String): Long = runCatching {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
                .apply { timeZone = TimeZone.getTimeZone("UTC") }
                .parse(raw.take(19))?.time ?: 0L
        }.getOrDefault(0L)
    }
}

/** AES-GCM with a key that never leaves the Android Keystore: tokens are unreadable outside this device. */
private object SessionCrypto {
    private const val ALIAS = "zsound_account"
    private const val TRANSFORM = "AES/GCM/NoPadding"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    fun decrypt(blob: String): String {
        val raw = Base64.decode(blob, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
        return String(cipher.doFinal(raw.copyOfRange(12, raw.size)), Charsets.UTF_8)
    }
}
