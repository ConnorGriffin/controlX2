package com.jwoglom.controlx2.sync.tandemsource

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.jwoglom.controlx2.sync.tandemsource.api.TandemSourceAuthException
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.ServerSocket
import java.net.URLEncoder
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Exercises the Tandem Source sign-in against an in-process fake of Tandem's login, authorize, token
 * and JWKS endpoints. Every credential, token and id here is a manufactured fixture.
 */
class TandemSourceAuthTest {

    private val gson = Gson()
    private val b64 = Base64.getUrlEncoder().withoutPadding()

    private var nowMillis = 1_700_000_000_000L
    private val clock = { nowMillis }

    private lateinit var server: FakeTandem
    private lateinit var endpoints: TandemSourceEndpoints

    inner class FakeTandem : NanoHTTPD("127.0.0.1", 0) {
        val keyPair: KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val paths = CopyOnWriteArrayList<String>()
        var loginCount = 0
        var issued = 0
        var expiresIn = 1800L
        var loginResponse: Pair<Response.IStatus, String>? = null
        var tokenResponseOverride: String? = null
        var idTokenIssuer: String? = null
        private val challenges = HashMap<String, String>()

        val base get() = "http://127.0.0.1:$listeningPort"

        override fun serve(session: IHTTPSession): Response {
            paths.add("${session.method} ${session.uri}")
            val files = HashMap<String, String>()
            if (session.method == Method.POST) session.parseBody(files)

            return when (session.uri) {
                "/sso/" -> newFixedLengthResponse(Response.Status.OK, "text/html", "<html></html>")
                "/accounts/api/login" -> login(files["postData"].orEmpty())
                "/accounts/api/connect/authorize" -> authorize(session)
                "/accounts/api/connect/authorize/callback-hop" -> redirect(session.flatParams()["to"]!!)
                "/accounts/api/connect/token" -> token(session)
                "/accounts/api/jwks" -> json(gson.toJson(mapOf("keys" to listOf(jwk()))))
                else -> newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "not found")
            }
        }

        private fun login(body: String): Response {
            loginCount++
            loginResponse?.let { (status, text) -> return newFixedLengthResponse(status, "application/json", text) }
            val creds = JsonParser.parseString(body).asJsonObject
            if (creds["username"].asString != EMAIL || creds["password"].asString != PASSWORD) {
                return newFixedLengthResponse(Response.Status.UNAUTHORIZED, "application/json", """{"status":"FAILED"}""")
            }
            return json("""{"redirectUrl":"/","status":"SUCCESS"}""").apply {
                addHeader("Set-Cookie", "fixture_session=session-$loginCount; Path=/")
            }
        }

        private fun authorize(session: IHTTPSession): Response {
            val p = session.flatParams()
            val signedIn = session.cookies.read("fixture_session") != null
            if (!signedIn || p["client_id"] != CLIENT_ID || p["code_challenge_method"] != "S256" ||
                p["scope"] != "openid profile email" || p["response_type"] != "code"
            ) {
                return newFixedLengthResponse(Response.Status.OK, "text/html", "<html>login form</html>")
            }
            val code = "fixture-code-$loginCount"
            challenges[code] = p["code_challenge"]!!
            // One hop inside the identity provider, then out to the callback, as an IdP would.
            val callback = "${p["redirect_uri"]}?code=${URLEncoder.encode(code, "UTF-8")}&state="
            return redirect("/accounts/api/connect/authorize/callback-hop?to=" + URLEncoder.encode(callback, "UTF-8"))
        }

        private fun token(session: IHTTPSession): Response {
            tokenResponseOverride?.let { return json(it) }
            val p = session.flatParams()
            val challenge = challenges.remove(p["code"])
            val verifier = p["code_verifier"].orEmpty()
            val expected = b64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
            if (challenge == null || challenge != expected || p["grant_type"] != "authorization_code" || p["client_id"] != CLIENT_ID) {
                return newFixedLengthResponse(Response.Status.BAD_REQUEST, "application/json", """{"error":"invalid_grant"}""")
            }
            issued++
            return json(
                gson.toJson(
                    mapOf(
                        "access_token" to "fixture-access-token-$issued",
                        "id_token" to idToken(),
                        "expires_in" to expiresIn,
                        "token_type" to "Bearer",
                    )
                )
            )
        }

        fun idToken(): String {
            val now = nowMillis / 1000
            val header = b64.encodeToString("""{"alg":"RS256","kid":"$KID","typ":"JWT"}""".toByteArray())
            val payload = b64.encodeToString(
                gson.toJson(
                    mapOf(
                        "iss" to (idTokenIssuer ?: "$base/accounts/api"),
                        "aud" to CLIENT_ID,
                        "iat" to now, "nbf" to now, "exp" to now + 1800,
                        "amr" to listOf("pwd"),
                        "pumperId" to PUMPER_ID,
                        "accountId" to ACCOUNT_ID,
                    )
                ).toByteArray()
            )
            val sig = Signature.getInstance("SHA256withRSA").apply {
                initSign(keyPair.private)
                update("$header.$payload".toByteArray())
            }.sign()
            return "$header.$payload.${b64.encodeToString(sig)}"
        }

        private fun jwk(): Map<String, String> {
            val pub = keyPair.public as RSAPublicKey
            fun unsigned(n: java.math.BigInteger) = n.toByteArray().let { if (it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it }
            return mapOf("kty" to "RSA", "kid" to KID, "alg" to "RS256", "n" to b64.encodeToString(unsigned(pub.modulus)), "e" to b64.encodeToString(unsigned(pub.publicExponent)))
        }

        private fun IHTTPSession.flatParams() = parameters.mapValues { it.value.first() }

        private fun json(body: String) = newFixedLengthResponse(Response.Status.OK, "application/json", body)

        private fun redirect(location: String) =
            newFixedLengthResponse(Response.Status.REDIRECT, "text/html", "").apply { addHeader("Location", location) }
    }

    @Before
    fun setUp() {
        server = FakeTandem()
        server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
        endpoints = endpointsFor(server.base)
    }

    @After
    fun tearDown() {
        server.stop()
    }

    private fun endpointsFor(base: String) = TandemSourceEndpoints(
        loginPageUrl = "$base/sso/",
        loginApiUrl = "$base/accounts/api/login",
        authorizationEndpoint = "$base/accounts/api/connect/authorize",
        tokenEndpoint = "$base/accounts/api/connect/token",
        jwksUrl = "$base/accounts/api/jwks",
        issuer = "$base/accounts/api",
        clientId = CLIENT_ID,
        redirectUri = "$base/sso/auth/callback",
        sourceUrl = base,
    )

    private fun signIn(password: String = PASSWORD) = runBlocking {
        TandemSourceAuth.signIn(EMAIL, password, endpoints, clock)
    }

    private inline fun <reified T : TandemSourceAuthException> assertSignInFails(password: String = PASSWORD): T {
        try {
            signIn(password)
        } catch (e: TandemSourceAuthException) {
            assertTrue("expected ${T::class.simpleName}, got $e", e is T)
            return e as T
        }
        fail("sign-in should have failed")
        throw AssertionError()
    }

    @Test
    fun signInReturnsBearerTokenAndIdentityClaims() = runBlocking {
        val auth = signIn()
        val token = auth.token()

        assertEquals("fixture-access-token-1", auth.bearerToken())
        assertEquals(PUMPER_ID, token.pumperId)
        assertEquals(ACCOUNT_ID, token.accountId)
        assertEquals(nowMillis + 1800 * 1000, token.expiresAtMillis)
        assertFalse("token must not leak through toString", token.toString().contains("fixture-access-token"))
        assertEquals(
            listOf(
                "GET /sso/",
                "POST /accounts/api/login",
                "GET /accounts/api/connect/authorize",
                "GET /accounts/api/connect/authorize/callback-hop",
                "POST /accounts/api/connect/token",
                "GET /accounts/api/jwks",
            ),
            server.paths,
        )
    }

    @Test
    fun wrongPasswordIsInvalidCredentials() {
        assertSignInFails<TandemSourceAuthException.InvalidCredentials>(password = "wrong-fixture-password")
        assertFalse(server.paths.any { it.contains("connect/token") })
    }

    @Test
    fun loginStatusOtherThanSuccessIsInvalidCredentials() {
        server.loginResponse = NanoHTTPD.Response.Status.OK to """{"status":"FAILED"}"""
        assertSignInFails<TandemSourceAuthException.InvalidCredentials>()
    }

    @Test
    fun serverErrorFromLoginIsUnexpectedResponse() {
        server.loginResponse = NanoHTTPD.Response.Status.INTERNAL_ERROR to "oops"
        val e = assertSignInFails<TandemSourceAuthException.UnexpectedResponse>()
        assertEquals(500, e.statusCode)
    }

    @Test
    fun unreachableHostIsNetworkError() {
        val closedPort = ServerSocket(0).use { it.localPort }
        endpoints = endpointsFor("http://127.0.0.1:$closedPort")
        assertSignInFails<TandemSourceAuthException.Network>()
    }

    @Test
    fun tokenResponseWithoutAccessTokenIsUnexpectedResponse() {
        server.tokenResponseOverride = """{"id_token":"x","expires_in":1800}"""
        assertSignInFails<TandemSourceAuthException.UnexpectedResponse>()
    }

    @Test
    fun idTokenFromWrongIssuerIsRejected() {
        server.idTokenIssuer = "https://issuer.invalid/accounts/api"
        assertSignInFails<TandemSourceAuthException.UnexpectedResponse>()
    }

    @Test
    fun idTokenSignedByAnotherKeyIsRejected() {
        val other = FakeTandem()
        val forged = other.idToken()
        server.tokenResponseOverride = gson.toJson(mapOf("access_token" to "a", "id_token" to forged, "expires_in" to 1800))
        val e = assertSignInFails<TandemSourceAuthException.UnexpectedResponse>()
        assertTrue(e.message!!.contains("signature"))
    }

    @Test
    fun tokenIsReusedUntilFiveMinutesBeforeExpiryThenSignsInAgain() = runBlocking {
        val auth = signIn()
        assertEquals("fixture-access-token-1", auth.bearerToken())

        nowMillis += (1800 - 301) * 1000L
        assertEquals("fixture-access-token-1", auth.bearerToken())
        assertEquals(1, server.loginCount)

        nowMillis += 2 * 1000L
        assertEquals("fixture-access-token-2", auth.bearerToken())
        assertEquals(2, server.loginCount)
        assertEquals(nowMillis + 1800 * 1000, auth.token().expiresAtMillis)
    }

    @Test
    fun invalidateForcesSignInOnNextToken() = runBlocking {
        val auth = signIn()
        auth.invalidate()
        assertEquals("fixture-access-token-2", auth.bearerToken())
        assertEquals(2, server.loginCount)
    }

    @Test
    fun failedReSignInSurfacesErrorAndRetriesNextCall() = runBlocking {
        val auth = signIn()
        nowMillis += 1800 * 1000L
        server.loginResponse = NanoHTTPD.Response.Status.UNAUTHORIZED to """{"status":"FAILED"}"""
        try {
            auth.bearerToken()
            fail("expected InvalidCredentials")
        } catch (e: TandemSourceAuthException.InvalidCredentials) {
        }
        server.loginResponse = null
        assertEquals("fixture-access-token-2", auth.bearerToken())
    }

    private companion object {
        const val EMAIL = "fixture.user@example.invalid"
        const val PASSWORD = "fixture-password"
        const val CLIENT_ID = "fixture-client-id"
        const val KID = "fixture-kid"
        const val PUMPER_ID = "00000000-0000-4000-8000-000000000001"
        const val ACCOUNT_ID = "00000000-0000-4000-8000-000000000002"
    }
}
