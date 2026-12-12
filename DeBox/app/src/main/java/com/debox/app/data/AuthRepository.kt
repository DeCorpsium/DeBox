package com.debox.app.data

import android.util.Patterns
import com.debox.app.data.db.UserDao
import com.debox.app.data.db.UserEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class AuthException(message: String) : Exception(message)

/**
 * Акаунти за поштою та паролем. Зберігаються на пристрої (Room),
 * пароль — лише у вигляді хешу PBKDF2 з випадковою сіллю.
 */
class AuthRepository(
    private val dao: UserDao,
    private val settings: SettingsRepository,
) {
    val session = settings.session

    suspend fun register(name: String, email: String, password: String, repeat: String): Result<Unit> =
        runCatching {
            val mail = normalize(email)
            if (name.isBlank()) throw AuthException("Вкажіть ім'я")
            validate(mail, password)
            if (password != repeat) throw AuthException("Паролі не збігаються")
            if (dao.find(mail) != null) throw AuthException("Акаунт з такою поштою вже існує")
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
        val user = dao.find(mail) ?: throw AuthException("Акаунт не знайдено. Зареєструйтеся.")
        val expected = Base64.getDecoder().decode(user.hash)
        val actual = hash(password, Base64.getDecoder().decode(user.salt))
        if (!MessageDigest.isEqual(expected, actual)) throw AuthException("Невірний пароль")
        settings.setSession(mail)
    }

    suspend fun logout() = settings.setSession(null)

    suspend fun currentUser(): UserEntity? = settings.session.value?.let { dao.find(it) }

    private fun normalize(email: String) = email.trim().lowercase()

    private fun validate(email: String, password: String) {
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) throw AuthException("Некоректна адреса пошти")
        if (password.length < 6) throw AuthException("Пароль має містити щонайменше 6 символів")
    }

    private suspend fun hash(password: String, salt: ByteArray): ByteArray = withContext(Dispatchers.Default) {
        val spec = PBEKeySpec(password.toCharArray(), salt, 120_000, 256)
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    private fun b64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
}
