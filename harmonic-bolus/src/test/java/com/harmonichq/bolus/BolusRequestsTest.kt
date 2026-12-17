package com.harmonichq.bolus

import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteCarbEntryRequest
import com.harmonichq.bolus.Outcome.CANCELED
import com.harmonichq.bolus.Outcome.CANCEL_NO_ANSWER
import com.harmonichq.bolus.Outcome.LOGGED
import com.harmonichq.bolus.Outcome.NOT_LOGGED
import com.harmonichq.bolus.Outcome.NOT_SENT
import com.harmonichq.bolus.Outcome.NO_ANSWER
import com.harmonichq.bolus.Outcome.SENDING
import com.harmonichq.bolus.Outcome.SENT
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The bolus layer against a fake pump. Every number is made up. A "restart"
 * abandons the phone mid-request, as a killed process would, and starts a new
 * one over the same storage; the pump keeps whatever it already did.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BolusRequestsTest {
    @get:Rule val tmp = TemporaryFolder()

    private inner class Rig(val scope: TestScope, val dir: File = tmp.newFolder()) {
        val pump = FakePump(scope)
        /** Seconds the watch's clock runs ahead of the phone's (negative: behind). */
        var watchAhead = 0L
        var phone = start()

        fun phoneNow() = 1_800_000_000L + scope.currentTime / 1000
        /** The watch's `sentAt` for a request it sent [ago] seconds ago. */
        fun sentAt(ago: Long = 0) = phoneNow() + watchAhead - ago
        fun restart() { phone = start() }
        private fun start() = BolusRequests(dir, pump, ::phoneNow).also { pump.phone = it }
    }

    private fun rig(test: suspend TestScope.(Rig) -> Unit) = runTest { test(Rig(this)) }

    // --- Sending, in tenths ---

    @Test
    fun aBolusGoesToThePumpOnceExactlyAsAsked() = rig { r ->
        val answer = r.phone.bolus("b1", r.sentAt(), tenths = 45, carbs = 30)

        assertEquals(Answer("b1", SENT, carbs = 30, running = true), answer)
        val sent = r.pump.boluses.single()
        assertEquals(4500L, sent.totalVolume)
        assertEquals(30, sent.bolusCarbs)
        assertEquals(4500L, sent.foodVolume)
        val carbEntry = r.pump.received.filterIsInstance<RemoteCarbEntryRequest>().single()
        assertEquals(30, carbEntry.carbs)
        assertEquals(sent.bolusID, carbEntry.bolusId)
    }

    @Test
    fun tenthsReachThePumpUnrounded() = rig { r ->
        for ((i, tenths) in listOf(1, 7, 253, 999).withIndex()) {
            assertEquals(SENT, r.phone.bolus("b$i", r.sentAt(), tenths, carbs = 0).outcome)
            assertEquals(tenths * 100L, r.pump.boluses.last().totalVolume)
            r.pump.finish()
        }
        assertTrue(r.pump.received.none { it is RemoteCarbEntryRequest })
    }

    @Test
    fun aBolusOfNothingIsNotSent() = rig { r ->
        assertEquals(NOT_SENT, r.phone.bolus("b1", r.sentAt(), tenths = 0, carbs = 0).outcome)
        assertEquals(NOT_SENT, r.phone.bolus("b2", r.sentAt(), tenths = 10, carbs = -1).outcome)
        assertTrue(r.pump.received.isEmpty())
    }

    // --- The same id twice ---

    @Test
    fun theSameIdTwiceSendsOnce() = rig { r ->
        r.phone.bolus("b1", r.sentAt(), 45, 0)
        val seen = r.pump.received.size

        val again = r.phone.bolus("b1", r.sentAt(), 90, 0)

        assertEquals(Answer("b1", SENT, carbs = 0, running = true), again)
        assertEquals(seen, r.pump.received.size)
        assertEquals(1, r.pump.boluses.size)
    }

    @Test
    fun theSameIdTwiceAtOnceSendsOnce() = rig { r ->
        r.pump.answerAfterMs = 1_000
        val first = async { r.phone.bolus("b1", r.sentAt(), 45, 0) }
        runCurrent()
        val second = async { r.phone.bolus("b1", r.sentAt(), 45, 0) }

        assertEquals(SENDING, second.await().outcome)
        assertEquals(SENT, first.await().outcome)
        assertEquals(1, r.pump.boluses.size)
    }

    @Test
    fun theSameIdTwiceLogsCarbsOnce() = rig { r ->
        assertEquals(LOGGED, r.phone.logCarbs("l1", r.sentAt(), 25).outcome)
        assertEquals(LOGGED, r.phone.logCarbs("l1", r.sentAt(), 25).outcome)
        assertEquals(1, r.phone.loggedCarbs().size)
    }

    // --- Late requests and clocks ---

    @Test
    fun aBolusSixtySecondsOldIsSentAndOneSecondLaterIsNot() = rig { r ->
        assertEquals(NOT_SENT, r.phone.bolus("late", r.sentAt(ago = 61), 45, 0).outcome)
        assertTrue(r.pump.received.isEmpty())

        assertEquals(SENT, r.phone.bolus("onTime", r.sentAt(ago = 60), 45, 0).outcome)
    }

    @Test
    fun lateCarbsAreNotLoggedAndALateCancelCancelsNothing() = rig { r ->
        r.phone.bolus("b1", r.sentAt(), 45, 0)

        assertEquals(NOT_LOGGED, r.phone.logCarbs("l1", r.sentAt(ago = 61), 25).outcome)
        assertEquals(CANCEL_NO_ANSWER, r.phone.cancel("x1", r.sentAt(ago = 61), "b1").outcome)

        assertTrue(r.phone.loggedCarbs().isEmpty())
        assertTrue(r.pump.received.none { it is CancelBolusRequest })
        assertTrue(r.pump.running != null)
    }

    @Test
    fun aRequestThatTurnsLateBeforeThePumpIsAskedIsNotSent() = rig { r ->
        r.pump.answerAfterMs = 6_000

        val answer = r.phone.bolus("b1", r.sentAt(ago = 55), 45, 0)

        assertEquals(NOT_SENT, answer.outcome)
        assertTrue(r.pump.boluses.isEmpty())
        // The permission the pump gave is handed back, as ControlX2's Bolus window does.
        assertTrue(r.pump.received.any { it is CancelBolusRequest })
    }

    @Test
    fun aWatchClockUpToTenSecondsAheadIsTrusted() = rig { r ->
        r.watchAhead = 10
        assertEquals(SENT, r.phone.bolus("b1", r.sentAt(), 45, 0).outcome)
    }

    @Test
    fun aWatchClockMoreThanTenSecondsAheadIsNot() = rig { r ->
        r.watchAhead = 11
        assertEquals(NOT_SENT, r.phone.bolus("b1", r.sentAt(), 45, 0).outcome)
        assertEquals(NOT_LOGGED, r.phone.logCarbs("l1", r.sentAt(), 25).outcome)
        assertTrue(r.pump.received.isEmpty())
    }

    @Test
    fun aWatchClockBehindCountsAgainstTheSixtySeconds() = rig { r ->
        r.watchAhead = -30
        assertEquals(NOT_SENT, r.phone.bolus("b1", r.sentAt(ago = 31), 45, 0).outcome)
        assertEquals(SENT, r.phone.bolus("b2", r.sentAt(ago = 30), 45, 0).outcome)
    }

    // --- A restart at each step ---

    @Test
    fun aRestartAfterStoringNeverSends() = rig { r ->
        r.pump.quietTo += com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionRequest::class.java
        val request = launch { r.phone.bolus("b1", r.sentAt(), 45, 0) }
        runCurrent()
        request.cancel()
        r.pump.quietTo.clear()

        r.restart()

        assertEquals(NOT_SENT, r.phone.bolus("b1", r.sentAt(), 45, 0).outcome)
        assertEquals(NOT_SENT, r.phone.check("c1", r.sentAt(), "b1").outcome)
        assertTrue(r.pump.boluses.isEmpty())
        // Not sent is settled, so it does not hold up the next bolus.
        assertEquals(SENT, r.phone.bolus("b2", r.sentAt(), 45, 0).outcome)
    }

    @Test
    fun aRestartAfterAskingThePumpIsNoAnswerUntilACheck() = rig { r ->
        r.pump.quietTo += InitiateBolusRequest::class.java
        val request = launch { r.phone.bolus("b1", r.sentAt(), 45, 0) }
        runCurrent()
        request.cancel()

        r.restart()

        assertEquals(NO_ANSWER, r.phone.bolus("b1", r.sentAt(), 45, 0).outcome)
        assertEquals(NOT_SENT, r.phone.bolus("b2", r.sentAt(), 45, 0).outcome)
        assertEquals(1, r.pump.boluses.size)
        assertEquals(Answer("c1", SENT, carbs = 0, running = true), r.phone.check("c1", r.sentAt(), "b1"))
    }

    @Test
    fun aRestartAfterAskingAPumpThatNeverGotItChecksAsNotSent() = rig { r ->
        r.pump.losesBolus = true
        r.pump.quietTo += InitiateBolusRequest::class.java
        val request = launch { r.phone.bolus("b1", r.sentAt(), 45, 0) }
        runCurrent()
        request.cancel()
        r.pump.losesBolus = false
        r.pump.quietTo.clear()

        r.restart()

        assertEquals(NO_ANSWER, r.phone.bolus("b1", r.sentAt(), 45, 0).outcome)
        assertEquals(NOT_SENT, r.phone.check("c1", r.sentAt(), "b1").outcome)
        assertEquals(SENT, r.phone.bolus("b2", r.sentAt(), 45, 0).outcome)
    }

    @Test
    fun aRestartAfterThePumpsReplyKeepsSent() = rig { r ->
        assertEquals(SENT, r.phone.bolus("b1", r.sentAt(), 45, 0).outcome)

        r.restart()

        assertEquals(SENT, r.phone.bolus("b1", r.sentAt(), 45, 0).outcome)
        assertEquals(1, r.pump.boluses.size)
        assertEquals(NOT_SENT, r.phone.bolus("b2", r.sentAt(), 45, 0).outcome)
    }

    @Test
    fun aRestartMidCancelIsCancelNoAnswer() = rig { r ->
        r.phone.bolus("b1", r.sentAt(), 45, 0)
        r.pump.quietTo += CancelBolusRequest::class.java
        val request = launch { r.phone.cancel("x1", r.sentAt(), "b1") }
        runCurrent()
        request.cancel()

        r.restart()

        assertEquals(CANCEL_NO_ANSWER, r.phone.cancel("x1", r.sentAt(), "b1").outcome)
        assertEquals(CANCEL_NO_ANSWER, r.phone.bolus("b1", r.sentAt(), 45, 0).outcome)
    }

    @Test
    fun loggedCarbsSurviveARestart() = rig { r ->
        val sentAt = r.sentAt()
        r.phone.logCarbs("l1", sentAt, 25)

        r.restart()

        assertEquals(listOf(LoggedCarbs("l1", sentAt, 25)), r.phone.loggedCarbs())
        assertTrue(r.pump.received.isEmpty())
    }

    // --- No reply and a dropped connection ---

    @Test
    fun noReplyIsNoAnswer() = rig { r ->
        r.pump.quietTo += InitiateBolusRequest::class.java

        assertEquals(NO_ANSWER, r.phone.bolus("b1", r.sentAt(), 45, 0).outcome)

        assertEquals(1, r.pump.boluses.size)
        assertEquals(NOT_SENT, r.phone.bolus("b2", r.sentAt(), 45, 0).outcome)
        assertEquals(SENT, r.phone.check("c1", r.sentAt(), "b1").outcome)
    }

    @Test
    fun aConnectionDroppedMidBolusIsNoAnswerAtOnce() = rig { r ->
        r.pump.onBolus = { r.pump.connected = false }

        val start = currentTime
        assertEquals(NO_ANSWER, r.phone.bolus("b1", r.sentAt(), 45, 0).outcome)
        assertTrue(currentTime - start < 1_000)

        r.pump.connected = true
        assertEquals(Answer("c1", SENT, carbs = 0, running = true), r.phone.check("c1", r.sentAt(), "b1"))
    }

    @Test
    fun noConnectionAtAllIsNotSent() = rig { r ->
        r.pump.connected = false
        assertEquals(NOT_SENT, r.phone.bolus("b1", r.sentAt(), 45, 0).outcome)
        assertTrue(r.pump.received.isEmpty())
    }

    @Test
    fun aBolusTheAppDoesNotAllowIsNotSent() = rig { r ->
        r.pump.bolusAllowed = false
        assertEquals(NOT_SENT, r.phone.bolus("b1", r.sentAt(), 45, 0).outcome)
        assertTrue(r.pump.received.isEmpty())
    }

    @Test
    fun aPumpThatRefusesIsNotSent() = rig { r ->
        r.pump.grantsPermission = false
        assertEquals(NOT_SENT, r.phone.bolus("b1", r.sentAt(), 45, 0).outcome)
        assertTrue(r.pump.boluses.isEmpty())
    }

    // --- Check ---

    @Test
    fun checkDuringAndAfterOnlyReads() = rig { r ->
        r.pump.answerAfterMs = 2_000
        val request = async { r.phone.bolus("b1", r.sentAt(), 45, 30) }
        advanceTimeBy(1_000)

        assertEquals(Answer("c1", SENDING, carbs = 30), r.phone.check("c1", r.sentAt(), "b1"))
        assertEquals(1, r.pump.received.size)

        assertEquals(SENT, request.await().outcome)
        val actions = r.pump.actions.size
        r.pump.answerAfterMs = 0

        assertEquals(Answer("c2", SENT, carbs = 30, running = true), r.phone.check("c2", r.sentAt(), "b1"))
        r.pump.finish()
        assertEquals(
            Answer("c3", SENT, carbs = 30, deliveredMilliunits = 4500),
            r.phone.check("c3", r.sentAt(), "b1"),
        )
        assertEquals(actions, r.pump.actions.size)
    }

    @Test
    fun checkingABolusThePhoneNeverGotMeansItNeverWill() = rig { r ->
        assertEquals(NOT_SENT, r.phone.check("c1", r.sentAt(), "b1").outcome)

        assertEquals(NOT_SENT, r.phone.bolus("b1", r.sentAt(), 45, 0).outcome)
        assertTrue(r.pump.received.isEmpty())
    }

    @Test
    fun checkingWithThePumpOutOfRangeStaysNoAnswer() = rig { r ->
        r.pump.quietTo += InitiateBolusRequest::class.java
        r.phone.bolus("b1", r.sentAt(), 45, 0)
        assertEquals(1, r.pump.boluses.size)
        r.pump.connected = false

        assertEquals(NO_ANSWER, r.phone.check("c1", r.sentAt(), "b1").outcome)
    }

    // --- Cancel ---

    @Test
    fun cancelAfterItWasAllDeliveredReportsAllOfIt() = rig { r ->
        r.phone.bolus("b1", r.sentAt(), 45, 0)
        r.pump.finish()

        assertEquals(
            Answer("x1", CANCELED, carbs = 0, deliveredMilliunits = 4500),
            r.phone.cancel("x1", r.sentAt(), "b1"),
        )
        assertEquals(CANCELED, r.phone.check("c1", r.sentAt(), "b1").outcome)
    }

    @Test
    fun cancelPartWayReportsWhatThePumpDelivered() = rig { r ->
        r.phone.bolus("b1", r.sentAt(), 45, 0)
        r.pump.running!!.delivered = 1234

        assertEquals(
            Answer("x1", CANCELED, carbs = 0, deliveredMilliunits = 1234),
            r.phone.cancel("x1", r.sentAt(), "b1"),
        )
        assertEquals(null, r.pump.running)
        assertEquals(SENT, r.phone.bolus("b2", r.sentAt(), 10, 0).outcome)
    }

    @Test
    fun anUnansweredCancelIsCancelNoAnswerAndCanBeTriedAgain() = rig { r ->
        r.phone.bolus("b1", r.sentAt(), 45, 0)
        r.pump.connected = false

        assertEquals(CANCEL_NO_ANSWER, r.phone.cancel("x1", r.sentAt(), "b1").outcome)
        r.pump.connected = true
        assertEquals(NOT_SENT, r.phone.bolus("b2", r.sentAt(), 45, 0).outcome)

        assertEquals(
            Answer("x2", CANCELED, carbs = 0, deliveredMilliunits = 0),
            r.phone.cancel("x2", r.sentAt(), "b1"),
        )
    }

    @Test
    fun cancelBeforeThePumpIsAskedStopsTheBolus() = rig { r ->
        r.pump.answerAfterMs = 2_000
        val request = async { r.phone.bolus("b1", r.sentAt(), 45, 0) }
        advanceTimeBy(1_000)

        assertEquals(
            Answer("x1", CANCELED, carbs = 0, deliveredMilliunits = 0),
            r.phone.cancel("x1", r.sentAt(), "b1"),
        )
        assertEquals(NOT_SENT, request.await().outcome)
        advanceUntilIdle()
        assertTrue(r.pump.boluses.isEmpty())
    }

    @Test
    fun cancellingABolusThePhoneNeverGotMeansItNeverWill() = rig { r ->
        assertEquals(
            Answer("x1", CANCELED, carbs = 0, deliveredMilliunits = 0),
            r.phone.cancel("x1", r.sentAt(), "b1"),
        )
        assertEquals(NOT_SENT, r.phone.bolus("b1", r.sentAt(), 45, 0).outcome)
        assertTrue(r.pump.received.isEmpty())
    }

    // --- One bolus at a time ---

    @Test
    fun twoBolusesAtOnceSendOne() = rig { r ->
        r.pump.answerAfterMs = 1_000
        val first = async { r.phone.bolus("b1", r.sentAt(), 45, 0) }
        val second = async { r.phone.bolus("b2", r.sentAt(), 20, 0) }

        assertEquals(setOf(SENT, NOT_SENT), setOf(first.await().outcome, second.await().outcome))
        assertEquals(1, r.pump.boluses.size)
    }

    @Test
    fun aNewBolusWaitsUntilTheRunningOneFinishes() = rig { r ->
        r.phone.bolus("b1", r.sentAt(), 45, 0)

        assertEquals(NOT_SENT, r.phone.bolus("b2", r.sentAt(), 20, 0).outcome)
        r.pump.finish()
        assertEquals(SENT, r.phone.bolus("b3", r.sentAt(), 20, 0).outcome)
        assertEquals(listOf(4500L, 2000L), r.pump.boluses.map { it.totalVolume })
    }
}
