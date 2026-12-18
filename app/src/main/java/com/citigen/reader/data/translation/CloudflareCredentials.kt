package com.citigen.reader.data.translation

/**
 * Cloudflare's REST API expects the 32-character account id from the
 * dashboard URL. An email or an API token pasted there produces an opaque
 * HTTP 404 ("Could not route to /client/v4/accounts/..."), so validate it
 * before building the endpoint.
 */
object CloudflareCredentials {
    private val ACCOUNT_ID = Regex("^[0-9a-fA-F]{32}$")

    const val INVALID_MESSAGE =
        "The Cloudflare account ID is invalid. Copy the 32-character id from the " +
            "Cloudflare dashboard URL, not your email or API token."

    fun isValid(raw: String): Boolean = ACCOUNT_ID.matches(raw.trim())

    /** A 401/403 from Cloudflare almost always means a token or permission problem. */
    fun authMessage(code: Int): String =
        "Cloudflare rejected the credentials ($code). Create an API token with the " +
            "Workers AI permission and make sure the account ID belongs to that account."
}
