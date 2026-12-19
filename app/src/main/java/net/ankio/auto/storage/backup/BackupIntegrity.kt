package net.ankio.auto.storage.backup

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.security.MessageDigest

/** Stream large DB exports; old v203 archives do not have a file inventory. */
internal object BackupIntegrity {
    const val VERSION = 204

    fun inventory(root: File): Map<String, String> {
        check(File(root, "auto.db").length() > 0) { "备份中缺少数据库" }
        val buffer = ByteArray(64 * 1024)
        val digest = MessageDigest.getInstance("SHA-256")
        return root.walkTopDown().filter { it.isFile && it != File(root, "auto.index") }.associate { file ->
            file.inputStream().use { stream ->
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            file.relativeTo(root).invariantSeparatorsPath to
                digest.digest().joinToString("") { "%02x".format(it) }
        }
    }

    fun verify(root: File, index: JsonObject) {
        check(File(root, "auto.db").length() > 0) { "备份中缺少数据库" }
        if (index.get("version").asInt < VERSION) return
        val expected = checkNotNull(index.getAsJsonObject("files")) { "备份缺少文件校验信息" }
        val actual = inventory(root)
        check(expected.size() == actual.size && actual.all { (path, hash) ->
            expected.get(path)?.asString == hash
        }) { "备份文件缺失或已损坏，请重新选择备份" }
    }

    fun confirmImport(body: String) {
        check(JsonParser.parseString(body).asJsonObject.get("code")?.asInt == 200) {
            "数据库导入未成功，已停止恢复设置"
        }
    }
}
