package com.example.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.Alignment
import androidx.glance.Button
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.defaultWeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.MainActivity

data class NetraWidgetSnapshot(
    val phase: String = "DISCONNECTED",
    val serverName: String = "",
    val countryName: String = "",
    val languageCode: String = "en"
)

object NetraWidgetState {
    private const val PREFS_NAME = "netra_home_widget"
    private const val KEY_PHASE = "phase"
    private const val KEY_SERVER = "server"
    private const val KEY_COUNTRY = "country"
    private const val KEY_LANGUAGE = "language"

    fun save(context: Context, snapshot: NetraWidgetSnapshot) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PHASE, snapshot.phase)
            .putString(KEY_SERVER, snapshot.serverName)
            .putString(KEY_COUNTRY, snapshot.countryName)
            .putString(KEY_LANGUAGE, snapshot.languageCode)
            .apply()
    }

    fun read(context: Context): NetraWidgetSnapshot {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return NetraWidgetSnapshot(
            phase = prefs.getString(KEY_PHASE, "DISCONNECTED") ?: "DISCONNECTED",
            serverName = prefs.getString(KEY_SERVER, "").orEmpty(),
            countryName = prefs.getString(KEY_COUNTRY, "").orEmpty(),
            languageCode = prefs.getString(KEY_LANGUAGE, "en") ?: "en"
        )
    }
}

/**
 * Adaptive home-screen VPN control. All user actions are routed to MainActivity,
 * preserving Android's VPN authorization flow and the app's single connection state machine.
 */
@OptIn(ExperimentalGlanceApi::class)
class NetraWidget : GlanceAppWidget() {
    companion object {
        const val ACTION_TOGGLE = "com.aistudio.yaldavpn.kqzmpw.widget.TOGGLE"
        private val COMPACT = DpSize(180.dp, 72.dp)
        private val WIDE = DpSize(250.dp, 96.dp)
        private val LARGE = DpSize(250.dp, 160.dp)
    }

    override val sizeMode = SizeMode.Responsive(setOf(COMPACT, WIDE, LARGE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = NetraWidgetState.read(context)
        provideContent {
            NetraWidgetContent(snapshot)
        }
    }
}

@Composable
@OptIn(ExperimentalGlanceApi::class)
private fun NetraWidgetContent(snapshot: NetraWidgetSnapshot) {
    val isPersian = snapshot.languageCode.equals("fa", ignoreCase = true)
    val phase = snapshot.phase
    val connected = phase == "CONNECTED"
    val disconnecting = phase == "DISCONNECTING"
    val connecting = phase == "CONNECTING" || phase == "RECOVERING"

    val statusLabel = when (phase) {
        "CONNECTED" -> if (isPersian) "محافظت فعال" else "Protected"
        "CONNECTING" -> if (isPersian) "در حال اتصال" else "Connecting"
        "RECOVERING" -> if (isPersian) "بازیابی اتصال" else "Reconnecting"
        "DISCONNECTING" -> if (isPersian) "در حال قطع" else "Disconnecting"
        "ERROR" -> if (isPersian) "نیازمند بررسی" else "Needs attention"
        else -> if (isPersian) "اتصال برقرار نیست" else "Disconnected"
    }
    val buttonLabel = when {
        connected -> if (isPersian) "قطع" else "Disconnect"
        connecting -> if (isPersian) "لغو" else "Cancel"
        disconnecting -> if (isPersian) "در حال قطع" else "Stopping"
        else -> if (isPersian) "اتصال" else "Connect"
    }

    val size = LocalSize.current
    val showServer = size.width >= 235.dp && size.height >= 88.dp
    val serverLabel = when {
        snapshot.serverName.isBlank() -> if (isPersian) "انتخاب سرور از داخل نترا" else "Choose a server in NETRA"
        snapshot.countryName.isNotBlank() -> "${snapshot.serverName}  ·  ${snapshot.countryName}"
        else -> snapshot.serverName
    }

    val statusColor = when {
        connected -> Color(0xFF55D6A5)
        phase == "ERROR" -> Color(0xFFFF7B7B)
        connecting -> Color(0xFFFFC56E)
        else -> Color(0xFF9AA8BA)
    }
    val context = LocalContext.current
    val toggleIntent = Intent(context, MainActivity::class.java).apply {
        action = NetraWidget.ACTION_TOGGLE
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(Color(0xFF101827)))
            .cornerRadius(22.dp)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.Start
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = "NETRA",
                    style = TextStyle(
                        color = ColorProvider(Color(0xFFF5F8FC)),
                        fontSize = 14.sp
                    ),
                    maxLines = 1
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "●",
                        style = TextStyle(color = ColorProvider(statusColor), fontSize = 11.sp),
                        maxLines = 1
                    )
                    Text(
                        text = statusLabel,
                        modifier = GlanceModifier.padding(start = 5.dp),
                        style = TextStyle(
                            color = ColorProvider(Color(0xFFD7E0EC)),
                            fontSize = 12.sp
                        ),
                        maxLines = 1
                    )
                }
            }

            Button(
                text = buttonLabel,
                onClick = actionStartActivity(toggleIntent),
                enabled = !disconnecting,
                style = TextStyle(fontSize = 12.sp),
                modifier = GlanceModifier.padding(start = 8.dp)
            )
        }

        if (showServer) {
            Spacer(modifier = GlanceModifier.height(7.dp))
            Text(
                text = serverLabel,
                style = TextStyle(
                    color = ColorProvider(Color(0xFF9EADC0)),
                    fontSize = 11.sp
                ),
                maxLines = 1
            )
        }
    }
}

class NetraWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NetraWidget()
}
