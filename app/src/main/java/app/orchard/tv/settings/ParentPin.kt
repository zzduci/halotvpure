package app.orchard.tv.settings

import android.content.SharedPreferences
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** TV and phone have independent, persistent attempt limits. Old digests migrate on successful entry. */
internal object ParentPin {
    private const val ROUNDS = 60_000
    @Volatile private var boot = java.util.UUID.randomUUID().toString()
    fun init(context: android.content.Context) { boot = RestClock.bootId(context) }

    private val random = SecureRandom()

    private fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ROUNDS, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }

    private fun encoded(pin: String): String {
        val salt = ByteArray(16).also(random::nextBytes)
        return "v1:" + Base64.encodeToString(salt, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(derive(pin, salt), Base64.NO_WRAP)
    }

    @Synchronized fun set(prefs: SharedPreferences, pin: String?, arrows: Boolean) {
        val edit = prefs.edit().putString("pin_hash", pin?.let(::encoded)).putBoolean("pin_arrows", pin != null && arrows)
        for (lane in listOf("tv", "phone")) edit.remove("pin_misses_$lane").remove("pin_until_$lane")
            .remove("pin_elapsed_$lane").remove("pin_boot_$lane")
        edit.commit()
    }

    private fun cooling(prefs: SharedPreferences, lane: String, now: Long, elapsed: Long): Boolean {
        val left = if (prefs.getString("pin_boot_$lane", null) == boot)
            prefs.getLong("pin_elapsed_$lane", 0L) - elapsed
        else prefs.getLong("pin_until_$lane", 0L) - now
        return left in 1..900_000L
    }

    fun cooling(prefs: SharedPreferences): Boolean =
        cooling(prefs, "tv", System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime())

    @Synchronized fun matches(prefs: SharedPreferences, pin: String, remote: Boolean,
                              now: Long = System.currentTimeMillis(),
                              elapsed: Long = android.os.SystemClock.elapsedRealtime()): Boolean {
        if (pin.length != 4) return false
        val stored = prefs.getString("pin_hash", null) ?: return false
        val lane = if (remote) "phone" else "tv"
        val countKey = "pin_misses_$lane"
        val untilKey = "pin_until_$lane"
        val until = prefs.getLong(untilKey, 0)
        if (cooling(prefs, lane, now, elapsed)) return false
        val legacy = !stored.startsWith("v1:")
        val matches = runCatching {
            if (legacy) {
                val digest = MessageDigest.getInstance("SHA-256").digest("aerial:$pin".toByteArray(Charsets.UTF_8))
                digest.size * 2 == stored.length && MessageDigest.isEqual(digest, ByteArray(digest.size) {
                    stored.substring(2 * it, 2 * it + 2).toInt(16).toByte()
                })
            } else {
                val parts = stored.split(':')
                parts.size == 3 && MessageDigest.isEqual(derive(pin, Base64.decode(parts[1], Base64.NO_WRAP)),
                    Base64.decode(parts[2], Base64.NO_WRAP))
            }
        }.getOrDefault(false)
        val misses = prefs.getInt(countKey, 0)
        if (matches) {
            if (legacy || misses > 0 || until != 0L) {
                val edit = prefs.edit().remove(countKey).remove(untilKey).remove("pin_elapsed_$lane").remove("pin_boot_$lane")
                if (legacy) edit.putString("pin_hash", encoded(pin))
                edit.commit()
            }
        } else {
            val next = (misses + 1).coerceAtMost(25)
            val edit = prefs.edit().putInt(countKey, next)
            if (next >= 5) {
                val delay = (60_000L shl ((next / 5) - 1)).coerceAtMost(900_000L)
                edit.putLong(untilKey, now + delay).putLong("pin_elapsed_$lane", elapsed + delay)
                    .putString("pin_boot_$lane", boot)
            }
            edit.commit()
        }
        return matches
    }
}
