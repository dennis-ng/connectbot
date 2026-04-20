/*
 * ConnectBot: simple, powerful, open-source SSH client for Android
 * Copyright 2025 Kenny Root
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.connectbot.service

/**
 * Direction of a mouse wheel gesture forwarded to the remote application.
 *
 * Maps 1:1 to [MouseButton.WHEEL_UP] and [MouseButton.WHEEL_DOWN] at the
 * encoder boundary; kept as a public UI-facing enum so callers do not need
 * to import [MouseButton] internals. Consumed by
 * [TerminalBridge.sendMouseWheel] (Phase 4 Plan 04-03).
 */
enum class WheelDirection {
    /** Scroll wheel rotated up (content scrolls up, earlier lines revealed). */
    UP,

    /** Scroll wheel rotated down (content scrolls down, later lines revealed). */
    DOWN
}
