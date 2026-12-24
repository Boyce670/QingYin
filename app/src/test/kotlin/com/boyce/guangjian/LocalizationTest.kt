package com.boyce.guangjian

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.*
import org.w3c.dom.Element

class LocalizationTest {
    private val res = File("src/main/res")
    private val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()

    private fun resources(folder: String): Map<String, String> = buildMap {
        for (file in res.resolve(folder).listFiles().orEmpty().filter { it.extension == "xml" }) {
            val entries = parser.parse(file).documentElement.childNodes
            for (i in 0 until entries.length) {
                val entry = entries.item(i) as? Element ?: continue
                if (entry.getAttribute("translatable") == "false") continue
                val name = entry.getAttribute("name")
                when (entry.tagName) {
                    "string" -> put(name, entry.textContent)
                    "plurals" -> {
                        val items = entry.getElementsByTagName("item")
                        for (j in 0 until items.length) {
                            val item = items.item(j) as Element
                            put(name + ":" + item.getAttribute("quantity"), item.textContent)
                        }
                    }
                }
            }
        }
    }

    @Test fun translationsCoverEveryLabelAndUseTheSameArguments() {
        val en = resources("values")
        val zh = resources("values-zh")
        assertEquals("QingYin", en["app_name"])
        assertEquals("轻印", zh["app_name"])
        assertEquals(zh.keys, en.keys.filterNot { it.endsWith(":one") }.toSet())
        val format = Regex("""%\d+\$[dsf]""")
        fun args(text: String) = format.findAll(text).map { it.value }.sorted().toList()
        for ((key, text) in en) {
            assertFalse(text.any { it in '一'..'鿿' }, "Chinese text in English: $key")
            if (key.endsWith(":other")) assertTrue(key.replace(":other", ":one") in en, key)
            assertEquals(args(zh.getValue(key.replace(":one", ":other"))), args(text), key)
        }
    }
}
