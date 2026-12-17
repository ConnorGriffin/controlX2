package com.harmonichq.bolus

/**
 * What came of a request, in the words of the phone and watch messages
 * (garmin `docs/system-spec.md`, "Phone and watch messages").
 */
enum class Outcome(val wire: String) {
    SENDING("sending"),
    SENT("sent"),
    NOT_SENT("notSent"),
    NO_ANSWER("noAnswer"),
    CANCELING("canceling"),
    CANCELED("canceled"),
    CANCEL_NO_ANSWER("cancelNoAnswer"),
    LOGGED("logged"),
    NOT_LOGGED("notLogged"),
}

/**
 * The answer to one request.
 *
 * [id] is the request's own id. [carbs] is the bolus's carbs when the request
 * names a bolus. [deliveredMilliunits] is what the pump reports it delivered,
 * exactly as it reports it (thousandths of a unit), or null when it has not
 * reported it. [running] is true while a sent bolus may still be delivering.
 */
data class Answer(
    val id: String,
    val outcome: Outcome,
    val carbs: Int? = null,
    val deliveredMilliunits: Long? = null,
    val running: Boolean = false,
)

/** Carbs eaten without a bolus, logged at [time] (Unix seconds). */
data class LoggedCarbs(val id: String, val time: Long, val grams: Int)
