package com.jwoglom.controlx2.sync.tandemsource

import com.jwoglom.controlx2.sync.tandemsource.api.TandemSourceAuthException
import com.jwoglom.controlx2.sync.tandemsource.api.TandemSourceLoginClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A Tandem Source access token and the identity it was issued for. */
class TandemSourceToken(
    val accessToken: String,
    val expiresAtMillis: Long,
    /** pumperId claim of the id_token; the reports API is keyed on it. */
    val pumperId: String,
    /** accountId claim of the id_token. */
    val accountId: String,
) {
    override fun toString() = "TandemSourceToken(expiresAtMillis=$expiresAtMillis, pumperId=$pumperId, accountId=$accountId)"
}

/**
 * Holds a signed-in Tandem Source session and hands out a bearer token that is valid for at least
 * [RESIGN_IN_MARGIN_MILLIS] more.
 *
 * Tandem's sign-in issues no refresh token, so, as in tconnectsync (TandemSourceApi.needs_relogin,
 * 5 minutes), an expiring token is replaced by signing in again with the stored email and password.
 *
 * All methods throw [TandemSourceAuthException]:
 *  - [TandemSourceAuthException.InvalidCredentials] when Tandem rejects the email or password,
 *  - [TandemSourceAuthException.Network] when no HTTP response came back,
 *  - [TandemSourceAuthException.UnexpectedResponse] for anything else Tandem answered.
 */
class TandemSourceAuth private constructor(
    private val email: String,
    private val password: String,
    private val client: TandemSourceLoginClient,
    private val clock: () -> Long,
    initial: TandemSourceToken,
) {
    private val mutex = Mutex()

    @Volatile
    private var current: TandemSourceToken? = initial

    /** A token valid for at least [RESIGN_IN_MARGIN_MILLIS], signing in again first if needed. */
    suspend fun token(): TandemSourceToken = mutex.withLock {
        current?.takeIf { it.expiresAtMillis - clock() > RESIGN_IN_MARGIN_MILLIS }
            ?: signIn(client, email, password).also { current = it }
    }

    /** The value for `Authorization: Bearer <token>` on source.tandemdiabetes.com API calls. */
    suspend fun bearerToken(): String = token().accessToken

    /**
     * Drop the held token so the next [token] signs in again. Call after an API request answers 401,
     * as tconnectsync's TandemSourceApi.get does.
     */
    fun invalidate() {
        current = null
    }

    companion object {
        const val RESIGN_IN_MARGIN_MILLIS = 5 * 60 * 1000L

        /** Sign in with a Tandem Source email and password. */
        suspend fun signIn(
            email: String,
            password: String,
            endpoints: TandemSourceEndpoints = TandemSourceEndpoints.US,
            clock: () -> Long = System::currentTimeMillis,
        ): TandemSourceAuth {
            val client = TandemSourceLoginClient(endpoints, clock)
            return TandemSourceAuth(email, password, client, clock, signIn(client, email, password))
        }

        private suspend fun signIn(client: TandemSourceLoginClient, email: String, password: String): TandemSourceToken =
            withContext(Dispatchers.IO) { client.signIn(email, password) }
    }
}
