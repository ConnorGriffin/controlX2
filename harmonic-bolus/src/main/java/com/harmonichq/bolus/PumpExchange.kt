package com.harmonichq.bolus

import com.jwoglom.pumpx2.pump.messages.Message
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

/**
 * Asks the pump one thing at a time and waits for its answer. A session holds
 * the pump for a run of questions, so a bolus's permission, carbs and bolus
 * messages go out with nothing of this layer's between them, and a cancel
 * waits until the bolus it cancels has been sent. A yielding session (the
 * watcher's reads) gives the pump up at once when an urgent one (a cancel)
 * is waiting, so a cancel never waits behind it.
 */
internal class PumpExchange(private val pump: PumpLink) {
    private val turn = Mutex()
    private var waiting: Pair<(Message) -> Boolean, CompletableDeferred<Message>>? = null
    private val urgentWaiting = AtomicInteger(0)

    /** Any message from the pump; it answers the question waiting, if it fits. True when it did. */
    fun receive(message: Message): Boolean = synchronized(this) {
        val (fits, answer) = waiting ?: return false
        fits(message) && answer.complete(message)
    }

    suspend fun <R> session(urgent: Boolean = false, block: suspend Session.() -> R): R {
        if (urgent) urgentWaiting.incrementAndGet()
        try {
            return turn.withLock { Session(yields = false).block() }
        } finally {
            if (urgent) urgentWaiting.decrementAndGet()
        }
    }

    /** A session whose questions answer null as soon as an urgent session is waiting. */
    suspend fun <R> yieldingSession(block: suspend Session.() -> R): R = turn.withLock { Session(yields = true).block() }

    inner class Session(private val yields: Boolean) {
        private val yielded get() = yields && urgentWaiting.get() > 0

        /**
         * Sends [request] and returns the pump's answer of [type] that [fits],
         * or null when none comes: the link is down, drops while waiting, or
         * [REPLY_TIMEOUT_MS] passes.
         */
        suspend fun <T : Message> ask(
            request: Message,
            type: Class<T>,
            send: () -> Unit = { pump.send(request) },
            fits: (T) -> Boolean = { true },
        ): T? {
            if (!pump.connected || yielded) return null
            val answer = CompletableDeferred<Message>()
            synchronized(this@PumpExchange) {
                waiting = { m: Message -> type.isInstance(m) && fits(type.cast(m)!!) } to answer
            }
            try {
                send()
                repeat((REPLY_TIMEOUT_MS / POLL_MS).toInt()) {
                    withTimeoutOrNull(POLL_MS) { answer.await() }?.let { return type.cast(it) }
                    if (!pump.connected || yielded) return null
                }
                return null
            } finally {
                synchronized(this@PumpExchange) { waiting = null }
            }
        }
    }

    companion object {
        /** How long to wait for one answer from the pump, which normally takes a second or two. */
        const val REPLY_TIMEOUT_MS = 10_000L
        private const val POLL_MS = 200L
    }
}
