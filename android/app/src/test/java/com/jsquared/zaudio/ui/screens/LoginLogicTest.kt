package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.data.api.ApiException
import com.jsquared.zaudio.data.api.ServerStatus
import com.jsquared.zaudio.data.auth.AuthType
import com.jsquared.zaudio.data.auth.ServerAccount
import java.net.SocketTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginLogicTest {
    private fun status(vararg methods: String) = ServerStatus(serverVersion = "3.0.1", authMethods = methods.toList())

    @Test
    fun aServerWithLocalLoginOffersPasswordAndTokenOnly() {
        assertEquals(
            listOf(LoginMethod.PASSWORD, LoginMethod.API_TOKEN),
            signInMethods(status("local")),
        )
    }

    @Test
    fun anOpenIdServerAlsoOffersSingleSignOn() {
        assertEquals(
            listOf(LoginMethod.PASSWORD, LoginMethod.SSO, LoginMethod.API_TOKEN),
            signInMethods(status("local", "openid")),
        )
    }

    @Test
    fun aServerThatOnlyUsesOpenIdOffersNoPassword() {
        assertEquals(listOf(LoginMethod.SSO, LoginMethod.API_TOKEN), signInMethods(status("openid")))
    }

    @Test
    fun aServerThatSendsNoMethodListIsTreatedAsLocal() {
        assertEquals(
            listOf(LoginMethod.PASSWORD, LoginMethod.API_TOKEN),
            signInMethods(ServerStatus(serverVersion = "2.0")),
        )
    }

    @Test
    fun plainHttpOutsideTheHomeNetworkGetsAWarning() {
        assertTrue(insecureAddressWarning("http://books.example.com"))
        assertTrue(insecureAddressWarning("http://8.8.8.8:13378"))
    }

    @Test
    fun plainHttpOnTheHomeNetworkOrHttpsGetsNoWarning() {
        assertFalse(insecureAddressWarning("http://192.168.1.20:13378"))
        assertFalse(insecureAddressWarning("http://localhost:13378"))
        assertFalse(insecureAddressWarning("https://books.example.com"))
        assertFalse(insecureAddressWarning(""))
    }

    @Test
    fun aWrongPasswordIsSaidInPlainWords() {
        val message = loginProblem(ApiException.fromCode(401), LoginMethod.PASSWORD)
        assertEquals("The username or password is not right.", message)
    }

    @Test
    fun aRejectedApiTokenIsSaidInPlainWords() {
        val message = loginProblem(ApiException.fromCode(401), LoginMethod.API_TOKEN)
        assertEquals("The server did not accept that API token.", message)
    }

    @Test
    fun aMissingServerIsSaidInPlainWords() {
        val message = loginProblem(
            ApiException.network(java.net.ConnectException("Connection refused")),
            LoginMethod.PASSWORD,
        )
        assertEquals("Could not connect to the server. Check the address and your connection.", message)
    }

    @Test
    fun aTimeoutIsSaidInPlainWords() {
        val message = loginProblem(ApiException.network(SocketTimeoutException("timeout")), LoginMethod.PASSWORD)
        assertEquals("The server took too long to answer. Check your connection and try again.", message)
    }

    @Test
    fun aCertificateProblemNamesTheCertificate() {
        val message = loginProblem(
            ApiException.network(javax.net.ssl.SSLHandshakeException("PKIX path building failed")),
            LoginMethod.PASSWORD,
        )
        assertTrue(message.contains("certificate"))
    }

    @Test
    fun anAddressThatIsNotAWebAddressAsksForAnExample() {
        val message = loginProblem(IllegalArgumentException("Expected URL scheme"), LoginMethod.PASSWORD)
        assertTrue(message.contains("http://"))
    }

    @Test
    fun headersWithABlankNameAreLeftOut() {
        val headers = headersFrom(
            listOf(
                HeaderRow(" CF-Access-Client-Id ", " abc "),
                HeaderRow("  ", "ignored"),
                HeaderRow("", "ignored too"),
            ),
        )
        assertEquals(mapOf("CF-Access-Client-Id" to "abc"), headers)
    }

    @Test
    fun anAccountWithoutAnyTokenNeedsSignInAgain() {
        val account = account(accessToken = null, apiToken = null)
        assertTrue(account.needsSignIn())
    }

    @Test
    fun anAccountWithAnApiTokenOrAccessTokenDoesNotNeedSignIn() {
        assertFalse(account(accessToken = "a", apiToken = null).needsSignIn())
        assertFalse(account(accessToken = null, apiToken = "t").needsSignIn())
    }

    private fun account(accessToken: String?, apiToken: String?) = ServerAccount(
        id = "u1",
        name = "Home",
        baseUrl = "http://192.168.1.20:13378",
        username = "ada",
        authType = AuthType.PASSWORD,
        accessToken = accessToken,
        apiToken = apiToken,
    )
}
