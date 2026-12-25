/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.net

import app.msime.android.credentials.CredentialEditor
import app.msime.android.credentials.CredentialStatus
import app.msime.android.credentials.Revealed
import app.msime.android.credentials.TransportSecrets

class Attachment(val headers: List<Pair<String, String>> = emptyList(), val body: NetBody? = null) {
    override fun toString() = "Attachment"
}

class SecretUse(val ids: List<String>, val attach: (List<String?>) -> Attachment?) {
    override fun toString() = "SecretUse($ids)"
}

fun CredentialEditor.save(id: String, value: String, address: String): Boolean {
    if (value.isBlank()) {
        clear(id)
        return status(id) == CredentialStatus.Empty
    }
    val origin = originOf(address) ?: return false
    return bind(id, value, origin)
}

fun CredentialEditor.confirm(id: String, address: String): Boolean {
    val origin = originOf(address) ?: return false
    return rebind(id, origin)
}

fun CredentialStatus.Filled.belongsTo(address: String): Boolean = boundTo(originOf(address))

fun CredentialStatus.Filled.boundHost(): String? = origin?.let(::hostOf)

fun hostOf(address: String): String? = Endpoint.userSupplied(address)?.shownHost

internal sealed interface Clearance {
    class Send(val attachment: Attachment) : Clearance

    class Withhold(val kind: FailureKind) : Clearance
}

internal fun TransportSecrets?.clear(request: NetRequest): Clearance {
    val secrets = request.secrets ?: return Clearance.Send(Attachment())
    if (this == null) return Clearance.Withhold(FailureKind.CREDENTIAL_MISSING)
    val origin = request.endpoint.origin
    val values = secrets.ids.map { id ->
        when (val revealed = revealForTransport(id, origin)) {
            is Revealed.Value -> revealed.value
            Revealed.Absent -> null
            Revealed.OtherOrigin -> return Clearance.Withhold(FailureKind.CREDENTIAL_ORIGIN)
        }
    }
    val attachment = secrets.attach(values) ?: return Clearance.Withhold(FailureKind.CREDENTIAL_MISSING)
    return Clearance.Send(attachment)
}

private fun originOf(address: String): String? = Endpoint.userSupplied(address)?.origin
