/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import app.msime.android.R
import app.msime.android.keyboard.TopStripFrame
import app.msime.android.privacy.DeviceLock
import app.msime.android.privacy.PrivacyGate
import app.msime.android.theme.ThemeManager
import java.security.MessageDigest

private const val OFFER_MILLIS = 60_000L
private const val SHOWN_CHARACTERS = 200

class ClipOffer(
    context: Context,
    private val privacy: PrivacyGate,
    private val lock: DeviceLock,
    private val enabled: () -> Boolean,
    private val paste: (String) -> Unit
) : KeyboardFeature {
    private class Offer(val text: String, val until: Long)

    private class Views(root: View) {
        val strip: TopStripFrame = root.findViewById(R.id.top_strip)
        val row: View = root.findViewById(R.id.clip_offer)
        val text: TextView = root.findViewById(R.id.clip_offer_text)
        val close: ImageButton = root.findViewById(R.id.clip_offer_close)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val clipboard = context.getSystemService(ClipboardManager::class.java)
    private val listener = ClipboardManager.OnPrimaryClipChangedListener { copied() }
    private val expiry = Runnable { render() }
    private var offer: Offer? = null
    private var spent: ByteArray? = null
    private var views: Views? = null
    private val stopWatching = lock.whenLocking(::withdraw)

    init {
        clipboard?.addPrimaryClipChangedListener(listener)
    }

    override fun attached(root: View) {
        val attached = Views(root)
        views = attached
        attached.text.setOnClickListener { use() }
        attached.close.setOnClickListener { spend() }
        render()
    }

    override fun viewUpdated() = render()

    override fun softKey() = withdraw()

    override fun key(event: KeyEvent): Boolean {
        withdraw()
        return false
    }

    override fun destroyed() {
        clipboard?.removePrimaryClipChangedListener(listener)
        handler.removeCallbacks(expiry)
        stopWatching()
    }

    private fun copied() {
        handler.removeCallbacks(expiry)
        offer = readable()?.takeUnless { digest(it).contentEquals(spent) }
            ?.let { Offer(it, SystemClock.elapsedRealtime() + OFFER_MILLIS) }
        if (offer != null) handler.postDelayed(expiry, OFFER_MILLIS)
        render()
    }

    private fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())

    private fun readable(): String? {
        if (!enabled() || privacy.permit() == null || lock.locked) return null
        return try {
            val clip = clipboard?.primaryClip?.takeIf { it.itemCount > 0 } ?: return null
            if (clip.description?.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true) return null
            clip.getItemAt(0).text?.toString()?.takeIf { it.isNotBlank() }
        } catch (ignored: SecurityException) {
            null
        }
    }

    private fun use() {
        val text = offer?.text ?: return
        if (lock.locked) return withdraw()
        spend()
        paste(text)
    }

    private fun spend() {
        spent = offer?.let { digest(it.text) } ?: spent
        withdraw()
    }

    private fun withdraw() {
        if (offer == null) return
        offer = null
        handler.removeCallbacks(expiry)
        render()
    }

    private fun render() {
        if (offer?.let { SystemClock.elapsedRealtime() >= it.until || lock.locked || !enabled() } == true) offer = null
        val views = views ?: return
        val shown = offer?.takeIf { privacy.showsContent && !views.strip.composing }
        if (shown == null) {
            views.strip.cover(views.row, false)
            return
        }
        val palette = ThemeManager.keyboardPalette(views.row.context)
        views.text.text = shown.text.take(SHOWN_CHARACTERS).replace('\n', ' ')
        views.text.setTextColor(palette.candidateText)
        views.close.imageTintList = ColorStateList.valueOf(palette.icon)
        views.strip.cover(views.row, true)
    }
}
