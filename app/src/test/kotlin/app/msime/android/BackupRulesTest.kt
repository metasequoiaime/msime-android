package app.msime.android

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

class BackupRulesTest {
    private val sources = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.map { it.readText() }

    private val rebuiltFromAssets = setOf("dict", "opencc", "helpcode")

    private fun root(path: String): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path)).documentElement

    private fun Element.children(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private fun includes(element: Element): List<String> = element.children().map {
        assertEquals("include", it.tagName)
        "${it.getAttribute("domain")}:${it.getAttribute("path")}"
    }

    private fun filesTheAppKeeps(): Set<String> {
        val opened = Regex("""File\((?:context\.)?filesDir, "([^"]+)"\)""")
        return sources.flatMap { text -> opened.findAll(text).map { it.groupValues[1] } }.toSet() - rebuiltFromAssets
    }

    private fun databasesTheAppKeeps(): Set<String> {
        val opened = Regex("""SQLiteOpenHelper\(\s*context,\s*([A-Z_]+),""")
        return sources.flatMap { text -> opened.findAll(text).map { it.groupValues[1] } }
            .flatMap { constant(it) }
            .toSet()
    }

    private fun preferencesTheAppKeeps(): Set<String> {
        val opened = Regex("""getSharedPreferences\(\s*([\w."]+),""")
        return sources.flatMap { text -> opened.findAll(text).map { it.groupValues[1] } }
            .flatMap { argument ->
                val literal = argument.startsWith("\"")
                if (literal) listOf(argument.trim('"')) else constant(argument.substringAfterLast('.'))
            }
            .toSet()
    }

    private fun constant(name: String): List<String> {
        val declared = Regex("""const val $name = "([^"]+)"""")
        val values = sources.flatMap { text -> declared.findAll(text).map { it.groupValues[1] } }.toList()
        check(values.isNotEmpty()) { name }
        return values
    }

    private val settings = "sharedpref:msime_settings.xml"

    private val publishedUserDictionary = "file:user_dict.tsv"

    private fun userData(): Set<String> {
        val preferences = preferencesTheAppKeeps().map { "sharedpref:$it.xml" }
        val files = filesTheAppKeeps().map { if (it.contains('.')) "file:$it" else "file:$it/" }
        val databases = databasesTheAppKeeps().map { "database:$it" }
        return (preferences + files + databases).toSet() - settings
    }

    @Test
    fun theManifestDeclaresBothRuleSets() {
        val application = root("src/main/AndroidManifest.xml").children().single { it.tagName == "application" }
        assertEquals("@xml/data_extraction_rules", application.getAttribute("android:dataExtractionRules"))
        assertEquals("@xml/backup_rules", application.getAttribute("android:fullBackupContent"))
    }

    @Test
    fun newAndroidSendsSettingsAndTheOldDictionaryToTheCloudAndEverythingToANewPhone() {
        val sections = root("src/main/res/xml/data_extraction_rules.xml").children().associateBy { it.tagName }
        assertEquals(setOf("cloud-backup", "device-transfer"), sections.keys)
        assertEquals(listOf(settings, publishedUserDictionary), includes(sections.getValue("cloud-backup")))
        assertEquals(userData() + settings, includes(sections.getValue("device-transfer")).toSet())
    }

    @Test
    fun oldAndroidKeepsTheSameTwoInTheCloudAndTheRestForANewPhone() {
        val rules = root("src/main/res/xml/backup_rules.xml")
        assertEquals(userData() + settings, includes(rules).toSet())
        val everywhere = setOf(settings, publishedUserDictionary)
        assertEquals(
            includes(rules).map { if (it in everywhere) "" else "deviceToDeviceTransfer" },
            rules.children().map { it.getAttribute("requireFlags") }
        )
    }
}
