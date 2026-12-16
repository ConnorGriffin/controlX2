package com.jwoglom.controlx2.sync.tandemsource.api

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jwoglom.controlx2.sync.tandemsource.TandemSourceEndpoints
import com.jwoglom.controlx2.sync.tandemsource.TandemSourceToken
import timber.log.Timber
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.CookieManager
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * One Tandem Source password sign-in: login API, then OIDC authorization code with PKCE.
 *
 * Ported from TandemSourceApi.login in jwoglom/tconnectsync tconnectsync/api/tandemsource.py
 * at commit 96627162f7344f058e02e77bbb4461e6df5f2336. Same steps, client id and endpoints:
 *  1. GET the SSO login page (picks up any cookies the login API expects).
 *  2. POST {"username","password"} to the login API; success is {"status":"SUCCESS"}.
 *  3. GET the authorize endpoint (response_type=code, scope "openid profile email", S256 PKCE)
 *     with the login cookies; it redirects to redirect_uri?code=...
 *  4. POST the code and code_verifier to the token endpoint for access_token, id_token, expires_in.
 *  5. Verify the id_token against the JWKS and read pumperId / accountId from it.
 *
 * Step 3 differs in one detail: tconnectsync lets requests follow every redirect and reads the code
 * from the final URL, which also loads the SSO callback page. This client follows redirects itself
 * and stops at the first Location under redirect_uri, so the callback page is never fetched.
 *
 * Cookies live in a CookieManager owned by this instance, never the process-wide CookieHandler.
 */
internal class TandemSourceLoginClient(
    private val endpoints: TandemSourceEndpoints,
    private val clock: () -> Long,
) {
    private val gson = Gson()
    private val random = SecureRandom()

    fun signIn(email: String, password: String): TandemSourceToken {
        val http = Session()

        http.request("GET", endpoints.loginPageUrl)

        val login = http.request(
            "POST", endpoints.loginApiUrl,
            body = gson.toJson(mapOf("username" to email, "password" to password)),
            contentType = "application/json",
            referer = endpoints.loginPageUrl,
        )
        checkLogin(login)

        val codeVerifier = base64Url(ByteArray(64).also { random.nextBytes(it) })
        val codeChallenge = base64Url(MessageDigest.getInstance("SHA-256").digest(codeVerifier.toByteArray(Charsets.US_ASCII)))
        val code = authorize(http, codeChallenge)

        val tokenResponse = http.request(
            "POST", endpoints.tokenEndpoint,
            body = formEncode(
                "grant_type" to "authorization_code",
                "client_id" to endpoints.clientId,
                "code" to code,
                "redirect_uri" to endpoints.redirectUri,
                "code_verifier" to codeVerifier,
            ),
            contentType = "application/x-www-form-urlencoded",
        )
        if (tokenResponse.code / 100 != 2) {
            throw TandemSourceAuthException.UnexpectedResponse("Token exchange failed", tokenResponse.code)
        }
        val tokens = parseObject(tokenResponse, "token response")
        val accessToken = tokens.string("access_token")
            ?: throw TandemSourceAuthException.UnexpectedResponse("Missing access_token in token response", tokenResponse.code)
        val idToken = tokens.string("id_token")
            ?: throw TandemSourceAuthException.UnexpectedResponse("Missing id_token in token response", tokenResponse.code)
        val expiresIn = tokens.get("expires_in")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong
            ?: throw TandemSourceAuthException.UnexpectedResponse("Missing expires_in in token response", tokenResponse.code)
        val issuedAt = clock()

        val jwks = http.request("GET", endpoints.jwksUrl)
        if (jwks.code / 100 != 2) {
            throw TandemSourceAuthException.UnexpectedResponse("Could not fetch JWKS", jwks.code)
        }
        val claims = try {
            TandemSourceIdToken.verify(idToken, jwks.body, endpoints.issuer, endpoints.clientId, issuedAt)
        } catch (e: TandemSourceAuthException) {
            throw e
        } catch (e: Exception) {
            throw TandemSourceAuthException.UnexpectedResponse("Could not verify id_token", cause = e)
        }

        Timber.i("Signed in to Tandem Source; access token expires in ${expiresIn}s")
        return TandemSourceToken(
            accessToken = accessToken,
            expiresAtMillis = issuedAt + expiresIn * 1000,
            pumperId = claims.pumperId,
            accountId = claims.accountId,
        )
    }

    private fun checkLogin(response: Response) {
        // theory: tconnectsync treats any non-200 or non-SUCCESS status as one generic error, so how
        // Tandem reports a wrong password is not pinned down. A 4xx, or a 200 whose status is not
        // SUCCESS, is read as rejected credentials; 5xx and unparseable bodies are unexpected.
        if (response.code in 400..499) {
            throw TandemSourceAuthException.InvalidCredentials("Tandem Source rejected the email or password (HTTP ${response.code})")
        }
        if (response.code != 200) {
            throw TandemSourceAuthException.UnexpectedResponse("Login API returned an error", response.code)
        }
        val status = parseObject(response, "login response").string("status")
        if (status != "SUCCESS") {
            throw TandemSourceAuthException.InvalidCredentials("Tandem Source login status was $status")
        }
    }

    private fun authorize(http: Session, codeChallenge: String): String {
        var url = endpoints.authorizationEndpoint + "?" + formEncode(
            "client_id" to endpoints.clientId,
            "response_type" to "code",
            "scope" to "openid profile email",
            "redirect_uri" to endpoints.redirectUri,
            "code_challenge" to codeChallenge,
            "code_challenge_method" to "S256",
        )
        repeat(MAX_REDIRECTS) {
            val response = http.request("GET", url, referer = endpoints.loginPageUrl)
            if (response.code !in 300..399) {
                throw TandemSourceAuthException.UnexpectedResponse("Authorize did not redirect to the callback with a code", response.code)
            }
            val location = response.location
                ?: throw TandemSourceAuthException.UnexpectedResponse("Authorize redirect has no Location", response.code)
            url = try {
                URL(URL(url), location).toString()
            } catch (e: IOException) {
                throw TandemSourceAuthException.UnexpectedResponse("Malformed authorize redirect", response.code, e)
            }
            if (url.startsWith(endpoints.redirectUri)) {
                val query = parseQuery(URL(url).query)
                return query["code"] ?: throw TandemSourceAuthException.UnexpectedResponse(
                    "No code in authorize callback (error=${query["error"]})", response.code
                )
            }
        }
        throw TandemSourceAuthException.UnexpectedResponse("Too many redirects during authorize")
    }

    private fun parseObject(response: Response, what: String): JsonObject =
        try {
            JsonParser.parseString(response.body).asJsonObject
        } catch (e: RuntimeException) {
            throw TandemSourceAuthException.UnexpectedResponse("Malformed $what", response.code, e)
        }

    private fun JsonObject.string(key: String): String? = get(key)?.takeIf { it.isJsonPrimitive }?.asString

    private class Response(val code: Int, val body: String, val location: String?)

    /** A cookie-carrying HTTP session that never follows redirects on its own. */
    private class Session {
        private val cookies = CookieManager()

        fun request(
            method: String,
            url: String,
            body: String? = null,
            contentType: String? = null,
            referer: String? = null,
        ): Response {
            val uri = try {
                URI(url)
            } catch (e: URISyntaxException) {
                throw TandemSourceAuthException.UnexpectedResponse("Malformed URL in sign-in flow", cause = e)
            }
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                try {
                    connection.requestMethod = method
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = TIMEOUT_MILLIS
                    connection.readTimeout = TIMEOUT_MILLIS
                    connection.setRequestProperty("User-Agent", USER_AGENT)
                    referer?.let { connection.setRequestProperty("Referer", it) }
                    cookies.get(uri, emptyMap())["Cookie"]?.takeIf { it.isNotEmpty() }?.let {
                        connection.setRequestProperty("Cookie", it.joinToString("; "))
                    }
                    if (body != null) {
                        connection.doOutput = true
                        contentType?.let { connection.setRequestProperty("Content-Type", it) }
                        OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { it.write(body) }
                    }

                    val code = connection.responseCode
                    cookies.put(uri, connection.headerFields)
                    val responseBody = readBody(if (code >= 400) connection.errorStream else connection.inputStream)
                    return Response(code, responseBody, connection.getHeaderField("Location"))
                } finally {
                    connection.disconnect()
                }
            } catch (e: IOException) {
                throw TandemSourceAuthException.Network(e)
            }
        }

        private fun readBody(stream: InputStream?): String =
            stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } } ?: ""
    }

    companion object {
        private const val MAX_REDIRECTS = 10
        private const val TIMEOUT_MILLIS = 30000

        // tconnectsync picks a random browser user agent from a fixed list (common.py USER_AGENTS);
        // this is one entry from that list.
        private const val USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/102.0.0.0 Safari/537.36"

        private fun base64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        private fun formEncode(vararg params: Pair<String, String>): String =
            params.joinToString("&") { (k, v) -> "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}" }

        private fun parseQuery(rawQuery: String?): Map<String, String> =
            rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }.associate {
                val i = it.indexOf('=')
                if (i < 0) URLDecoder.decode(it, "UTF-8") to ""
                else URLDecoder.decode(it.substring(0, i), "UTF-8") to URLDecoder.decode(it.substring(i + 1), "UTF-8")
            }
    }
}
