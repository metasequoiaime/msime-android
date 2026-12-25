/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import app.msime.android.net.NetFeature
import app.msime.android.net.NetGate
import app.msime.android.net.NetRefusal
import app.msime.android.settings.NetworkConsent

class NetworkGate(
    private val privacy: PrivacyGate,
    private val consent: NetworkConsent,
    private val destination: (NetFeature) -> String,
    private val enabled: (NetFeature) -> Boolean
) : NetGate {
    override fun refusal(feature: NetFeature, connectionTest: Boolean): NetRefusal? = when {
        connectionTest -> null
        !enabled(feature) || consent.needsNotice(feature.name, destination(feature)) -> NetRefusal.SWITCHED_OFF
        feature.followsInput && privacy.sensitive -> NetRefusal.SENSITIVE_INPUT
        else -> null
    }
}
