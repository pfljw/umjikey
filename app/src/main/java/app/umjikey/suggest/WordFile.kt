package app.umjikey.suggest

import android.content.Context
import java.io.File

/**
 * 입력 기록을 앱 전용 저장 공간의 파일 하나에 둔다. 기기 밖으로 나가지 않고(앱에 인터넷 권한이 없다),
 * 기기 백업에서도 뺀다(res/xml의 백업 규칙).
 */
object WordFile {
    const val NAME = "words.tsv"

    @Volatile
    private var store: WordStore? = null

    /** 입력기 서비스와 설정 화면이 같은 기록을 본다. */
    fun store(context: Context): WordStore =
        store ?: synchronized(this) {
            store ?: WordStore().also { s ->
                val file = File(context.filesDir, NAME)
                if (file.exists()) runCatching { s.load(file.readText()) }
                store = s
            }
        }

    /** 바뀐 것이 있을 때만, 화면을 붙잡지 않도록 다른 스레드에서 쓴다. */
    fun saveIfDirty(context: Context) {
        val s = store ?: return
        if (!s.dirty) return
        val dir = context.filesDir
        Thread {
            synchronized(this) {
                runCatching {
                    val tmp = File(dir, "$NAME.tmp")
                    tmp.writeText(s.serialize())
                    if (!tmp.renameTo(File(dir, NAME))) tmp.delete()
                }
            }
        }.start()
    }

    fun clear(context: Context) {
        store(context).clear()
        saveIfDirty(context)
    }
}
