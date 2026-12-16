package com.jwoglom.controlx2.sync.tandemsource.api

import java.io.IOException

sealed class TandemSourceAuthException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** Tandem rejected the email/password. Retrying with the same credentials will not help. */
    class InvalidCredentials(message: String) : TandemSourceAuthException(message)

    /** The request never got an HTTP response (DNS, connect, timeout, TLS). Safe to retry later. */
    class Network(cause: IOException) : TandemSourceAuthException("Network error signing in to Tandem Source: ${cause.message}", cause)

    /** Tandem answered, but not in the shape this client expects. */
    class UnexpectedResponse(message: String, val statusCode: Int? = null, cause: Throwable? = null) :
        TandemSourceAuthException(if (statusCode != null) "$message (HTTP $statusCode)" else message, cause)
}
