package app.umjikey.secure

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * 안드로이드 키스토어의 키로 잠그는 금고. 키는 기기의 보안 하드웨어(있으면)에서 만들어지고
 * 앱도 키 자체는 꺼내 볼 수 없다. 앱을 지우면 키도 사라진다.
 *
 * 잠금 키는 화면 잠금(지문·얼굴·PIN·패턴·비밀번호)으로 본인 확인을 한 뒤 [AUTH_WINDOW_SECONDS]초 동안만
 * 쓸 수 있다. 화면 잠금을 없애면 키가 무효가 되어 잠금 항목은 되살릴 수 없다.
 */
class KeystoreVault : Vault() {

    override fun key(locked: Boolean): SecretKey {
        if (locked && Build.VERSION.SDK_INT < 30) {
            throw UnavailableException("잠금 항목은 안드로이드 11 이상에서 쓸 수 있습니다")
        }
        val alias = if (locked) LOCKED_ALIAS else MAIN_ALIAS
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }

        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .apply {
                if (locked && Build.VERSION.SDK_INT >= 30) {
                    setUserAuthenticationRequired(true)
                    setUserAuthenticationParameters(
                        AUTH_WINDOW_SECONDS,
                        KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
                    )
                }
            }
            .build()
        return try {
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(spec) }.generateKey()
        } catch (e: GeneralSecurityException) {
            // 화면 잠금이 없으면 본인 확인이 필요한 키를 만들 수 없다.
            if (locked) throw UnavailableException("잠금 항목을 쓰려면 기기에 화면 잠금(PIN·패턴·지문 등)을 설정해야 합니다")
            throw e
        } catch (e: IllegalStateException) {
            if (locked) throw UnavailableException("잠금 항목을 쓰려면 기기에 화면 잠금(PIN·패턴·지문 등)을 설정해야 합니다")
            throw e
        }
    }

    override fun classify(e: GeneralSecurityException, locked: Boolean): Exception = when (e) {
        is UserNotAuthenticatedException -> LockedException()
        is KeyPermanentlyInvalidatedException -> {
            // 다시 쓸 수 없는 키는 지워서, 다음에 새 키가 만들어지게 한다.
            runCatching {
                KeyStore.getInstance(PROVIDER).apply { load(null) }.deleteEntry(if (locked) LOCKED_ALIAS else MAIN_ALIAS)
            }
            KeyLostException()
        }
        else -> KeyLostException()
    }

    companion object {
        /** 본인 확인 뒤 잠금 항목을 쓸 수 있는 시간(초). */
        const val AUTH_WINDOW_SECONDS = 30
        private const val PROVIDER = "AndroidKeyStore"
        private const val MAIN_ALIAS = "umjikey.snippets.main.v1"
        private const val LOCKED_ALIAS = "umjikey.snippets.locked.v1"
    }
}
