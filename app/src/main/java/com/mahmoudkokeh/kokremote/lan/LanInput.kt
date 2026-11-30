package com.mahmoudkokeh.kokremote.lan

import android.os.SystemClock
import com.mahmoudkokeh.kokremote.hid.HidKeyCode
import com.mahmoudkokeh.kokremote.hid.KeyboardInput
import com.mahmoudkokeh.kokremote.hid.KeyboardStroke
import com.mahmoudkokeh.kokremote.hid.KeyboardSubmission
import com.mahmoudkokeh.kokremote.hid.MAX_KEYBOARD_TEXT
import com.mahmoudkokeh.kokremote.hid.MouseButtonMask
import com.mahmoudkokeh.kokremote.input.RemoteInput
import java.util.ArrayDeque
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

private const val IDLE_BATCH_MS = 1_500L
private const val QUEUE_LIMIT = 256
private const val BULK_GROUP_LIMIT = MAX_KEYBOARD_TEXT
private val buttons = mapOf(MouseButtonMask.LEFT to "left", MouseButtonMask.MIDDLE to "middle", MouseButtonMask.RIGHT to "right")

/** Main-thread producer and worker state for one authenticated session. */
internal class LanInput(
    private val session: Long,
    private val mouse: Boolean,
    private val keyboard: Boolean,
) : RemoteInput {
    private class Submission(val owner: KeyboardInput, val bulk: Boolean, val count: Int, var remaining: Int) {
        var finished = false
            private set
        fun finish(result: KeyboardSubmission) {
            if (finished) return
            if (result == KeyboardSubmission.Submitted && --remaining != 0) return
            finished = true
            if (bulk) owner.finishSubmission(result) else owner.completeKeys(count)
        }
    }

    private data class Group(
        val events: List<JSONObject>,
        val at: Long = SystemClock.elapsedRealtime(),
        val submission: Submission? = null,
        val movement: Boolean = false,
        val buttonEdge: Boolean = false,
        val cleanup: Boolean = false,
    )

    private val pending = ArrayDeque<Group>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var inFlight = emptyList<Group>()
    private var mask = 0
    private var mouseEdges = false
    private var scrollX = 0f
    private var scrollY = 0f
    private var air: Any? = null
    private var closed = false
    private var active = false
    private var activation = 0L
    var lastAccepted = 0L
        private set
    val queued get() = pending.size + inFlight.size
    val controlling get() = active || inFlight.isNotEmpty() || pending.isNotEmpty()

    override val unicodeText = true
    override val directDoubleClick = true

    fun setActive(value: Boolean) {
        if (closed || active == value) return
        active = value
        if (!value) {
            activation++
            discardPending(KeyboardSubmission.Cancelled)
            resetMouseState()
            if (mouseEdges) {
                append(Group(buttons.values.map { buttonEvent(it, "up") }, cleanup = true), safety = true)
                mouseEdges = false
            }
        }
        wake.trySend(Unit)
    }

    private fun resetMouseState() {
        air = null
        mask = 0
        scrollX = 0f
        scrollY = 0f
    }

    fun close(result: KeyboardSubmission = KeyboardSubmission.Cancelled) {
        if (closed) return
        closed = true
        active = false
        discardPending(result)
        inFlight.forEach { it.submission?.finish(result) }
        resetMouseState()
        wake.close()
    }

    override fun isReady(session: Long): Boolean = !closed && active && this.session == session
    private fun mouseReady(session: Long): Boolean = isReady(session) && mouse
    private fun keyboardReady(owner: KeyboardInput): Boolean =
        isReady(owner.connection) && keyboard && !owner.closed && owner.window === this

    override fun computerMotion(session: Long, dx: Float, dy: Float, wheel: Float, pan: Float) {
        if (!mouseReady(session) || !dx.isFinite() || !dy.isFinite() || !wheel.isFinite() || !pan.isFinite()) return
        if (dx != 0f || dy != 0f) {
            val previous = pending.peekLast()?.takeIf { it.movement }
            val last = previous?.events?.single()
            val x = dx.toDouble().coerceIn(-2048.0, 2048.0) + (last?.optDouble("x", 0.0) ?: 0.0)
            val y = dy.toDouble().coerceIn(-2048.0, 2048.0) + (last?.optDouble("y", 0.0) ?: 0.0)
            val move = Group(listOf(vector("move", x.coerceIn(-2048.0, 2048.0), y.coerceIn(-2048.0, 2048.0))), movement = true)
            if (previous != null) pending.removeLast()
            append(move)
            val remainderX = x - x.coerceIn(-2048.0, 2048.0)
            val remainderY = y - y.coerceIn(-2048.0, 2048.0)
            if (remainderX != 0.0 || remainderY != 0.0) {
                append(Group(listOf(vector("move", remainderX, remainderY)), movement = true))
            }
        }
        scrollX += (pan * 120).coerceIn(-2048f, 2048f)
        scrollY += (wheel * 120).coerceIn(-2048f, 2048f)
        val x = scrollX.toInt()
        val y = scrollY.toInt()
        if (x != 0 || y != 0) {
            scrollX -= x
            scrollY -= y
            append(Group(listOf(vector("scroll", x, y))))
        }
    }

    override fun computerButtons(session: Long, mask: Int, discardMotion: Boolean) {
        if (!mouseReady(session)) return
        if (discardMotion) pending.removeAll { it.movement }
        val events = buttons.mapNotNull { (button, label) ->
            if ((this.mask xor mask) and button.mask == 0) null
            else buttonEvent(label, if (mask and button.mask != 0) "down" else "up")
        }
        if (events.isNotEmpty()) {
            mouseEdges = true
            this.mask = mask
            append(Group(events, buttonEdge = true), safety = true)
        }
    }

    override fun computerClick(session: Long, button: MouseButtonMask) {
        click(session, button, "click")
    }

    override fun computerDoubleClick(session: Long, button: MouseButtonMask) {
        click(session, button, "double")
    }

    private fun click(session: Long, button: MouseButtonMask, action: String) {
        if (!mouseReady(session) || mask and button.mask != 0) return
        buttons[button]?.let { append(Group(listOf(buttonEvent(it, action)))) }
    }

    override fun beginComputerMotion(session: Long) = Unit
    override fun cancelComputerMouse(session: Long) { computerButtons(session, 0, discardMotion = true) }

    override fun startAirMouseMotion(session: Long): Any? {
        if (!mouseReady(session)) return null
        pending.removeAll { it.movement }
        return Any().also { air = it }
    }

    override fun queueAirMouseMotion(stream: Any, dx: Float, dy: Float): Boolean {
        if (stream !== air || !mouseReady(session)) return false
        computerMotion(session, dx, dy, 0f, 0f)
        return true
    }

    override fun resetAirMouseMotion(stream: Any) {
        if (stream === air) pending.removeAll { it.movement }
    }

    override fun stopAirMouseMotion(stream: Any) {
        if (stream !== air) return
        resetAirMouseMotion(stream)
        air = null
    }

    override fun openKeyboardInput(connection: Long): KeyboardInput? =
        if (!closed && keyboard && connection == session) KeyboardInput(connection, this) else null

    override fun supportsKey(key: HidKeyCode) = supportsWindowsKey(key)

    override fun submitKeyboard(
        owner: KeyboardInput, strokes: List<KeyboardStroke>, bulk: Boolean, repeat: Boolean, pendingLimit: Int,
    ): Boolean {
        if (!keyboardReady(owner) || strokes.size !in 1..MAX_KEYBOARD_TEXT) return false
        val events = strokes.map { windowsStroke(it) ?: return false }
        return enqueue(owner, events, bulk, strokes.size, pendingLimit)
    }

    override fun submitText(owner: KeyboardInput, text: String, bulk: Boolean): Boolean {
        if (!keyboardReady(owner) || text.length !in 1..MAX_KEYBOARD_TEXT) return false
        val events = unicodeEvents(text) ?: return false
        return enqueue(owner, events, bulk, 1, 32)
    }

    private fun enqueue(
        owner: KeyboardInput, events: List<List<JSONObject>>, bulk: Boolean, count: Int, limit: Int,
    ): Boolean {
        val capacity = if (bulk) BULK_GROUP_LIMIT else QUEUE_LIMIT
        if (events.isEmpty() || events.size > capacity - pending.size) return false
        if (!(if (bulk) owner.beginSubmission() else owner.reserve(count, limit))) return false
        val submission = Submission(owner, bulk, count, events.size)
        events.forEach { pending.addLast(Group(it, submission = submission)) }
        wake.trySend(Unit)
        return true
    }

    override fun cancelKeyboard(owner: KeyboardInput, leaving: Boolean) {
        if (owner.window !== this) return
        if (leaving) owner.close() else owner.requestCancel()
        pending.removeAll {
            if (it.submission?.owner !== owner) false else {
                it.submission.finish(KeyboardSubmission.Cancelled)
                true
            }
        }
        inFlight.filter { it.submission?.owner === owner }
            .forEach { it.submission?.finish(KeyboardSubmission.Cancelled) }
    }

    private var overflow = false

    private fun append(group: Group, safety: Boolean = false) {
        if (pending.size >= QUEUE_LIMIT) {
            if (!safety) return
            pending.removeAll { it.movement }
            if (pending.size >= QUEUE_LIMIT) {
                overflow = true
                wake.trySend(Unit)
                return
            }
        }
        pending.addLast(group)
        wake.trySend(Unit)
    }

    private fun discardPending(result: KeyboardSubmission) {
        pending.forEach { it.submission?.finish(result) }
        pending.clear()
    }

    suspend fun run(http: LanHttp, token: String) {
        var sequence = 1L
        var nextIdle = 0L
        while (!closed) {
            currentCoroutineContext().ensureActive()
            if (overflow) throw LanFailure("input_queue_full")
            val now = SystemClock.elapsedRealtime()
            if (pending.isEmpty() && (!active || now < nextIdle)) {
                if (active) withTimeoutOrNull((nextIdle - now).coerceAtLeast(1)) { wake.receiveCatching() }
                else wake.receiveCatching()
                continue
            }
            val groups = mutableListOf<Group>()
            val array = JSONArray()
            var wireBytes = 64
            while (pending.isNotEmpty()) {
                val head = pending.first
                val age = now - head.at
                val ageLimit = if (head.submission?.bulk == true) 4_000 else 950
                if (age > ageLimit && !head.cleanup) {
                    if (head.submission != null || head.buttonEdge) throw LanFailure("input_queue_stale")
                    pending.removeFirst()
                    continue
                }
                val bytes = head.events.sumOf { it.toString().toByteArray(Charsets.UTF_8).size + 1 }
                if (array.length() + head.events.size > 32 || wireBytes + bytes > 8_000) break
                groups += pending.removeFirst()
                head.events.forEach { array.put(it) }
                wireBytes += bytes
            }
            if (groups.isEmpty() && (!active || now < nextIdle)) continue
            inFlight = groups
            val body = JSONObject().put("sequence", sequence).put("events", array)
            val accepted = sendBatch(http, token, body, groups, activation)
            if (accepted) {
                lastAccepted = SystemClock.elapsedRealtime()
                nextIdle = lastAccepted + IDLE_BATCH_MS
                sequence++
            }
            val result = if (accepted) KeyboardSubmission.Submitted else KeyboardSubmission.Cancelled
            inFlight.forEach { it.submission?.finish(result) }
            inFlight = emptyList()
        }
    }

    private suspend fun sendBatch(
        http: LanHttp, token: String, body: JSONObject, groups: List<Group>, started: Long,
    ): Boolean {
        val start = SystemClock.elapsedRealtime()
        repeat(4) { attempt ->
            if (attempt > 0 && (((!active || started != activation) && (groups.isEmpty() || groups.any { !it.cleanup })) ||
                    groups.any { it.submission?.finished == true })) {
                return false
            }
            try {
                http.json("/v1/input", "POST", token, body, setOf(204), timeoutMs = 1_400)
                return true
            } catch (error: LanFailure) {
                if (error.status != 429 || error.code != "input_busy" || attempt == 3 ||
                    SystemClock.elapsedRealtime() - start >= 700) throw error
                delay(listOf(50L, 100L, 200L)[attempt])
            }
        }
        error("Input retry loop ended without a result")
    }

    private fun buttonEvent(name: String, action: String) =
        JSONObject().put("type", "button").put("button", name).put("action", action)

    private fun vector(type: String, x: Number, y: Number) = JSONObject().put("type", type).put("x", x).put("y", y)
}
