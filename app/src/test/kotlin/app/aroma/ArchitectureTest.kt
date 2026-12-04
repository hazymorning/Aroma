package app.aroma

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * How the app's parts may lean on each other, read from the code. The phone's data is the app's own:
 * Mealie is one place to sync it with, so nothing but the sync knows Mealie's types.
 */
class ArchitectureTest {
    private val root = File("src/main/kotlin/app/aroma")

    @Test
    fun onlyTheSyncKnowsMealie() {
        val mealie = Regex("""^import app\.aroma\.data\.sync\.mealie\.""")
        val found =
            listOf("core", "feature", "ui", "widget").flatMap { dir ->
                File(root, dir).walk().filter { it.extension == "kt" }.flatMap { file ->
                    file.readLines().filter { mealie.containsMatchIn(it) }.map { "${file.relativeTo(root)}: $it" }
                }
            }
        assertTrue("Only the sync with Mealie may use its types:\n" + found.joinToString("\n"), found.isEmpty())
    }

    @Test
    fun theModelKnowsNothingOfStorageOrScreens() {
        val outside = Regex("""^import (android|androidx|app\.aroma\.(data|feature|ui|widget))\.""")
        val found =
            File(root, "core").walk().filter { it.extension == "kt" }.flatMap { file ->
                file.readLines().filter { outside.containsMatchIn(it) }.map { "${file.relativeTo(root)}: $it" }
            }
        assertTrue("The model stands on its own:\n" + found.joinToString("\n"), found.toList().isEmpty())
    }
}
