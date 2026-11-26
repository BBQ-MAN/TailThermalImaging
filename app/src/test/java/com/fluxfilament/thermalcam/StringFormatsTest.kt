/*
 * Copyright (C) 2026 Damirusnik
 * Copyright (C) 2026 BBQ-MAN (Kelvinscope+ changes)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package com.fluxfilament.thermalcam

import java.io.File
import java.util.IllegalFormatConversionException
import java.util.IllegalFormatException
import java.util.Locale
import java.util.MissingFormatArgumentException
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every string that takes arguments has to survive String.format: a bare "%" followed by a
 * space and a bracket is read as a format flag and throws when the screen is opened -
 * which neither lint nor a build catches (a real crash in the first measurement-conditions
 * dialog). Strings without placeholders are shown as they are and are not checked.
 */
class StringFormatsTest {

    private val placeholder = Regex("""%(\d+\$)?[sdfx]|%\d+\$[sdf]|%\.\d[f]""")

    @Test
    fun everyFormattedStringFormatsInEveryLanguage() {
        val res = File("src/main/res")
        val bad = ArrayList<String>()
        var checked = 0
        for (dir in res.listFiles { f -> f.name.startsWith("values") }!!.sorted()) {
            val file = File(dir, "strings.xml")
            if (!file.exists()) continue
            val text = file.readText()
            for (m in Regex("""<string name="(\w+)"([^>]*)>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(text)) {
                val (name, attrs, raw) = m.destructured
                if ("formatted=\"false\"" in attrs || !placeholder.containsMatchIn(raw)) continue
                val value = raw.replace("\\'", "'").replace("\\n", "\n").replace("&amp;", "&").replace("&lt;", "<")
                checked++
                try {
                    String.format(Locale.US, value, 1, 2, 3, 4, 5, 6)
                } catch (e: IllegalFormatConversionException) {
                    // an argument of the wrong kind for the guess above: the string itself parses
                } catch (e: MissingFormatArgumentException) {
                    // more placeholders than guessed arguments
                } catch (e: IllegalFormatException) {
                    bad += "${dir.name}/$name: ${e.javaClass.simpleName}"
                }
            }
        }
        assertTrue("checked only $checked strings", checked > 50)
        assertTrue("strings that cannot be formatted: $bad", bad.isEmpty())
    }
}
