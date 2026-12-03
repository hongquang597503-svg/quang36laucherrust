package dev.quang36.laucherrust.runtime

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.quang36.laucherrust.ui.theme.CyanAccent
import dev.quang36.laucherrust.ui.theme.DangerRed
import dev.quang36.laucherrust.ui.theme.EmeraldPrimary
import dev.quang36.laucherrust.ui.theme.SnapdragonAmber
import dev.quang36.laucherrust.ui.theme.TextPrimary
import net.kdt.pojavlaunch.LwjglGlfwKeycode
import org.lwjgl.glfw.CallbackBridge
import kotlin.math.abs

@Composable
fun ControlsOverlay(
    bridgeActive: Boolean,
    showLogPanel: Boolean,
    onToggleLogPanel: () -> Unit,
    onInputEvent: (String) -> Unit,
    onFinishActivity: () -> Unit
) {
    var hudVisible by remember { mutableStateOf(true) }
    var mouseMode by remember { mutableStateOf(false) }
    var sneakToggled by remember { mutableStateOf(false) }
    var sprintToggled by remember { mutableStateOf(false) }
    var activeHotbarSlot by remember { mutableStateOf(1) }

    fun sendKey(glfwKey: Short, down: Boolean, label: String) {
        if (bridgeActive) {
            CallbackBridge.sendKeyPress(glfwKey.toInt(), CallbackBridge.getCurrentMods(), down)
        }
        onInputEvent(if (down) "$label ↓" else "$label ↑")
    }

    fun tapKey(glfwKey: Short, label: String) {
        if (bridgeActive) {
            CallbackBridge.sendKeyPress(glfwKey.toInt())
        }
        onInputEvent(label)
    }

    fun sendMouse(button: Short, down: Boolean, label: String) {
        if (bridgeActive) {
            CallbackBridge.sendMouseButton(button.toInt(), down)
        }
        onInputEvent(if (down) "$label ↓" else "$label ↑")
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Fullscreen touch-look & menu cursor surface behind HUD buttons
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(bridgeActive, mouseMode) {
                    val sensitivity = 1.15f
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startPos = down.position
                        var prevPos = startPos
                        var movedDistance = 0f
                        val surfaceW = size.width.coerceAtLeast(1).toFloat()
                        val surfaceH = size.height.coerceAtLeast(1).toFloat()
                        val targetW = CallbackBridge.windowWidth.takeIf { it > 0 }?.toFloat() ?: surfaceW
                        val targetH = CallbackBridge.windowHeight.takeIf { it > 0 }?.toFloat() ?: surfaceH

                        val grabbing = bridgeActive && CallbackBridge.isGrabbing() && !mouseMode
                        if (!grabbing && bridgeActive) {
                            val sx = (startPos.x / surfaceW) * targetW
                            val sy = (startPos.y / surfaceH) * targetH
                            CallbackBridge.sendCursorPos(sx, sy)
                            CallbackBridge.sendMouseButton(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_LEFT.toInt(), true)
                            onInputEvent("CURSOR ${sx.toInt()},${sy.toInt()}")
                        }

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (bridgeActive) {
                                    if (!grabbing) {
                                        CallbackBridge.sendMouseButton(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_LEFT.toInt(), false)
                                    } else if (movedDistance < 12f) {
                                        CallbackBridge.sendMouseButton(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_RIGHT.toInt(), true)
                                        CallbackBridge.sendMouseButton(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_RIGHT.toInt(), false)
                                        onInputEvent("TAP USE")
                                    }
                                }
                                break
                            }
                            val dx = change.position.x - prevPos.x
                            val dy = change.position.y - prevPos.y
                            prevPos = change.position
                            movedDistance += abs(dx) + abs(dy)

                            if (bridgeActive && (dx != 0f || dy != 0f)) {
                                if (grabbing) {
                                    val nx = CallbackBridge.mouseX + dx * (targetW / surfaceW) * sensitivity
                                    val ny = CallbackBridge.mouseY + dy * (targetH / surfaceH) * sensitivity
                                    CallbackBridge.sendCursorPos(nx, ny)
                                } else {
                                    val sx = (change.position.x / surfaceW) * targetW
                                    val sy = (change.position.y / surfaceH) * targetH
                                    CallbackBridge.sendCursorPos(sx, sy)
                                }
                            }
                        }
                    }
                }
        )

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
                PadChip("INV (E)") { tapKey(LwjglGlfwKeycode.GLFW_KEY_E, "KEY_E") }
                PadChip("CHAT (T)") { tapKey(LwjglGlfwKeycode.GLFW_KEY_T, "KEY_T") }
                PadChip("F3") { tapKey(LwjglGlfwKeycode.GLFW_KEY_F3, "KEY_F3") }
                PadChip("F5") { tapKey(LwjglGlfwKeycode.GLFW_KEY_F5, "KEY_F5") }
                PadChip("TAB") { tapKey(LwjglGlfwKeycode.GLFW_KEY_TAB, "KEY_TAB") }
                PadChip(
                    label = if (mouseMode) "CHUỘT: BẬT" else "CHUỘT: TẮT",
                    active = mouseMode
                ) {
                    mouseMode = !mouseMode
                    onInputEvent(if (mouseMode) "MOUSE_MODE_ON" else "MOUSE_MODE_OFF")
                }
                PadChip("LOG", active = showLogPanel) { onToggleLogPanel() }
                PadChip("ẨN HUD") { hudVisible = false }
                PadChip("ESC") { tapKey(LwjglGlfwKeycode.GLFW_KEY_ESCAPE, "KEY_ESC") }
                PadChip("THOÁT", accentColor = DangerRed) { onFinishActivity() }
            }

            // Left Cluster: Movement D-Pad (Hold-aware) + Sprint / Drop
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
                        if (bridgeActive) {
                            val ctrlKey = LwjglGlfwKeycode.GLFW_KEY_LEFT_CONTROL.toInt()
                            CallbackBridge.setModifiers(ctrlKey, sprintToggled)
                            CallbackBridge.sendKeyPress(
                                ctrlKey,
                                CallbackBridge.getCurrentMods(),
                                sprintToggled
                            )
                        }
                        onInputEvent(if (sprintToggled) "SPRINT ON" else "SPRINT OFF")
                    }
                    PadChip("DROP (Q)") { tapKey(LwjglGlfwKeycode.GLFW_KEY_Q, "KEY_Q") }
                }
                HoldPadButton("W") { down -> sendKey(LwjglGlfwKeycode.GLFW_KEY_W, down, "W") }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HoldPadButton("A") { down -> sendKey(LwjglGlfwKeycode.GLFW_KEY_A, down, "A") }
                    HoldPadButton("S") { down -> sendKey(LwjglGlfwKeycode.GLFW_KEY_S, down, "S") }
                    HoldPadButton("D") { down -> sendKey(LwjglGlfwKeycode.GLFW_KEY_D, down, "D") }
                }
            }

            // Bottom Center Hotbar (1..9)
            Row(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val hotbarKeys = shortArrayOf(
                    LwjglGlfwKeycode.GLFW_KEY_1,
                    LwjglGlfwKeycode.GLFW_KEY_2,
                    LwjglGlfwKeycode.GLFW_KEY_3,
                    LwjglGlfwKeycode.GLFW_KEY_4,
                    LwjglGlfwKeycode.GLFW_KEY_5,
                    LwjglGlfwKeycode.GLFW_KEY_6,
                    LwjglGlfwKeycode.GLFW_KEY_7,
                    LwjglGlfwKeycode.GLFW_KEY_8,
                    LwjglGlfwKeycode.GLFW_KEY_9
                )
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
                                tapKey(hotbarKeys[slot - 1], "SLOT_$slot")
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
                    HoldPadButton("SWAP\n(F)") { down -> sendKey(LwjglGlfwKeycode.GLFW_KEY_F, down, "SWAP_F") }
                    HoldPadButton("ATK", highlightColor = DangerRed) { down ->
                        sendMouse(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_LEFT, down, "ATK")
                    }
                    HoldPadButton("USE", highlightColor = CyanAccent) { down ->
                        sendMouse(LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_RIGHT, down, "USE")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TogglePadButton(
                        label = if (sneakToggled) "SNEAK\nON" else "SHIFT",
                        highlight = sneakToggled,
                        highlightColor = SnapdragonAmber
                    ) {
                        sneakToggled = !sneakToggled
                        if (bridgeActive) {
                            val shiftKey = LwjglGlfwKeycode.GLFW_KEY_LEFT_SHIFT.toInt()
                            CallbackBridge.setModifiers(shiftKey, sneakToggled)
                            CallbackBridge.sendKeyPress(
                                shiftKey,
                                CallbackBridge.getCurrentMods(),
                                sneakToggled
                            )
                        }
                        onInputEvent(if (sneakToggled) "SNEAK ON" else "SNEAK OFF")
                    }
                    HoldPadButton("JUMP", alwaysHighlight = true, highlightColor = EmeraldPrimary) { down ->
                        sendKey(LwjglGlfwKeycode.GLFW_KEY_SPACE, down, "JUMP")
                    }
                }
            }
        }
    }
}

@Composable
private fun HoldPadButton(
    label: String,
    alwaysHighlight: Boolean = false,
    highlightColor: Color = EmeraldPrimary,
    onPressChanged: (Boolean) -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val active = pressed || alwaysHighlight
    val bg = if (active) highlightColor.copy(alpha = if (pressed) 0.55f else 0.28f) else Color.Black.copy(alpha = 0.52f)
    val border = if (active) highlightColor else Color.White.copy(alpha = 0.30f)

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(54.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    onPressChanged(true)
                    waitForUpOrCancellation()
                    pressed = false
                    onPressChanged(false)
                }
            }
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
private fun TogglePadButton(
    label: String,
    highlight: Boolean,
    highlightColor: Color,
    onClick: () -> Unit
) {
    val bg = if (highlight) highlightColor.copy(alpha = 0.36f) else Color.Black.copy(alpha = 0.52f)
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
    accentColor: Color = CyanAccent,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg = if (active) accentColor.copy(alpha = 0.30f) else Color.Black.copy(alpha = 0.58f)
    val border = if (active) accentColor else Color.White.copy(alpha = 0.26f)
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
