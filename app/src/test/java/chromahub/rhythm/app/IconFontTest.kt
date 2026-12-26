package chromahub.rhythm.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class IconFontTest {
    /** The icon font only holds the icons listed when it was cut; a missing one shows as plain text. */
    @Test
    fun `every icon in the code is in the font`() {
        val inFont = javaClass.getResource("/icon_names.txt")!!.readText().lines().toSet()
        val icon = Regex("""MaterialSymbolIcon\(\s*(?:name\s*=\s*)?(?:if \([^"]*\) )?"([a-z0-9_]+)"(?: else "([a-z0-9_]+)")?""")
        val used = File("src/main/java").walk().filter { it.extension == "kt" }
            .flatMap { icon.findAll(it.readText()) }
            .flatMap { it.groupValues.drop(1) }
            .filter { it.isNotEmpty() }
            .toSet()
        assertEquals("Run scripts/subset_icons.py", emptySet<String>(), used - inFont)
    }
}
