package com.harmonichq.glucose.share

import com.harmonichq.glucose.FeedState
import com.harmonichq.glucose.GlucoseFeed
import com.harmonichq.glucose.GlucoseReading
import com.harmonichq.glucose.ReadingStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Glucose from Dexcom Share. [signIn] and [poll] make network requests, so
 * call them off the main thread; the caller runs [poll] again after the delay
 * it returns.
 */
class ShareFeed internal constructor(
    private val store: ReadingStore,
    private val logins: LoginStore,
    private val client: ShareClient,
    private val clock: () -> Long = System::currentTimeMillis,
) : GlucoseFeed {

    private val latestFlow = MutableStateFlow(store.latest())
    override val changes: StateFlow<GlucoseReading?> = latestFlow

    private val stateFlow = MutableStateFlow(initialState())
    override val state: StateFlow<FeedState> = stateFlow

    /** Failed polls in a row, for backing off. */
    private var failures = 0

    /**
     * Dexcom's refusal of the sign-in, kept here as well as in the stored
     * sign-in, so the feed stops even when saving the refusal fails.
     */
    @Volatile private var refusal: Refusal? = logins.load()?.refused

    /** Dexcom's clock minus the phone's, from the last read; null until one is measured. */
    @Volatile private var clockOffsetMs: Long? = null

    /** What the last [poll] returned: how long to wait, or null to stop. */
    @Volatile var nextAskMs: Long? = null
        private set

    /** Entries Share sent that were not a usable reading, skipped since the app started. */
    @Volatile var skippedReadings: Int = 0
        private set

    override fun latest(): GlucoseReading? = store.latest()

    override fun since(sinceMs: Long): List<GlucoseReading> = store.since(sinceMs)

    /** The username signed in, or null. */
    fun username(): String? = logins.load()?.username

    /** When this phone received its first reading, or null. */
    fun firstArrivedMs(): Long? = store.firstArrivedMs()

    /**
     * Signs in and reads the last day. A different account's readings are
     * cleared first. Returns the new state.
     */
    @Synchronized
    fun signIn(server: ShareServer, username: String, password: String): FeedState {
        val previous = logins.load()
        if (previous == null || previous.username != username || previous.server != server) {
            store.clear()
            latestFlow.value = null
        }
        logins.save(Login(server, username, password))
        refusal = null
        failures = 0
        poll()
        return stateFlow.value
    }

    /** Forgets the sign-in and the readings. */
    @Synchronized
    fun signOut() {
        logins.clear()
        store.clear()
        refusal = null
        latestFlow.value = null
        stateFlow.value = FeedState.SIGNED_OUT
    }

    /**
     * Asks Share for readings since the newest one held, up to a day. Returns
     * how long to wait before asking again, or null when nothing more should
     * be asked until the next sign-in.
     */
    @Synchronized
    fun poll(): Long? = askShare().also { nextAskMs = it }

    private fun askShare(): Long? {
        refusal?.let { return stop(it.state) }
        var login = logins.load() ?: return stop(FeedState.SIGNED_OUT)
        login.refused?.let { refusal = it; return stop(it.state) }
        return try {
            if (login.sessionId == null) login = openSession(login)
            val fetched = try {
                fetch(login)
            } catch (e: ShareError.SessionExpired) {
                login = openSession(login.copy(sessionId = null))
                fetch(login)
            }
            val added = store.addAll(fetched)
            if (added.isNotEmpty()) latestFlow.value = store.latest()
            failures = 0
            val latest = store.latest()
            stateFlow.value = if (latest == null || clock() - latest.timeMs > NO_READINGS_AFTER_MS) {
                FeedState.NO_READINGS
            } else {
                FeedState.WORKING
            }
            nextAsk(latest)
        } catch (e: ShareError.WrongPassword) {
            refuse(login, Refusal.WRONG_PASSWORD)
        } catch (e: ShareError.AccountLocked) {
            refuse(login, Refusal.ACCOUNT_LOCKED)
        } catch (e: ShareError.SignInRefused) {
            refuse(login, Refusal.SIGN_IN_REFUSED)
        } catch (e: ShareError.NoInternet) {
            fail(FeedState.NO_INTERNET)
        } catch (e: ShareError) {
            fail(FeedState.DEXCOM_NOT_ANSWERING)
        }
    }

    /**
     * Stops asking until the next sign-in. If the refusal cannot be saved, the
     * sign-in is deleted instead, so no later start can try the password again.
     */
    private fun refuse(login: Login, why: Refusal): Long? {
        refusal = why
        try {
            logins.save(login.copy(sessionId = null, refused = why))
        } catch (e: Exception) {
            logins.clear()
        }
        return stop(why.state)
    }

    /** Opens a session, finding the account id first when it is not yet known. */
    private fun openSession(login: Login): Login {
        val found = if (login.accountId != null) login else {
            // Saved before the next request, so a retry sends the password once, not twice.
            login.copy(accountId = client.accountId(login.server, login.username, login.password))
                .also { logins.save(it) }
        }
        val session = client.sessionId(found.server, found.accountId!!, found.password)
        return found.copy(sessionId = session).also { logins.save(it) }
    }

    /**
     * Asks for everything since the newest reading held. Share counts back
     * from its own clock, so a phone clock running slow is made up for with
     * the difference measured at the last read, or a fixed margin before one.
     */
    private fun fetch(login: Login): List<GlucoseReading> {
        val now = clock()
        val newest = store.latest()
        val slowBy = clockOffsetMs?.coerceAtLeast(0) ?: UNKNOWN_CLOCK_MARGIN_MS
        val minutes = if (newest == null) MAX_MINUTES
        else (((now + slowBy - newest.timeMs) / 60_000) + MARGIN_MINUTES).toInt().coerceIn(MIN_MINUTES, MAX_MINUTES)
        val maxCount = (minutes / 5 + 2).coerceAtMost(MAX_COUNT)
        val read = client.readings(login.server, login.sessionId!!, minutes, maxCount, now)
        read.serverTimeMs?.let { clockOffsetMs = it - now }
        skippedReadings += read.skipped
        return read.readings
    }

    /**
     * Just after the next reading is due; when it is late, more and more
     * slowly, up to every [SLOWEST_MS].
     */
    private fun nextAsk(latest: GlucoseReading?): Long {
        val now = clock()
        if (latest == null) return SLOWEST_MS
        val due = latest.timeMs + READING_INTERVAL_MS + SHARE_DELAY_MS
        if (now < due) return (due - now).coerceAtLeast(MIN_WAIT_MS)
        val late = now - due
        return when {
            late < 2 * 60_000 -> 30_000L
            late < 10 * 60_000 -> 60_000L
            late < 30 * 60_000 -> 2 * 60_000L
            else -> SLOWEST_MS
        }
    }

    private fun fail(state: FeedState): Long {
        stateFlow.value = state
        failures++
        return BACKOFF_MS[(failures - 1).coerceAtMost(BACKOFF_MS.lastIndex)]
    }

    private fun stop(state: FeedState): Long? {
        stateFlow.value = state
        return null
    }

    private fun initialState(): FeedState {
        val login = logins.load() ?: return FeedState.SIGNED_OUT
        return login.refused?.state ?: FeedState.WORKING
    }

    companion object {
        const val READING_INTERVAL_MS = 5 * 60_000L
        /** How long after its time a reading usually shows up in Share. */
        const val SHARE_DELAY_MS = 20_000L
        const val MIN_WAIT_MS = 5_000L
        const val SLOWEST_MS = 5 * 60_000L
        val BACKOFF_MS = listOf(30_000L, 60_000L, 2 * 60_000L, 5 * 60_000L)
        /** With no reading for this long, Share is off or the sensor is not sending. */
        const val NO_READINGS_AFTER_MS = 15 * 60_000L

        /** Share keeps a day. */
        const val MAX_MINUTES = 1440
        const val MAX_COUNT = 288
        const val MIN_MINUTES = 10
        const val MARGIN_MINUTES = 5L
        /** How far the phone's clock might run slow, before Dexcom's clock has been read. */
        const val UNKNOWN_CLOCK_MARGIN_MS = 15 * 60_000L

        /**
         * The most requests one [poll] makes: find the account, open a session,
         * read, then on an expired session open another and read again.
         */
        const val MAX_REQUESTS_PER_POLL = 5
    }
}
