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

/**
 * What the measurement is made under, as the user sets it: how far away the target is,
 * how humid and warm the air between is, and how warm the camera's protective window is.
 * (The reflected temperature and the emissivity have their own controls on the
 * emissivity screen.)
 *
 * At the defaults - 1 m, 50 %, 20 C, window 25 C - the transmission works out to the
 * 0.9957 the app has always assumed, so nothing moves until a value is changed. Far
 * away, in humid air, the air takes a share of the radiation and adds its own; leaving
 * the defaults in then reads the target colder than it is.
 */
data class Conditions(
    val distanceM: Double = 1.0,
    val humidityPercent: Double = 50.0,
    val airC: Double = 20.0,
    val windowC: Double = 25.0,
) {
    /** Every value inside its range; the camera's model is not meant for more. */
    fun clamped() = Conditions(
        distanceM.coerceIn(DISTANCE.first, DISTANCE.second),
        humidityPercent.coerceIn(HUMIDITY.first, HUMIDITY.second),
        airC.coerceIn(AIR.first, AIR.second),
        windowC.coerceIn(WINDOW.first, WINDOW.second),
    )

    val isDefault: Boolean get() = this == Conditions()

    fun applyTo(planck: Planck): Planck = clamped().let {
        planck.withConditions(it.distanceM, it.humidityPercent / 100.0, it.airC, it.windowC)
    }

    companion object {
        val DISTANCE = 0.1 to 200.0
        val HUMIDITY = 0.0 to 100.0
        val AIR = -40.0 to 60.0
        val WINDOW = -40.0 to 80.0

        /** What [planck] is read under now (a re-read snapshot brings its own). */
        fun of(planck: Planck) = Conditions(
            planck.objectDistance, planck.relativeHumidity * 100.0,
            planck.atmosphericTemperature - 273.15, planck.irWindowTemperature - 273.15,
        )

        /**
         * The four fields as typed, or null if any is not a number or falls outside its
         * range. A comma is read as a decimal point: half the keyboards have no dot.
         */
        fun parse(distance: String, humidity: String, air: String, window: String): Conditions? {
            fun n(s: String) = s.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
            val c = Conditions(n(distance) ?: return null, n(humidity) ?: return null, n(air) ?: return null, n(window) ?: return null)
            return c.takeIf { it == it.clamped() }
        }
    }
}
