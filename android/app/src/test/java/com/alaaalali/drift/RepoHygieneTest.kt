package com.alaaalali.drift

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards repo hygiene that a plain JVM test can check: a fresh clone must be
 * able to run the Gradle wrapper and the ignore files must stay clean.
 */
class RepoHygieneTest {

    private fun repoRoot(): File {
        var dir = File(System.getProperty("user.dir")!!).absoluteFile
        while (true) {
            if (File(dir, "core/Cargo.toml").exists() && File(dir, ".gitignore").exists()) return dir
            dir = dir.parentFile ?: error("repo root not found from ${System.getProperty("user.dir")}")
        }
    }

    private fun ignoreRules(file: File): List<String> =
        file.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

    @Test
    fun gradleWrapperJarIsNotIgnored() {
        val root = repoRoot()
        assertFalse(
            "gradle-wrapper.jar must be committable, or a fresh clone cannot run ./gradlew",
            ignoreRules(File(root, ".gitignore")).any { it.endsWith("gradle-wrapper.jar") },
        )
        assertTrue(
            "the wrapper jar itself must exist",
            File(root, "android/gradle/wrapper/gradle-wrapper.jar").exists(),
        )
    }

    @Test
    fun ignoreFilesHaveNoDuplicateLines() {
        val root = repoRoot()
        assertEquals(
            "android/.gitignore must not repeat rules",
            emptyList<String>(),
            ignoreRules(File(root, "android/.gitignore")).groupingBy { it }.eachCount().filter { it.value > 1 }.keys.toList(),
        )
    }

    @Test
    fun backupAndTransferExcludeAppData() {
        val root = repoRoot()
        val manifest = File(root, "android/app/src/main/AndroidManifest.xml").readText()
        assertTrue(
            "manifest must point at the extraction rules",
            manifest.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""),
        )
        val rules = File(root, "android/app/src/main/res/xml/data_extraction_rules.xml").readText()
        val backup = rules.substringAfter("<cloud-backup>").substringBefore("</cloud-backup>")
        val transfer = rules.substringAfter("<device-transfer>").substringBefore("</device-transfer>")
        for ((name, section) in listOf("backup" to backup, "transfer" to transfer)) {
            for (domain in listOf("root", "file", "database", "sharedpref", "external")) {
                assertTrue(
                    "$name must exclude the $domain domain, or app data can still be copied",
                    section.contains("""<exclude domain="$domain" path="." />"""),
                )
            }
        }
    }
}
