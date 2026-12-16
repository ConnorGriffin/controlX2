package com.jwoglom.controlx2.sync.tandemsource.api

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import timber.log.Timber
import java.math.BigInteger
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.Base64

/**
 * Verifies the OIDC id_token returned at sign-in and reads the Tandem identity claims from it.
 *
 * Ported from TandemSourceApi.extract_jwt in jwoglom/tconnectsync tconnectsync/api/tandemsource.py
 * at commit 96627162f7344f058e02e77bbb4461e6df5f2336: RS256 signature against the issuer's JWKS,
 * issuer check, exp/nbf/iat with 60 s leeway, and an audience mismatch that only warns (tconnectsync
 * retries the decode with verify_aud off).
 */
internal object TandemSourceIdToken {
    private const val LEEWAY_SECONDS = 60L

    data class Claims(val pumperId: String, val accountId: String)

    fun verify(idToken: String, jwksJson: String, issuer: String, clientId: String, nowMillis: Long): Claims {
        val parts = idToken.split('.')
        if (parts.size != 3) throw unexpected("id_token is not a JWT")

        val header = decodeJsonPart(parts[0], "header")
        val alg = header.string("alg")
        if (alg != "RS256") throw unexpected("id_token alg is $alg, expected RS256")
        val kid = header.string("kid") ?: throw unexpected("id_token header has no kid")

        val jwk = parseJson(jwksJson, "JWKS").getAsJsonArray("keys")
            ?.map { it.asJsonObject }
            ?.firstOrNull { it.string("kid") == kid }
            ?: throw unexpected("Public key not found for JWT: $kid")
        val n = jwk.string("n") ?: throw unexpected("JWK $kid has no modulus")
        val e = jwk.string("e") ?: throw unexpected("JWK $kid has no exponent")
        val publicKey = KeyFactory.getInstance("RSA").generatePublic(
            RSAPublicKeySpec(BigInteger(1, base64Url(n)), BigInteger(1, base64Url(e)))
        )

        val verifier = Signature.getInstance("SHA256withRSA")
        verifier.initVerify(publicKey)
        verifier.update("${parts[0]}.${parts[1]}".toByteArray(Charsets.US_ASCII))
        if (!verifier.verify(base64Url(parts[2]))) throw unexpected("id_token signature does not verify")

        val claims = decodeJsonPart(parts[1], "payload")
        if (claims.string("iss") != issuer) throw unexpected("id_token issuer is ${claims.string("iss")}, expected $issuer")

        val now = nowMillis / 1000
        val exp = claims.long("exp") ?: throw unexpected("id_token has no exp")
        if (now > exp + LEEWAY_SECONDS) throw unexpected("id_token has expired")
        claims.long("nbf")?.let { if (now < it - LEEWAY_SECONDS) throw unexpected("id_token is not yet valid") }
        claims.long("iat")?.let { if (now < it - LEEWAY_SECONDS) throw unexpected("id_token was issued in the future") }

        if (!audienceMatches(claims, clientId)) {
            Timber.w("Tandem Source id_token audience did not match client_id $clientId; continuing without audience check")
        }

        return Claims(
            pumperId = claims.string("pumperId") ?: throw unexpected("id_token has no pumperId claim"),
            accountId = claims.string("accountId") ?: throw unexpected("id_token has no accountId claim"),
        )
    }

    private fun audienceMatches(claims: JsonObject, clientId: String): Boolean {
        val aud = claims.get("aud") ?: return false
        val values = if (aud.isJsonArray) aud.asJsonArray.toList() else listOf(aud)
        return values.any { it.isJsonPrimitive && it.asString == clientId }
    }

    private fun decodeJsonPart(part: String, what: String): JsonObject =
        parseJson(String(base64Url(part), Charsets.UTF_8), "id_token $what")

    private fun parseJson(text: String, what: String): JsonObject =
        try {
            JsonParser.parseString(text).asJsonObject
        } catch (e: RuntimeException) {
            throw TandemSourceAuthException.UnexpectedResponse("Malformed $what", cause = e)
        }

    private fun base64Url(value: String): ByteArray =
        try {
            Base64.getUrlDecoder().decode(value)
        } catch (e: IllegalArgumentException) {
            throw TandemSourceAuthException.UnexpectedResponse("Malformed base64url in id_token or JWKS", cause = e)
        }

    private fun JsonObject.string(key: String): String? = get(key)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonObject.long(key: String): Long? = get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong

    private fun unexpected(message: String) = TandemSourceAuthException.UnexpectedResponse(message)
}
