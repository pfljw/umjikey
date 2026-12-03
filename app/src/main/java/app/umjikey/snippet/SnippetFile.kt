package app.umjikey.snippet

import android.content.Context
import app.umjikey.secure.KeystoreVault
import java.io.File

/**
 * 상용구를 앱 전용 저장 공간의 파일 하나에 암호화해서 둔다. 기기 백업에서도 뺀다
 * (키가 이 기기 안에만 있어서 다른 기기로 옮겨도 열 수 없다).
 */
object SnippetFile {
    const val NAME = "snippets.bin"

    @Volatile
    private var store: SnippetStore? = null

    /** 저장된 파일을 열지 못했으면(키가 사라졌으면) true. 이때는 빈 목록으로 시작한다. */
    @Volatile
    var lost = false
        private set

    fun store(context: Context): SnippetStore =
        store ?: synchronized(this) {
            store ?: SnippetStore(KeystoreVault()).also { s ->
                val file = File(context.filesDir, NAME)
                if (file.exists()) {
                    lost = runCatching { s.import(file.readBytes()) }.isFailure
                }
                store = s
            }
        }

    /** 고칠 때마다 바로 쓴다(항목이 몇 개 안 된다). 임시 파일에 쓴 뒤 바꿔치기해서 쓰다 만 파일이 남지 않게 한다. */
    fun save(context: Context) = synchronized(this) {
        val s = store ?: return@synchronized
        val tmp = File(context.filesDir, "$NAME.tmp")
        tmp.writeBytes(s.export())
        if (!tmp.renameTo(File(context.filesDir, NAME))) tmp.delete()
        lost = false
    }
}
