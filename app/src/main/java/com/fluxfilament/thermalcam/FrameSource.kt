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
 * Where thermal frames come from, as far as the screen is concerned: the USB camera,
 * or - in a debug build only - a recording played back so the whole interface can be
 * driven on an emulator, which has no camera to attach.
 */
interface FrameSource {
    /** The newest frame, kept so a snapshot can be taken off the UI thread later. */
    val lastFrame: ThermalFrame?
    fun isRunning(): Boolean
    fun stop()
}
