package app.umjikey.secure

import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.WindowManager

/**
 * 잠금 항목을 쓰기 전에 본인 확인(지문·얼굴·PIN·패턴·비밀번호)을 받는 투명한 화면.
 * 확인에 성공하면 잠금 키가 잠깐 풀리고, 이 화면은 바로 닫힌다.
 */
class UnlockActivity : Activity() {
    private val cancel = CancellationSignal()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (savedInstanceState != null) {
            finish()
            return
        }
        if (Build.VERSION.SDK_INT < 30) {
            finish()
            return
        }
        val prompt = BiometricPrompt.Builder(this)
            .setTitle("엄지키 잠금 항목")
            .setSubtitle("입력하려면 본인 확인이 필요합니다")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
            .build()
        prompt.authenticate(
            cancel, mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    succeededAt = SystemClock.elapsedRealtime()
                    setResult(RESULT_OK)
                    finish()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    failedAt = SystemClock.elapsedRealtime()
                    setResult(RESULT_CANCELED)
                    finish()
                }
            },
        )
    }

    override fun onDestroy() {
        cancel.cancel()
        super.onDestroy()
    }

    companion object {
        /** 마지막으로 본인 확인에 성공한 때(기기가 켜진 뒤로 흐른 시간). */
        @Volatile
        var succeededAt = 0L
            private set

        /** 마지막으로 본인 확인을 그만두거나 실패한 때. */
        @Volatile
        var failedAt = 0L
            private set
    }
}
