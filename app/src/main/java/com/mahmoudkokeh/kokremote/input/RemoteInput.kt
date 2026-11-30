package com.mahmoudkokeh.kokremote.input

import com.mahmoudkokeh.kokremote.hid.HidLabController
import com.mahmoudkokeh.kokremote.hid.HidLabState
import com.mahmoudkokeh.kokremote.hid.HostCategory
import com.mahmoudkokeh.kokremote.hid.KeyboardInput
import com.mahmoudkokeh.kokremote.hid.KeyboardStroke
import com.mahmoudkokeh.kokremote.hid.LinkState
import com.mahmoudkokeh.kokremote.hid.MouseButtonMask

internal data class RemoteControlState(
    val connection: LinkState = LinkState.IDLE,
    val name: String? = null,
    val session: Long = 0,
    val mouse: Boolean = false,
    val keyboard: Boolean = false,
    val wifi: Boolean = false,
    val category: HostCategory = HostCategory.Laptop,
    val pairing: Boolean = false,
)

internal fun HidLabState.remoteControl(): RemoteControlState {
    val active = savedHosts.firstOrNull { it.address == connectedAddress }
    return RemoteControlState(
        connection = when {
            pairingAddress != null -> LinkState.CONNECTING
            connection == LinkState.CONNECTED && (!registered || foreground && mouseSession == 0L) -> LinkState.DISCONNECTED
            else -> connection
        },
        name = active?.alias?.ifBlank { active.name } ?: connectedName,
        session = mouseSession,
        mouse = inputReady && mouseSession != 0L,
        keyboard = inputReady && mouseSession != 0L,
        category = active?.category ?: HostCategory.Laptop,
        pairing = pairingAddress != null,
    )
}

internal interface RemoteInput {
    val unicodeText: Boolean get() = false
    val directDoubleClick: Boolean get() = false
    fun isReady(session: Long): Boolean
    fun computerMotion(session: Long, dx: Float, dy: Float, wheel: Float, pan: Float)
    fun computerButtons(session: Long, mask: Int, discardMotion: Boolean = false)
    fun computerClick(session: Long, button: MouseButtonMask)
    fun computerDoubleClick(session: Long, button: MouseButtonMask) = Unit
    fun beginComputerMotion(session: Long)
    fun cancelComputerMouse(session: Long)
    fun startAirMouseMotion(session: Long): Any?
    fun queueAirMouseMotion(stream: Any, dx: Float, dy: Float): Boolean
    fun resetAirMouseMotion(stream: Any)
    fun stopAirMouseMotion(stream: Any)
    fun openKeyboardInput(connection: Long): KeyboardInput?
    fun supportsKey(key: com.mahmoudkokeh.kokremote.hid.HidKeyCode): Boolean = true
    fun submitKeyboard(
        owner: KeyboardInput, strokes: List<KeyboardStroke>, bulk: Boolean = false, repeat: Boolean = false,
        pendingLimit: Int = if (repeat) 1 else 32,
    ): Boolean
    fun submitText(owner: KeyboardInput, text: String, bulk: Boolean): Boolean = false
    fun cancelKeyboard(owner: KeyboardInput, leaving: Boolean = false)
}

internal class BluetoothRemoteInput(private val hid: HidLabController) : RemoteInput {
    override fun isReady(session: Long): Boolean =
        hid.state.value.let { session != 0L && it.mouseSession == session && it.inputReady }
    override fun computerMotion(session: Long, dx: Float, dy: Float, wheel: Float, pan: Float) =
        hid.computerMotion(session, dx, dy, wheel, pan)
    override fun computerButtons(session: Long, mask: Int, discardMotion: Boolean) {
        hid.computerButtons(session, mask, discardMotion)
    }
    override fun computerClick(session: Long, button: MouseButtonMask) { hid.computerClick(session, button) }
    override fun beginComputerMotion(session: Long) { hid.beginComputerMotion(session) }
    override fun cancelComputerMouse(session: Long) { hid.cancelComputerMouse(session) }
    override fun startAirMouseMotion(session: Long) = hid.startAirMouseMotion(session)
    override fun queueAirMouseMotion(stream: Any, dx: Float, dy: Float) =
        hid.queueAirMouseMotion(stream as HidLabController.AirMouseStream, dx, dy)
    override fun resetAirMouseMotion(stream: Any) = hid.resetAirMouseMotion(stream as HidLabController.AirMouseStream)
    override fun stopAirMouseMotion(stream: Any) = hid.stopAirMouseMotion(stream as HidLabController.AirMouseStream)
    override fun openKeyboardInput(connection: Long) = hid.openKeyboardInput(connection)
    override fun submitKeyboard(
        owner: KeyboardInput, strokes: List<KeyboardStroke>, bulk: Boolean, repeat: Boolean, pendingLimit: Int,
    ) = hid.submitKeyboard(owner, strokes, bulk, repeat, pendingLimit)
    override fun cancelKeyboard(owner: KeyboardInput, leaving: Boolean) = hid.cancelKeyboard(owner, leaving)
}
