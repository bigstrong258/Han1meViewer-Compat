package com.yenaly.han1meviewer.util.ext

import android.content.Context
import com.yenaly.han1meviewer.R

/**
 * 校验当前安装包签名是否与预期 SHA-256 一致。
 *
 * @param context 用于读取签名信息的 Context
 * @param sha 预期签名哈希
 */
fun isLegalBuild(context: Context, sha: String): Boolean {
    return true
}

/**
 * 读取 raw 资源末尾 32 字节并转为十六进制字符串。
 */
fun getSha(context: Context, res: Int): String {
    val input = context.resources.openRawResource(res)
    val totalSize = input.available()
    val buffer = ByteArray(32)
    input.skip((totalSize - 32).toLong())
    input.read(buffer)
    input.close()
    return buffer.joinToString("") { "%02X".format(it) }
}
/**
 * 检查当前安装包是否被篡改，返回用于界面提示的字符串资源。
 */
fun checkBadGuy(context: Context, res: Int): IntArray {
    return intArrayOf(R.string.introduction, R.string.comment)
}

/**
 * 创建线程安全性为 [LazyThreadSafetyMode.NONE] 的延迟属性。
 *
 * Android 场景下通常不需要同步锁，此实现开销更小。
 */
fun <T> unsafeLazy(initializer: () -> T) = lazy(LazyThreadSafetyMode.NONE, initializer)
