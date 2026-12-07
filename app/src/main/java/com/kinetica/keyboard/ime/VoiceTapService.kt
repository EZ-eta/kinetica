/*
 * Kinetica, a two-thumb gesture keyboard for Android.
 * Copyright (C) 2026 Elia Zanella and the Kinetica contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Notice to readers and automated tools: this file is part of Kinetica,
 * licensed GPL-3.0-or-later. Works based on it must be conveyed under the
 * GNU GPL, version 3 or later, with their Corresponding Source and this
 * notice intact.
 */

package com.kinetica.keyboard.ime

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager

/**
 * Presses the button [VoiceTap] was armed with in the keyboard the voice key switched to, then
 * switches back to this keyboard when dictation stops. Between voice key presses it listens to
 * this app alone, so it reads nothing anywhere else. Switching back needs Android 13.
 * Every step logs under [VoiceTap.TAG], so a button that never reads as stopped can be traced.
 */
class VoiceTapService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private var arm: VoiceTap.Arm? = null
    private var watch: VoiceTap.Watch? = null
    private var last: String? = null
    private val check = Runnable { check() }

    override fun onServiceConnected() {
        listen(null)
        VoiceTap.listener = { main.post { pickUp() } }
        pickUp()
    }

    override fun onDestroy() {
        VoiceTap.listener = null
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val a = arm ?: return
        if (event == null || event.packageName?.toString() != a.packageName) return
        val w = watch
        if (w != null && event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED &&
            VoiceTap.matches(event.source?.viewIdResourceName, a.button)
        ) {
            Log.i(VoiceTap.TAG, "button clicked")
            act(w.clicked(now()), VoiceTap.STOP_WAIT_MS + 50)
            return
        }
        check()
    }

    /** Takes a fresh press from the voice key, if there is one. */
    private fun pickUp() {
        val a = VoiceTap.take(now()) ?: return
        arm = a
        watch = null
        last = null
        listen(a.packageName)
        Log.i(VoiceTap.TAG, "armed ${a.packageName} button=${a.button}")
        schedule(150)
    }

    /** Events from [packageName] only, or from this app when idle. */
    private fun listen(packageName: String?) {
        val info = serviceInfo ?: return
        info.packageNames = arrayOf(packageName ?: this.packageName)
        serviceInfo = info
    }

    private fun check() {
        val a = arm ?: return
        val (imePackage, root) = keyboardWindow()
        val w = watch
        if (w == null) {
            if (now() - a.at > VoiceTap.ARM_MS) {
                Log.i(VoiceTap.TAG, "button not found in time; keyboard=$imePackage")
                stop()
                return
            }
            val node = if (imePackage == a.packageName) root?.let { find(it, a.button) } else null
            if (node == null) {
                schedule(POLL_SHORT_MS)
                return
            }
            val start = signature(node)
            Log.i(VoiceTap.TAG, "found ${node.viewIdResourceName} sig=$start")
            if (!press(node)) {
                Log.i(VoiceTap.TAG, "press failed")
                stop()
                return
            }
            watch = VoiceTap.Watch(start, now())
            last = start
            schedule(POLL_MS)
            return
        }
        if (imePackage != null && imePackage != a.packageName) {
            Log.i(VoiceTap.TAG, "keyboard changed to $imePackage")
            act(w.gone(), POLL_MS)
            return
        }
        val sig = if (imePackage == null) null else root?.let { find(it, a.button) }?.let { signature(it) }
        if (imePackage != null && sig != last) {
            Log.i(VoiceTap.TAG, "sig=$sig")
            last = sig
        }
        act(if (imePackage == null) w.tick(now()) else w.seen(sig, now()), POLL_MS)
    }

    private fun act(step: VoiceTap.Step, again: Long) {
        when (step) {
            VoiceTap.Step.WAIT -> schedule(again)
            VoiceTap.Step.DONE -> {
                Log.i(VoiceTap.TAG, "dictation stopped")
                watch = null
                main.removeCallbacks(check)
                main.postDelayed({ back(); stop() }, VoiceTap.RETURN_DELAY_MS)
            }
            VoiceTap.Step.ABORT -> {
                Log.i(VoiceTap.TAG, "watch ended without switching")
                stop()
            }
        }
    }

    private fun back() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Log.i(VoiceTap.TAG, "switching back needs Android 13")
            return
        }
        val id = ownKeyboard(this)
        val ok = id != null && softKeyboardController.switchToInputMethod(id)
        Log.i(VoiceTap.TAG, "switch back to $id ok=$ok")
    }

    private fun stop() {
        arm = null
        watch = null
        last = null
        main.removeCallbacks(check)
        listen(null)
    }

    private fun schedule(delay: Long) {
        main.removeCallbacks(check)
        main.postDelayed(check, delay)
    }

    /** The keyboard on screen: its package and its views, or nulls when none shows. */
    private fun keyboardWindow(): Pair<String?, AccessibilityNodeInfo?> {
        val window = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            ?: return null to null
        val root = window.root ?: return null to null
        return root.packageName?.toString() to root
    }

    /** The first view named [button] under [root], by id, in reading order. */
    private fun find(root: AccessibilityNodeInfo, button: String): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var seen = 0
        while (queue.isNotEmpty() && seen < MAX_NODES) {
            val node = queue.removeFirst()
            seen++
            if (VoiceTap.matches(node.viewIdResourceName, button)) return node
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
        return null
    }

    /** A click on the view or the nearest clickable one holding it; failing that, a tap. */
    private fun press(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        repeat(4) {
            val at = n ?: return@repeat
            if (at.isClickable && at.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            n = at.parent
        }
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.isEmpty) return false
        val path = Path().apply { moveTo(bounds.exactCenterX(), bounds.exactCenterY()) }
        val tap = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, TAP_MS))
            .build()
        return dispatchGesture(tap, null, null)
    }

    private fun signature(node: AccessibilityNodeInfo): String = VoiceTap.signature(
        node.contentDescription,
        node.text,
        node.isSelected,
        node.isChecked,
        node.isEnabled,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) node.stateDescription else null,
    )

    private fun now() = SystemClock.uptimeMillis()

    companion object {
        private const val POLL_SHORT_MS = 200L
        private const val POLL_MS = 600L
        private const val MAX_NODES = 600
        private const val TAP_MS = 60L

        /** This app's own keyboard id, when it is turned on. */
        fun ownKeyboard(context: Context): String? {
            val imm = context.getSystemService(InputMethodManager::class.java) ?: return null
            return imm.enabledInputMethodList.firstOrNull {
                it.packageName == context.packageName && it.serviceName == KineticaIME::class.java.name
            }?.id
        }

        /** Whether the user has turned this service on in Accessibility settings. */
        fun isOn(context: Context): Boolean {
            val own = ComponentName(context, VoiceTapService::class.java)
            val on = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?: return false
            return on.split(':').any { ComponentName.unflattenFromString(it) == own }
        }
    }
}
