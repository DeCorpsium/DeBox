package com.debox.app.data

import android.content.Context
import android.util.Patterns
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.debox.app.data.db.UserDao
import com.debox.app.data.db.UserEntity
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class AuthException(message: String) : Exception(message)

/** Google sign-in is not configured yet (no Web Client ID). */
class GoogleNotConfigured : Exception("Google sign-in is not configured")

/**
 * Accounts: email + password or Google. Stored on the device (Room),
 * the password only as a PBKDF2 hash with a random salt.
 */
class AuthRepository(
    private val dao: UserDao,
    private val settings: SettingsRepository,
) {
    val session = settings.session

    @OptIn(ExperimentalCoroutinesApi::class)
    val currentUser: Flow<UserEntity?> = settings.session.flatMapLatest { email ->
        if (email == null) flowOf(null) else dao.observe(email)
    }

    suspend fun register(name: String, email: String, password: String, repeat: String): Result<Unit> =
        runCatching {
            val mail = normalize(email)
            if (name.isBlank()) throw AuthException("Enter your name")
            validate(mail, password)
            if (password != repeat) throw AuthException("Passwords don't match")
            if (dao.find(mail) != null) throw AuthException("An account with this email already exists")
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            dao.insert(
                UserEntity(
                    email = mail,
                    displayName = name.trim(),
                    salt = b64(salt),
                    hash = b64(hash(password, salt)),
                    createdAt = System.currentTimeMillis(),
                )
            )
            settings.setSession(mail)
        }

    suspend fun login(email: String, password: String): Result<Unit> = runCatching {
        val mail = normalize(email)
        validate(mail, password)
        val user = dao.find(mail) ?: throw AuthException("Account not found. Please sign up.")
        if (user.hash.isEmpty()) throw AuthException("This account was created with Google — use the Google button")
        val expected = Base64.getDecoder().decode(user.hash)
        val actual = hash(password, Base64.getDecoder().decode(user.salt))
        if (!MessageDigest.isEqual(expected, actual)) throw AuthException("Wrong password")
        settings.setSession(mail)
    }

    /** Google sign-in (Credential Manager). [activityContext] must be an Activity. */
    suspend fun signInWithGoogle(activityContext: Context): Result<Unit> = runCatching {
        val clientId = settings.googleClientId.value
        if (clientId.isBlank()) throw GoogleNotConfigured()

        val option = GetSignInWithGoogleOption.Builder(clientId).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val result = try {
            CredentialManager.create(activityContext).getCredential(activityContext, request)
        } catch (e: GetCredentialCancellationException) {
            throw AuthException("Sign-in cancelled")
        } catch (e: NoCredentialException) {
            throw AuthException("There is no Google account on this phone")
        } catch (e: GetCredentialException) {
            val msg = e.message.orEmpty()
            if ("28444" in msg || "28442" in msg || "eveloper console" in msg) {
                throw AuthException("Google rejected the sign-in: check the Web Client ID and SHA-1 in Google Cloud (see README)")
            }
            throw AuthException("Google error: ${msg.ifBlank { e.type }}")
        }

        val cred = result.credential
        if (cred !is CustomCredential || cred.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw AuthException("Google returned an unknown credential type")
        }
        val google = GoogleIdTokenCredential.createFrom(cred.data)
        val email = google.id.trim().lowercase()
        val name = google.displayName?.ifBlank { null } ?: email.substringBefore('@')
        val photo = google.profilePictureUri?.toString()

        val existing = dao.find(email)
        if (existing == null) {
            dao.insert(
                UserEntity(
                    email = email, displayName = name, salt = "", hash = "",
                    createdAt = System.currentTimeMillis(), provider = "google", photoUrl = photo,
                )
            )
        } else {
            dao.update(existing.copy(photoUrl = photo ?: existing.photoUrl))
        }
        settings.setSession(email)
    }

    suspend fun logout() = settings.setSession(null)

    suspend fun currentUserOnce(): UserEntity? = settings.session.value?.let { dao.find(it) }

    private fun normalize(email: String) = email.trim().lowercase()

    private fun validate(email: String, password: String) {
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) throw AuthException("Invalid email address")
        if (password.length < 6) throw AuthException("Password must be at least 6 characters")
    }

    private suspend fun hash(password: String, salt: ByteArray): ByteArray = withContext(Dispatchers.Default) {
        val spec = PBEKeySpec(password.toCharArray(), salt, 120_000, 256)
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    private fun b64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
}
