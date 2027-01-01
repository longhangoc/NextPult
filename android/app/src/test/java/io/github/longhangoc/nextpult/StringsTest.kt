package io.github.longhangoc.nextpult

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class StringsTest {
    /** name -> the format arguments it takes; a mismatch between languages would crash at run time. */
    private fun read(path: String) = Regex("""<string name="(\w+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
        .findAll(File(path).readText())
        .associate { m -> m.groupValues[1] to Regex("""%\d\$[sd]""").findAll(m.groupValues[2]).map { it.value }.sorted().toList() }

    @Test fun vietnameseHasTheSameStringsAndArgumentsAsEnglish() {
        val english = read("src/main/res/values/strings.xml") - "app_name"
        assertEquals(english, read("src/main/res/values-vi/strings.xml"))
    }
}
