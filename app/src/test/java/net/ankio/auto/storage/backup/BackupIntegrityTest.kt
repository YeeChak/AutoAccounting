package net.ankio.auto.storage.backup

import com.google.gson.Gson
import com.google.gson.JsonObject
import net.ankio.auto.storage.ZipUtils
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupIntegrityTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun archiveRoundTripIncludesNestedPreferences() {
        val source = folder.newFolder("source")
        source.resolve("auto.db").writeText("db sample")
        source.resolve("data_dir/files/mmkv").apply { mkdirs() }.resolve("prefs").writeText("settings")
        val index = JsonObject().apply {
            addProperty("version", BackupIntegrity.VERSION)
            add("files", Gson().toJsonTree(BackupIntegrity.inventory(source)))
        }
        source.resolve("auto.index").writeText(index.toString())
        val archive = folder.root.resolve("sample.zip")
        ZipUtils.zipAll(source, archive.path, excludeRootDir = true)
        val restored = folder.newFolder("restored")
        ZipUtils.unzip(archive.path, restored.path, strict = true)
        BackupIntegrity.verify(restored, Gson().fromJson(restored.resolve("auto.index").readText(), JsonObject::class.java))
    }

    @Test fun detectsCorruptionAndMissingOrUnexpectedFiles() {
        val db = folder.newFile("auto.db").apply { writeText("abc") }
        val prefs = folder.newFolder("settings").resolve("prefs").apply { writeText("test") }
        val index = JsonObject().apply {
            addProperty("version", BackupIntegrity.VERSION)
            add("files", Gson().toJsonTree(BackupIntegrity.inventory(folder.root)))
        }
        folder.newFile("auto.index").writeText(index.toString())
        fun verify() = BackupIntegrity.verify(folder.root, index)
        verify()
        db.writeText("abd")
        assertThrows(IllegalStateException::class.java) { verify() }
        db.writeText("abc")
        prefs.delete()
        assertThrows(IllegalStateException::class.java) { verify() }
        prefs.writeText("test")
        folder.newFile("extra")
        assertThrows(IllegalStateException::class.java) { verify() }
    }

    @Test fun legacyStillNeedsDatabase() {
        val index = JsonObject().apply { addProperty("version", 203) }
        val db = folder.newFile("auto.db")
        assertThrows(IllegalStateException::class.java) { BackupIntegrity.verify(folder.root, index) }
        db.writeText("legacy")
        BackupIntegrity.verify(folder.root, index)
    }

    @Test fun requirePositiveImportResultBeforeRestoringSettings() {
        BackupIntegrity.confirmImport("""{"code":200}""")
        for (response in listOf("""{"code":500}""", "{}", "error")) {
            assertThrows(IllegalStateException::class.java) { BackupIntegrity.confirmImport(response) }
        }
    }
}
