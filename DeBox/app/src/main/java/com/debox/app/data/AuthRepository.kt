package com.debox.app.data

import android.content.Context
import android.util.Patterns
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.debox.app.R
import com.debox.app.data.db.UserDao
import com.debox.app.data.db.UserEntity
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.userProfileChangeRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class AuthException(message: String) : Exception(message)

/** Kept for compatibility; Google sign-in is now configured by google-services.json. */
class GoogleNotConfigured : Exception("Google sign-in is not configured")

/**
 * Accounts live in Firebase Authentication (email + password or Google), so the same
 * account works on every phone and cloud sync knows whose data it is.
 * A local copy (with a PBKDF2 password hash) is kept so you can still sign in offline.
 */
class AuthRepository(
    private val context: Context,
    private val dao: UserDao,
    private val settings: SettingsRepository,
) {
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()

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
            val user = try {
                auth.createUserWithEmailAndPassword(mail, password).await().user
            } catch (e: FirebaseAuthUserCollisionException) {
                throw AuthException("An account with this email already exists")
            } catch (e: FirebaseAuthWeakPasswordException) {
                throw AuthException("The password is too weak")
            } catch (e: FirebaseNetworkException) {
                throw AuthException("No internet connection — signing up needs the internet")
            } ?: throw AuthException("Could not create the account")
            runCatching { user.updateProfile(userProfileChangeRequest { displayName = name.trim() }).await() }
            saveLocal(mail, name.trim(), "email", null, password)
            settings.setSession(mail)
        }

    suspend fun login(email: String, password: String): Result<Unit> = runCatching {
        val mail = normalize(email)
        validate(mail, password)
        val local = dao.find(mail)
        try {
            val user = auth.signInWithEmailAndPassword(mail, password).await().user
                ?: throw AuthException("Sign-in failed")
            saveLocal(mail, user.displayName?.ifBlank { null } ?: local?.displayName ?: mail.substringBefore('@'), "email", user.photoUrl?.toString(), password)
        } catch (e: FirebaseNetworkException) {
            // Offline: accept the password stored on this phone
            if (local == null || !passwordMatches(local, password)) {
                throw AuthException("No internet connection, and this account isn't saved on this phone")
            }
        } catch (e: Exception) {
            if (e !is FirebaseAuthInvalidCredentialsException && e !is FirebaseAuthInvalidUserException) throw e
            // Account from an older DeBox version (stored only on this phone) → move it to the cloud
            if (local != null && local.hash.isNotEmpty() && passwordMatches(local, password)) {
                try {
                    auth.createUserWithEmailAndPassword(mail, password).await()
                    runCatching { auth.currentUser?.updateProfile(userProfileChangeRequest { displayName = local.displayName })?.await() }
                } catch (c: FirebaseAuthUserCollisionException) {
                    throw AuthException("Wrong password")
                }
            } else {
                throw AuthException("Wrong email or password")
            }
        }
        settings.setSession(mail)
    }

    /** Google sign-in via Credential Manager → Firebase. [activityContext] must be an Activity. */
    suspend fun signInWithGoogle(activityContext: Context): Result<Unit> = runCatching {
        val clientId = context.getString(R.string.default_web_client_id)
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
                throw AuthException("Google rejected the sign-in: check the SHA-1 in Firebase (see README)")
            }
            throw AuthException("Google error: ${msg.ifBlank { e.type }}")
        }

        val cred = result.credential
        if (cred !is CustomCredential || cred.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw AuthException("Google returned an unknown credential type")
        }
        val google = GoogleIdTokenCredential.createFrom(cred.data)
        val user: FirebaseUser = try {
            auth.signInWithCredential(GoogleAuthProvider.getCredential(google.idToken, null)).await().user
        } catch (e: FirebaseNetworkException) {
            throw AuthException("No internet connection")
        } ?: throw AuthException("Google sign-in failed")

        val email = (user.email ?: google.id).trim().lowercase()
        val name = user.displayName?.ifBlank { null } ?: google.displayName?.ifBlank { null } ?: email.substringBefore('@')
        saveLocal(email, name, "google", (user.photoUrl ?: google.profilePictureUri)?.toString(), null)
        settings.setSession(email)
    }

    suspend fun logout() {
        auth.signOut()
        runCatching { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) }
        settings.setSession(null)
    }

    suspend fun currentUserOnce(): UserEntity? = settings.session.value?.let { dao.find(it) }

    /** Saves/updates the account on this phone (for offline sign-in and the profile header). */
    private suspend fun saveLocal(email: String, name: String, provider: String, photo: String?, password: String?) {
        val existing = dao.find(email)
        var salt = existing?.salt.orEmpty()
        var hash = existing?.hash.orEmpty()
        if (password != null) {
            val s = ByteArray(16).also { SecureRandom().nextBytes(it) }
            salt = b64(s)
            hash = b64(hash(password, s))
        }
        val entity = UserEntity(
            email = email,
            displayName = name,
            salt = salt,
            hash = hash,
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            provider = if (existing?.provider == "google" && provider == "email") "google" else provider,
            photoUrl = photo ?: existing?.photoUrl,
        )
        if (existing == null) dao.insert(entity) else dao.update(entity)
    }

    private suspend fun passwordMatches(user: UserEntity, password: String): Boolean {
        if (user.hash.isEmpty() || user.salt.isEmpty()) return false
        val expected = Base64.getDecoder().decode(user.hash)
        val actual = hash(password, Base64.getDecoder().decode(user.salt))
        return MessageDigest.isEqual(expected, actual)
    }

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
