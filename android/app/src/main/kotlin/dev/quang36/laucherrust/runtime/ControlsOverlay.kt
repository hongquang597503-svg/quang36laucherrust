package dev.quang36.laucherrust.runtime

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.quang36.laucherrust.ui.theme.EmeraldPrimary
import dev.quang36.laucherrust.ui.theme.TextPrimary

@Composable
fun ControlsOverlay(
    onKeyEvent: (String) -> Unit,
    onExitGame: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize().padding(14.dp)) {
        // Top Utility Row
        Row(
            modifier = Modifier.align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PadChip("INV (E)") { onKeyEvent("KEY_E") }
            PadChip("CHAT (T)") { onKeyEvent("KEY_T") }
            PadChip("DEBUG (F3)") { onKeyEvent("KEY_F3") }
            PadChip("ESC") { onExitGame() }
        }

        // Left D-Pad Cluster
        Column(
            modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PadButton("W") { onKeyEvent("KEY_W") }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PadButton("A") { onKeyEvent("KEY_A") }
                PadButton("S") { onKeyEvent("KEY_S") }
                PadButton("D") { onKeyEvent("KEY_D") }
            }
        }

        // Right Action Cluster
        Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PadButton("ATK") { onKeyEvent("MOUSE_LEFT") }
                PadButton("USE") { onKeyEvent("MOUSE_RIGHT") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PadButton("SHIFT") { onKeyEvent("KEY_LSHIFT") }
                PadButton("JUMP", highlight = true) { onKeyEvent("KEY_SPACE") }
            }
        }
    }
}

@Composable
private fun PadButton(label: String, highlight: Boolean = false, onClick: () -> Unit) {
    val bg = if (highlight) EmeraldPrimary.copy(alpha = 0.30f) else Color.Black.copy(alpha = 0.48f)
    val border = if (highlight) EmeraldPrimary else Color.White.copy(alpha = 0.28f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .clickable { onClick() }
    ) {
        Text(label, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PadChip(label: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(label, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}
