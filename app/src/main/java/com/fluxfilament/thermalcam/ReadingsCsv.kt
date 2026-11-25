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

import java.util.Locale

/**
 * The readings a re-analysed snapshot shows, as a small table for a spreadsheet:
 * one row per spot, area, the line and the two extremes, in degrees Celsius with
 * dots and commas whatever the phone's language, like the other CSV files. The full
 * grid of temperatures is the other export; this is what was measured on it.
 */
object ReadingsCsv {

    const val HEADER = "kind,name,value_c,max_c,mean_c,min_c,emissivity\n"

    class Row(
        val kind: String,
        val name: String,
        val value: Double = Double.NaN,
        val max: Double = Double.NaN,
        val mean: Double = Double.NaN,
        val min: Double = Double.NaN,
        val emissivity: Double = Double.NaN,
    )

    fun build(rows: List<Row>): String {
        val sb = StringBuilder(HEADER)
        for (r in rows) {
            sb.append(field(r.kind)).append(',').append(field(r.name)).append(',')
                .append(num(r.value, 2)).append(',').append(num(r.max, 2)).append(',')
                .append(num(r.mean, 2)).append(',').append(num(r.min, 2)).append(',')
                .append(num(r.emissivity, 2)).append('\n')
        }
        return sb.toString()
    }

    /** Quoted when it holds a comma or a quote, so a name cannot shift the columns. */
    private fun field(s: String) =
        if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    private fun num(v: Double, digits: Int) =
        if (v.isNaN()) "" else String.format(Locale.US, "%.${digits}f", v)
}
