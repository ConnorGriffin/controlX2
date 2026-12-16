package com.jwoglom.controlx2.sync.tandemsource

/** Where the Tandem Source sign-in email and password are kept. Null when not set. */
interface TandemSourceCredentials {
    val email: String?
    val password: String?
}
