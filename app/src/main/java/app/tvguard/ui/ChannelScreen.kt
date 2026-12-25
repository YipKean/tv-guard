package app.tvguard.ui

import app.tvguard.R
import app.tvguard.TvGuardApp
import app.tvguard.coordinator.AlertCoordinator

/** What differs between the alert screens of the two services. Everything but [alertsOf] is a resource ID. */
enum class ChannelScreen(
    val alertsOf: (TvGuardApp) -> AlertCoordinator,
    val title: Int,
    val serviceName: Int,
    val removed: Int,
    val refused: Int,
    val type: Int,
    val typeTitle: Int,
    val typeMessage: Int,
    val typeWrong: Int,
    val typeLayout: Int,
    val typeFields: List<Int>,
) {
    DISCORD(
        alertsOf = TvGuardApp::discordAlerts,
        title = R.string.alert_setup_discord,
        serviceName = R.string.alerts_discord,
        removed = R.string.alerts_discord_removed,
        refused = R.string.alerts_discord_refused,
        type = R.string.alerts_discord_type,
        typeTitle = R.string.alerts_discord_type_title,
        typeMessage = R.string.alerts_discord_type_message,
        typeWrong = R.string.alerts_discord_type_wrong,
        typeLayout = R.layout.dialog_webhook,
        typeFields = listOf(R.id.webhook_field),
    ),
    TELEGRAM(
        alertsOf = TvGuardApp::telegramAlerts,
        title = R.string.alert_setup_telegram,
        serviceName = R.string.alerts_telegram,
        removed = R.string.alerts_telegram_removed,
        refused = R.string.alerts_telegram_refused,
        type = R.string.alerts_telegram_type,
        typeTitle = R.string.alerts_telegram_type_title,
        typeMessage = R.string.alerts_telegram_type_message,
        typeWrong = R.string.alerts_telegram_type_wrong,
        typeLayout = R.layout.dialog_telegram,
        typeFields = listOf(R.id.token_field, R.id.chat_field),
    ),
}
