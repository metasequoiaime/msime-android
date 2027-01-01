package app.msime.android.settings.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import app.msime.android.R
import app.msime.android.services.NetworkNotices
import app.msime.android.services.OnlineFeature
import app.msime.android.theme.Ui
import com.google.android.material.dialog.MaterialAlertDialogBuilder

fun OnlineFeature.title(): Int = when (this) {
    OnlineFeature.CLOUD -> R.string.consent_cloud
    OnlineFeature.AI -> R.string.consent_ai
    OnlineFeature.TRANSLATION -> R.string.consent_translation
    OnlineFeature.TYPED_TRANSLATION -> R.string.consent_typed_translation
    OnlineFeature.VOICE -> R.string.consent_voice
    OnlineFeature.SYNC -> R.string.consent_sync
    OnlineFeature.COMMUNITY -> R.string.consent_community
    OnlineFeature.UPDATE -> R.string.check_update
    OnlineFeature.DOWNLOAD -> R.string.download
}

private fun OnlineFeature.sends(): Int = when (this) {
    OnlineFeature.CLOUD -> R.string.consent_sends_cloud
    OnlineFeature.AI -> R.string.consent_sends_ai
    OnlineFeature.TRANSLATION -> R.string.consent_sends_translation
    OnlineFeature.TYPED_TRANSLATION -> R.string.consent_sends_typed_translation
    OnlineFeature.VOICE -> R.string.consent_sends_voice
    OnlineFeature.SYNC -> R.string.consent_sends_sync
    OnlineFeature.COMMUNITY -> R.string.consent_sends_community
    OnlineFeature.UPDATE -> R.string.check_update
    OnlineFeature.DOWNLOAD -> R.string.download
}

class ConsentPrompts(
    private val context: Context,
    val notices: NetworkNotices = NetworkNotices(context),
    private val decorate: (View) -> Unit = {}
) {
    private var redraw: () -> Unit = {}

    fun addRows(
        parent: ViewGroup,
        features: List<OnlineFeature> = OnlineFeature.values().toList(),
        granted: () -> Unit = {},
        gapBelow: Int = 0
    ) {
        val holder = LinearLayout(context)
        holder.orientation = LinearLayout.VERTICAL
        parent.addView(holder)
        redraw = {
            holder.removeAllViews()
            fill(holder, features.filter(notices::pending), gapBelow, granted)
            decorate(holder)
        }
        redraw()
    }

    fun refresh() = redraw()

    private fun fill(holder: LinearLayout, waiting: List<OnlineFeature>, gapBelow: Int, granted: () -> Unit) {
        if (waiting.isEmpty()) return
        val card = Ui.card(context)
        val rows = card.getChildAt(0) as LinearLayout
        for (feature in waiting) {
            val row = Ui.row(
                context,
                0,
                context.getString(feature.title()),
                context.getString(R.string.consent_needed),
                Ui.chevron(context)
            ) { ask(feature, accepted = granted) }
            row.tag = feature
            rows.addView(row)
        }
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.bottomMargin = gapBelow
        holder.addView(card, params)
    }

    fun ask(
        feature: OnlineFeature,
        body: String = "",
        accepted: () -> Unit = {},
        declined: () -> Unit = {},
        around: (() -> Unit) -> Unit = { it() }
    ) {
        val offer = notices.offer(feature)
        val hosts = offer.hosts.joinToString("\n")
        val route = offer.proxy?.let { "\n" + context.getString(R.string.consent_via_proxy, it) }.orEmpty()
        val sends = body.ifEmpty { context.getString(feature.sends()) }
        MaterialAlertDialogBuilder(context)
            .setTitle(feature.title())
            .setMessage(sends + "\n\n" + context.getString(R.string.consent_destinations, hosts) + route)
            .setPositiveButton(R.string.agree) { _, _ ->
                if (notices.accept(offer)) {
                    around {
                        refresh()
                        accepted()
                    }
                } else {
                    ask(feature, body, accepted, declined, around)
                }
            }
            .setNegativeButton(R.string.cancel) { dialog, _ -> dialog.cancel() }
            .setOnCancelListener { declined() }
            .show()
    }
}
