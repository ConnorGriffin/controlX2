package com.jwoglom.controlx2.sync.tandemsource

/**
 * Hosts and OIDC client used to sign in to Tandem Source, and the Source web app whose
 * `/api/uploader` calls take the resulting token.
 *
 * Values ported from jwoglom/tconnectsync tconnectsync/api/tandemsource.py
 * (TandemSourceApi._US_URLS / _EU_URLS) at commit 96627162f7344f058e02e77bbb4461e6df5f2336.
 */
data class TandemSourceEndpoints(
    val loginPageUrl: String,
    val loginApiUrl: String,
    val authorizationEndpoint: String,
    val tokenEndpoint: String,
    val jwksUrl: String,
    val issuer: String,
    val clientId: String,
    val redirectUri: String,
    val sourceUrl: String,
) {
    companion object {
        val US = TandemSourceEndpoints(
            loginPageUrl = "https://sso.tandemdiabetes.com/",
            loginApiUrl = "https://tdcservices.tandemdiabetes.com/accounts/api/login",
            authorizationEndpoint = "https://tdcservices.tandemdiabetes.com/accounts/api/connect/authorize",
            tokenEndpoint = "https://tdcservices.tandemdiabetes.com/accounts/api/connect/token",
            jwksUrl = "https://tdcservices.tandemdiabetes.com/accounts/api/.well-known/openid-configuration/jwks",
            issuer = "https://tdcservices.tandemdiabetes.com/accounts/api",
            clientId = "0oa4wnbvtladeyVZX4h7",
            redirectUri = "https://sso.tandemdiabetes.com/auth/callback",
            // The browser uploader's host (tandem-upload-discovery uploader-request-shapes.md).
            sourceUrl = "https://source.tandemdiabetes.com",
        )

        val EU = TandemSourceEndpoints(
            // tconnectsync shares LOGIN_PAGE_URL between regions.
            loginPageUrl = "https://sso.tandemdiabetes.com/",
            loginApiUrl = "https://tdcservices.eu.tandemdiabetes.com/accounts/api/login",
            authorizationEndpoint = "https://tdcservices.eu.tandemdiabetes.com/accounts/api/connect/authorize",
            tokenEndpoint = "https://tdcservices.eu.tandemdiabetes.com/accounts/api/connect/token",
            jwksUrl = "https://tdcservices.eu.tandemdiabetes.com/accounts/api/.well-known/openid-configuration/jwks",
            issuer = "https://tdcservices.eu.tandemdiabetes.com/accounts/api",
            clientId = "1519e414-eeec-492e-8c5e-97bea4815a10",
            redirectUri = "https://source.eu.tandemdiabetes.com/authorize/callback",
            // Unverified: the EU redirect host; no EU upload has been observed.
            sourceUrl = "https://source.eu.tandemdiabetes.com",
        )
    }
}
