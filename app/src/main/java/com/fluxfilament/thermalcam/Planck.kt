/*
 * Copyright (C) 2026 Damirusnik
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
 *
 * The radiometric conversion is the Planck equation as applied by FLIR's
 * own metadata; the arrangement below follows fnoop/flirone-v4l2's
 * plank.h (C) 2015-2016 Thomas <tomas123@EEVblog>, GPL-2.0-or-later.
 * See NOTICE.
 */
package com.fluxfilament.thermalcam

import kotlin.math.exp
import kotlin.math.ln

/**
 * FLIR's model of how much of the radiation survives [distance] metres of air: two
 * exponentials with the camera's own alpha, beta and X, fed with the water vapour the
 * humidity and temperature give. The form is exiftool's and Thermimage's `raw2temp`
 * (a published, widely re-implemented equation), and the constants are the ones every
 * FLIR ONE JPEG carries in CameraInfo (AtmosphericTransAlpha1/2, Beta1/2, X).
 */
data class AirCoefficients(val alpha1: Double, val alpha2: Double, val beta1: Double, val beta2: Double, val x: Double) {

    /** Fraction transmitted over [distanceM] metres at [humidity] (0..1) and [airC] degrees. */
    fun transmission(distanceM: Double, humidity: Double, airC: Double): Double {
        val water = humidity * exp(1.5587 + 0.06939 * airC - 0.00027816 * airC * airC + 0.00000068455 * airC * airC * airC)
        val root = kotlin.math.sqrt(distanceM / 2.0)
        return x * exp(-root * (alpha1 + beta1 * kotlin.math.sqrt(water))) +
            (1 - x) * exp(-root * (alpha2 + beta2 * kotlin.math.sqrt(water)))
    }

    companion object {
        /** As the official app wrote them in the JPEG of this fork's unit; the same in every FLIR ONE file seen. */
        val FLIR = AirCoefficients(0.006569, 0.01262, -0.002276, -0.006677, 1.9)
    }
}

/**
 * Converts raw sensor counts to degrees Celsius.
 *
 * The five Planck coefficients are **per camera unit**, written into every JPEG
 * the official FLIR app saves. Both upstream projects hardcode coefficients read
 * off one author's own camera, with a comment wondering whether they are hardware
 * dependent. They are: measured across three units, R1 came out 16515.2 / 18417.0 /
 * 18666.1 and O came out -4387 / -1656 / -1927. Borrowing someone else's numbers -
 * O especially - shifts every reading.
 *
 * To read them off a camera, save one shot with the official FLIR ONE app and pull
 * the FFF metadata out of the JPEG (`exiftool -Planck*`, or `tools/fff_parse.py`
 * in this repo, which needs no root). Two things to watch: the FFF record index is
 * big-endian while the numbers inside a record are little-endian, and the embedded
 * raw thermal PNG is byte-swapped relative to how an ordinary PNG reader will
 * decode it.
 */
data class Planck(
    val r1: Double,
    val b: Double,
    val f: Double,
    val o: Double,
    val r2: Double,
    /**
     * Emissivity of the target: how much of what the sensor sees the target actually
     * radiated, as opposed to reflected from its surroundings. This is the setting
     * that matters most in practice - the coefficients above are fixed by the
     * hardware, but a wrong emissivity is a wrong reading, and bare metal is off by
     * tens of degrees at the default.
     *
     * The official app's own presets are a decent guide: matte 0.95 (paint, brick,
     * wood, plastic, skin), semi-matte 0.80, semi-glossy 0.60, glossy 0.30. Polished
     * metal runs lower still, which is why it reads far colder than it is.
     */
    val emissivity: Double = 0.95,
    /** Apparent temperature of whatever the target is reflecting, in Kelvin. */
    val reflectedTemperature: Double = 295.15,
    /**
     * The protective window in front of the lens: it passes this fraction of what
     * the scene radiates and adds radiation of its own at [irWindowTemperature].
     *
     * Left out of the equation until 2026-10-04, and that was the whole of the
     * "compressed scale": melting ice read 5.7 C and boiling water 83.7 C, both
     * pulled toward the room. The official app showed -0.6 and 99.2 on the same
     * cups, and the full model below reproduces its figures from the raw image in
     * its own JPEGs to within 0.2 C at the app's own spot (-18.08 / -0.72 / 99.38
     * against -18.0 / -0.6 / 99.2, one of them at emissivity 0.60) - PlanckTest
     * holds it there. Both values are in every FLIR ONE JPEG (CameraInfo 0x30 and
     * 0x34).
     */
    val irWindowTransmission: Double = 0.80,
    val irWindowTemperature: Double = 298.15,
    /** Air between the camera and the target, in Kelvin; the JPEG's default. */
    val atmosphericTemperature: Double = 293.15,
    /**
     * Transmission of each half of the path through that air. FLIR's own model, at
     * the defaults its app writes - 1 m, 50 % humidity, 20 C - gives 0.9957; the app
     * has no distance setting, so the default is what it actually uses too.
     */
    val atmosphericTransmission: Double = 0.9957,
    /**
     * The user's correction from the calibration screen, applied to the result in
     * both directions so that every reading, the scale and a fixed window agree.
     */
    val correction: Correction = Correction.NONE,
    /**
     * What the air between camera and target is assumed to be: how far, how humid. They
     * only matter through [atmosphericTransmission] and [atmosphericTemperature], which
     * [withConditions] works out from them; kept here so a snapshot, a card and a JPEG
     * can say what they were read with.
     */
    val objectDistance: Double = 1.0,
    val relativeHumidity: Double = 0.5,
    val air: AirCoefficients = AirCoefficients.FLIR,
) {

    /**
     * The same camera and settings under other conditions: [distanceM] metres of air at
     * [humidity] (0..1) and [airC], and the protective window at [windowC]. Transmission
     * comes from [AirCoefficients.transmission]; 1 m, 50 %, 20 C gives the 0.9957 this
     * class has always used.
     */
    fun withConditions(distanceM: Double, humidity: Double, airC: Double, windowC: Double): Planck = copy(
        objectDistance = distanceM,
        relativeHumidity = humidity,
        atmosphericTemperature = airC + 273.15,
        atmosphericTransmission = air.transmission(distanceM, humidity, airC),
        irWindowTemperature = windowC + 273.15,
    )


    /**
     * Counts arriving over USB are a quarter of the scale the coefficients are
     * calibrated against - upstream applies the same factor and calls it a "mystery
     * correction factor". It is not a mystery once both scales are in view: running
     * the equation over the raw thermal image embedded in a JPEG from this same
     * camera gives sane room temperatures at x1 (29-43 C) and nonsense at x4
     * (246-266 C), while the live USB stream of a comparable scene reads 3729-4214
     * against that JPEG's 15476-17036. Four times, measured from both ends.
     */
    private val usbScale = 4

    /** Radiance of a black body at [kelvin], in raw counts. */
    private fun blackBodyRaw(kelvin: Double): Double = r1 / (r2 * (exp(b / kelvin) - f)) - o

    /**
     * FLIR's model of what reaches the sensor, as in exiftool's and Thermimage's
     * raw2temp: the target, attenuated by its emissivity, the air, the window and
     * the air again, plus what the reflection, the air and the window add on the
     * way. It is linear in the target's radiance, so it comes down to one gain and
     * one sum of stray terms, worked out once per set of parameters.
     */
    private val pathGain: Double =
        emissivity * atmosphericTransmission * irWindowTransmission * atmosphericTransmission

    private val strayRaw: Double = run {
        val e = emissivity
        val t = atmosphericTransmission
        val w = irWindowTransmission
        val air = blackBodyRaw(atmosphericTemperature)
        (1 - e) / e * blackBodyRaw(reflectedTemperature) +
            (1 - t) / (e * t) * air +
            (1 - w) / (e * t * w) * blackBodyRaw(irWindowTemperature) +
            (1 - t) / (e * t * w * t) * air
    }

    fun rawToCelsius(raw: Int): Double = countsToCelsius(raw.toDouble() * usbScale)

    /**
     * The same conversion for counts already on the coefficients' own scale - the
     * scale of the raw thermal image inside a FLIR JPEG. Kept separate so the tests
     * can feed it pixels from the official app's JPEGs and compare against the
     * reading that app showed for them.
     */
    internal fun countsToCelsius(counts: Double): Double {
        val objectRaw = counts / pathGain - strayRaw
        val ratio = r1 / (r2 * (objectRaw + o)) + f
        if (ratio <= 0) return Double.NaN
        return correction.apply(b / ln(ratio) - 273.15)
    }

    /**
     * The inverse of [rawToCelsius]: which count a surface at [celsius] reads as.
     *
     * Needed because a fixed contrast window is set in degrees but applied to counts,
     * and the mapping between the two is not fixed - it moves with [emissivity]. So
     * the window has to be re-derived every time that slider does, or a window set at
     * one emissivity would quietly mean different temperatures at another.
     */
    fun celsiusToRaw(celsius: Double): Double {
        val kelvin = correction.invert(celsius) + 273.15
        if (kelvin <= 0) return Double.NaN
        val ratio = exp(b / kelvin)
        if (ratio <= f) return Double.NaN
        val objectRaw = r1 / (r2 * (ratio - f)) - o
        val scaled = (objectRaw + strayRaw) * pathGain
        return scaled / usbScale
    }

    companion object {
        /**
         * Bounds for the emissivity control. The upper end is the physical limit of a
         * black body; the lower end is where the correction starts amplifying sensor
         * noise faster than it removes error, since it divides by this number.
         */
        const val MIN_EMISSIVITY = 0.10
        const val MAX_EMISSIVITY = 1.00

        /**
         * The FLIR ONE (gen 3) unit this project was developed against, read out of
         * a JPEG its official app saved on 2026-09-10. Anyone building for a
         * different unit should replace these - see the class docs for how - rather
         * than trust them.
         */
        val DEVELOPMENT_UNIT = Planck(
            r1 = 16515.199219,
            b = 1435.0,
            f = 1.0,
            o = -4387.0,
            r2 = 0.0125,
        )

        /**
         * The unit this fork is used with: a FLIR ONE (gen 3) whose official app saved a
         * JPEG on 2026-11-26. Constants as that file's CameraInfo holds them (floats):
         * R1 17652.65, B 1435, F 1, O -2658, R2 0.0125 - against [DEVELOPMENT_UNIT]'s R1
         * 16515.2 and O -4387, which is what upstream's author measured on his own camera.
         * The app's centre spot on that photo read 15.4 C at emissivity 0.95; these constants
         * give 15.35 C from the same raw pixels (OfficialAppCenterTest, docs/plus/
         * calibration-check.md). Importing a JPEG in Settings > Calibration still replaces them.
         */
        val THIS_UNIT = DEVELOPMENT_UNIT.copy(r1 = 17652.650391, o = -2658.0)
    }
}
