package app.umjikey.secure

import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 잠금 항목을 쓰려면 먼저 본인 확인(지문·PIN 등)이 필요하다. */
class LockedException : Exception("본인 확인이 필요합니다")

/** 키가 더는 쓸 수 없게 됐다(화면 잠금을 없앴거나 저장된 내용이 손상됐다). 그 키로 잠근 내용은 되살릴 수 없다. */
class KeyLostException : Exception("저장된 내용을 열 수 없습니다")

/** 이 기기에서는 쓸 수 없다(화면 잠금이 없거나 안드로이드 버전이 낮다). */
class UnavailableException(message: String) : Exception(message)

/**
 * 상용구를 암호화해 두는 금고. AES-256-GCM으로 잠그고, 키는 [key]가 내준다.
 * 실제 기기에서는 키가 안드로이드 키스토어 안에만 있어 앱 밖으로 꺼낼 수 없다([KeystoreVault]).
 *
 * 키는 두 가지다.
 * - 보통 키: 파일 전체를 잠근다. 저장된 파일만 빼내서는 읽을 수 없게 한다.
 * - 잠금 키([locked]): 암호처럼 민감한 항목을 한 번 더 잠근다. 본인 확인을 한 직후에만 쓸 수 있다.
 */
abstract class Vault {
    protected abstract fun key(locked: Boolean): SecretKey

    /** 키 저장소가 낸 오류를 위 세 가지 가운데 하나로 바꾼다. */
    protected open fun classify(e: GeneralSecurityException, locked: Boolean): Exception = KeyLostException()

    fun seal(plain: ByteArray, locked: Boolean): ByteArray = guarded(locked) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key(locked))
        val iv = cipher.iv
        byteArrayOf(VERSION, iv.size.toByte()) + iv + cipher.doFinal(plain)
    }

    fun open(sealed: ByteArray, locked: Boolean): ByteArray = guarded(locked) {
        if (sealed.size < 2 || sealed[0] != VERSION) throw KeyLostException()
        val ivSize = sealed[1].toInt()
        if (ivSize !in 12..16 || sealed.size < 2 + ivSize + TAG_BITS / 8) throw KeyLostException()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(locked), GCMParameterSpec(TAG_BITS, sealed, 2, ivSize))
        cipher.doFinal(sealed, 2 + ivSize, sealed.size - 2 - ivSize)
    }

    private inline fun <T> guarded(locked: Boolean, block: () -> T): T = try {
        block()
    } catch (e: GeneralSecurityException) {
        throw classify(e, locked)
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val VERSION: Byte = 1
    }
}
