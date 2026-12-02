package dev.quang36.laucherrust.runtime

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.quang36.laucherrust.ui.theme.CyanAccent
import dev.quang36.laucherrust.ui.theme.EmeraldPrimary
import dev.quang36.laucherrust.ui.theme.SnapdragonAmber
import dev.quang36.laucherrust.ui.theme.TextPrimary

@Composable
fun ControlsOverlay(
    onKeyEvent: (String) -> Unit,
    onExitGame: () -> Unit
) {
    var hudVisible by remember { mutableStateOf(true) }
    var mouseMode by remember { mutableStateOf(false) }
    var sneakToggled by remember { mutableStateOf(false) }
    var sprintToggled by remember { mutableStateOf(false) }
    var activeHotbarSlot by remember { mutableStateOf(1) }

    Box(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        if (!hudVisible) {
            PadChip(
                label = "HIỆN NÚT",
                active = true,
                modifier = Modifier.align(Alignment.TopEnd)
            ) { hudVisible = true }
            return@Box
        }

        // Top Center Utility & Function Row
        Row(
            modifier = Modifier.align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PadChip("INV (E)") { onKeyEvent("KEY_E") }
            PadChip("CHAT (T)") { onKeyEvent("KEY_T") }
            PadChip("F3") { onKeyEvent("KEY_F3") }
            PadChip("F5") { onKeyEvent("KEY_F5") }
            PadChip("TAB") { onKeyEvent("KEY_TAB") }
            PadChip(
                label = if (mouseMode) "CHUỘT: BẬT" else "CHUỘT: TẮT",
                active = mouseMode
            ) {
                mouseMode = !mouseMode
                onKeyEvent(if (mouseMode) "MOUSE_MODE_ON" else "MOUSE_MODE_OFF")
            }
            PadChip("ẨN HUD") { hudVisible = false }
            PadChip("ESC") { onExitGame() }
        }

        // Left Cluster: Movement D-Pad + Sprint / Sneak / Drop
        Column(
            modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PadChip(
                    label = if (sprintToggled) "SPRINT: ON" else "SPRINT",
                    active = sprintToggled
                ) {
                    sprintToggled = !sprintToggled
                    onKeyEvent("KEY_LCTRL")
                }
                PadChip("DROP (Q)") { onKeyEvent("KEY_Q") }
            }
            PadButton("W") { onKeyEvent("KEY_W") }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PadButton("A") { onKeyEvent("KEY_A") }
                PadButton("S") { onKeyEvent("KEY_S") }
                PadButton("D") { onKeyEvent("KEY_D") }
            }
        }

        // Bottom Center Hotbar (1..9)
        Row(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            (1..9).forEach { slot ->
                val selected = activeHotbarSlot == slot
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) EmeraldPrimary.copy(alpha = 0.35f) else Color.Black.copy(alpha = 0.55f))
                        .border(1.dp, if (selected) EmeraldPrimary else Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                        .clickable {
                            activeHotbarSlot = slot
                            onKeyEvent("KEY_$slot")
                        }
                ) {
                    Text("$slot", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Right Cluster: Attack, Use, Swap Hand (F), Sneak Toggle, Jump
        Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PadButton("SWAP\n(F)") { onKeyEvent("KEY_F") }
                PadButton("ATK") { onKeyEvent("MOUSE_LEFT") }
                PadButton("USE") { onKeyEvent("MOUSE_RIGHT") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PadButton(
                    label = if (sneakToggled) "SNEAK\nON" else "SHIFT",
                    highlight = sneakToggled,
                    highlightColor = SnapdragonAmber
                ) {
                    sneakToggled = !sneakToggled
                    onKeyEvent("KEY_LSHIFT")
                }
                PadButton("JUMP", highlight = true, highlightColor = EmeraldPrimary) {
                    onKeyEvent("KEY_SPACE")
                }
            }
        }
    }
}

@Composable
private fun PadButton(
    label: String,
    highlight: Boolean = false,
    highlightColor: Color = EmeraldPrimary,
    onClick: () -> Unit
) {
    val bg = if (highlight) highlightColor.copy(alpha = 0.32f) else Color.Black.copy(alpha = 0.52f)
    val border = if (highlight) highlightColor else Color.White.copy(alpha = 0.30f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(54.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .clickable { onClick() }
    ) {
        Text(
            text = label,
            color = TextPrimary,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun PadChip(
    label: String,
    active: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg = if (active) CyanAccent.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.58f)
    val border = if (active) CyanAccent else Color.White.copy(alpha = 0.26f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 6.dp)
    ) {
        Text(label, color = TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}
