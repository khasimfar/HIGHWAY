package com.example.camscanner.vendor

import com.example.camscanner.security.NetworkSafetyValidator
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * HTTP client supporting RFC 2617 HTTP Digest and Basic auth strictly for authorized local
 * camera/NVR hosts. Never logs passwords or Authorization headers and never follows redirects.
 */
class HttpDigestClient {

    data class HttpResult(
        val code: Int,
        val body: String,
        val isSuccess: Boolean,
        val serverHeader: String
    )

    fun get(
        url: String,
        expectedHost: String,
        username: String,
        password: String
    ): Result<HttpResult> = runCatching {
        val uri = NetworkSafetyValidator.validateOnvifXAddr(url, expectedHost = expectedHost)
            ?: throw SecurityException("Blocked unsafe or mismatched device URL.")
        require(username.isNotBlank()) { "Authorized username is required." }

        val authenticator = DigestOrBasicAuthenticator(username.trim(), password)
        val client = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .authenticator(authenticator)
            .build()

        val req = Request.Builder().url(uri.toString()).get().build()
        client.newCall(req).execute().use { resp ->
            HttpResult(
                code = resp.code,
                body = resp.body?.string().orEmpty().take(131_072),
                isSuccess = resp.isSuccessful,
                serverHeader = resp.header("Server").orEmpty()
            )
        }
    }

    private class DigestOrBasicAuthenticator(
        private val user: String,
        private val pass: String
    ) : Authenticator {
        private var attempts = 0

        override fun authenticate(route: Route?, response: Response): Request? {
            if (attempts >= 2) return null
            attempts++
            val challenges = response.headers("WWW-Authenticate")
            val digestChallenge = challenges.firstOrNull { it.startsWith("Digest ", ignoreCase = true) }
            if (digestChallenge != null) {
                val params = parseDigestParams(digestChallenge.substringAfter(' '))
                val realm = params["realm"] ?: return null
                val nonce = params["nonce"] ?: return null
                val qop = params["qop"]?.split(',')?.map { it.trim() }?.firstOrNull { it == "auth" }
                val opaque = params["opaque"]
                val method = response.request.method
                val path = response.request.url.encodedPath + (response.request.url.encodedQuery?.let { "?$it" } ?: "")
                val ha1 = md5("$user:$realm:$pass")
                val ha2 = md5("$method:$path")
                val cnonce = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
                val nc = "00000001"
                val digestResp = if (qop != null) {
                    md5("$ha1:$nonce:$nc:$cnonce:$qop:$ha2")
                } else {
                    md5("$ha1:$nonce:$ha2")
                }
                val header = buildString {
                    append("Digest username=\"$user\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$path\", ")
                    if (qop != null) append("qop=$qop, nc=$nc, cnonce=\"$cnonce\", ")
                    append("response=\"$digestResp\"")
                    if (!opaque.isNullOrBlank()) append(", opaque=\"$opaque\"")
                }
                return response.request.newBuilder().header("Authorization", header).build()
            }
            val basicChallenge = challenges.firstOrNull { it.startsWith("Basic", ignoreCase = true) }
            if (basicChallenge != null) {
                return response.request.newBuilder()
                    .header("Authorization", Credentials.basic(user, pass))
                    .build()
            }
            return null
        }

        private fun parseDigestParams(raw: String): Map<String, String> {
            val map = LinkedHashMap<String, String>()
            val regex = Regex("([a-zA-Z0-9_-]+)=(?:\"([^\"]*)\"|([^,\\s]+))")
            regex.findAll(raw).forEach { m ->
                val key = m.groupValues[1].lowercase()
                val valStr = m.groupValues[2].ifEmpty { m.groupValues[3] }
                map[key] = valStr
            }
            return map
        }

        private fun md5(input: String): String {
            val md = MessageDigest.getInstance("MD5")
            return md.digest(input.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        }
    }
}
