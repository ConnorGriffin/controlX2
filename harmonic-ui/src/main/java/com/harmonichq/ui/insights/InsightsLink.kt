package com.harmonichq.ui.insights

/**
 * Insights as its screens see it: the engine's last answers, and the writes the screens make.
 * The app's implementation (A9) reads the answers from the engine and sends each write to it;
 * the screens know none of that, and the tests use a fake.
 *
 * [answers] is read during composition, so an implementation backs it with Compose state. It is
 * null only before the first answers arrive; while new ones are worked out the last ones stay,
 * so the screen never goes blank or waits behind a spinner.
 *
 * Each write is the engine's own: snooze and restore are its guidance preferences
 * (`PUT` and `DELETE /api/guidance/preferences/{subject}`), [done] records that the suggestion was
 * programmed into the pump (`POST /api/plan/apply`) and changes nothing on the pump itself,
 * [endTrial] ends the watched Trial (`POST /api/verify/trials/{id}/finish`). An implementation
 * shows each write in [answers] the moment it is made, as the engine will leave them (a snooze
 * sets the candidate aside, unqueued, decided now), then draws what the engine serves next.
 */
interface InsightsLink {
    val answers: InsightsAnswers?

    /**
     * The answers shown are older than the phone's history: newer ones are being worked out in
     * the background, and replace them when they land.
     */
    val updating: Boolean get() = false

    /** Insights is on screen: read the answers again. The last ones stay until new ones land. */
    fun refresh()

    fun snooze(subject: String)
    fun restore(subject: String)
    fun done(subject: String)
    fun endTrial(trialId: String)

    /** No engine: no answers, and every write goes nowhere. */
    object None : InsightsLink {
        override val answers: InsightsAnswers? = null
        override fun refresh() {}
        override fun snooze(subject: String) {}
        override fun restore(subject: String) {}
        override fun done(subject: String) {}
        override fun endTrial(trialId: String) {}
    }
}
