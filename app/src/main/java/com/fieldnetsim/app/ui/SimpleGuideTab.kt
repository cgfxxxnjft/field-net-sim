package com.fieldnetsim.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fieldnetsim.app.ui.theme.AccentAmber
import com.fieldnetsim.app.ui.theme.AccentBlue
import com.fieldnetsim.app.ui.theme.AccentGreen
import com.fieldnetsim.app.ui.theme.AccentPurple
import com.fieldnetsim.app.ui.theme.AccentRed
import com.fieldnetsim.app.ui.theme.CardDark
import com.fieldnetsim.app.ui.theme.TextMuted
import com.fieldnetsim.app.ui.theme.TextPrimary

@Composable
fun SimpleGuideTab() {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Simple Field Guide",
                color = TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Plain-English cheat sheet — no tech jargon.",
                color = TextMuted,
                fontSize = 13.sp
            )
        }

        item {
            GuideCard(
                title = "Quick 3-Step Start",
                accent = AccentGreen,
                body = "1. Tap START ENGINE on the Control tab (Android asks for a local VPN key — nothing leaves your phone).\n" +
                    "2. Pick a test preset (like Weak Rural Tower or Silent Blackout 1.5s) and turn on the Floating Button.\n" +
                    "3. Open your field app or live stream, and tap the floating button anytime to test bad signal. Tap again (or wait for the timer) to snap right back to normal!"
            )
        }

        item {
            GuideCard(
                title = "Lock Position (Instant Touch Speed)",
                accent = AccentBlue,
                body = "Drag the floating button right where you want it, then tap the small ▾ arrow on the button and pick \"Lock Position\".\n\n" +
                    "While locked, it won't slide around AND it fires the exact millisecond your skin touches the screen. Want to move it later? Just tap ▾ → Unlock Position."
            )
        }

        item {
            GuideCard(
                title = "Click-Through Combo Mode (1 Tap = Both Buttons!)",
                accent = AccentPurple,
                body = "Want to tap Submit / Upload inside another app AND trigger a bad-network test at the same time?\n\n" +
                    "1. Turn on Click-Through Combo Mode in the Overlay tab (and enable FieldNet Sim once in Accessibility).\n" +
                    "2. Lower Button Visibility to 35% so you can see through it, drag it directly over the Submit/Upload button, and Lock Position.\n" +
                    "3. Now 1 single tap clicks the Submit/Upload button behind it FIRST, and immediately kicks in your network test!"
            )
        }

        item {
            GuideCard(
                title = "Silent Blackout vs. Turning Off Wi-Fi",
                accent = AccentRed,
                body = "Turning off Wi-Fi tells your phone immediately: \"Internet is gone!\" — so apps crash/disconnect right away and take forever to reconnect.\n\n" +
                    "Silent Blackout keeps your Wi-Fi / 5G bars 100% CONNECTED, but quietly holds back data like walking into an elevator or concrete basement. When your millisecond timer finishes (e.g. 1,500 ms), data flows right back through without waiting for Wi-Fi to reconnect!"
            )
        }

        item {
            GuideCard(
                title = "Auto-Recovery Timer (Milliseconds)",
                accent = AccentAmber,
                body = "1,000 ms = 1 full second. Setting a 1,500 ms timer means the bad-signal test turns itself OFF automatically after 1.5 seconds — so you never accidentally stay stuck offline or drop a full call/stream."
            )
        }

        item {
            GuideCard(
                title = "Latency vs. Jitter (Two Different Things!)",
                accent = AccentPurple,
                body = "• Latency (Steady Delay): Like a longer highway. Every piece of data takes e.g. 250 ms longer to arrive, steady and predictable.\n\n" +
                    "• Jitter (Wobble / Shake): Like stop-and-go traffic. One packet arrives fast, the next arrives way late. Jitter is what makes live video stutter, freeze, and sound robotic!"
            )
        }

        item {
            GuideCard(
                title = "Packet Loss & Bandwidth Cap",
                accent = AccentBlue,
                body = "• Packet Loss: Drops a percentage of data envelopes in mid-air (like steel/concrete walls inside a building).\n\n" +
                    "• Bandwidth Cap: Squeezes your internet water pipe down to a thin straw (like 250 Kbps upload) to simulate 1 bar on a weak rural cell tower."
            )
        }

        item {
            GuideCard(
                title = "1-Tap In-App Updates",
                accent = AccentGreen,
                body = "No need to open Chrome or hunt through Downloads. Scroll to the bottom of the Control tab and tap \"Check for Updates\" → \"Download & Install\" anytime a new version is ready."
            )
        }

        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun GuideCard(title: String, accent: Color, body: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = CardDark),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                color = accent,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = body,
                color = TextPrimary.copy(alpha = 0.92f),
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        }
    }
}
