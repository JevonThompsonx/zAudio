package com.jsquared.zaudio.ui.screens

import com.jsquared.zaudio.data.auth.AuthType
import com.jsquared.zaudio.data.auth.ServerAccount
import org.junit.Assert.assertEquals
import org.junit.Test

class AccountsLogicTest {
    private fun account(accessToken: String?) = ServerAccount(
        id = "u1",
        name = "Home",
        baseUrl = "http://192.168.1.20:13378",
        username = "ada",
        authType = AuthType.PASSWORD,
        accessToken = accessToken,
    )

    @Test
    fun theActiveAccountSaysSo() {
        assertEquals("Active", accountStatus(account("token"), isActive = true))
    }

    @Test
    fun aSavedButInactiveAccountSaysItIsSignedIn() {
        assertEquals("Signed in", accountStatus(account("token"), isActive = false))
    }

    @Test
    fun anAccountWithoutTokensAsksForSignInEvenWhenActive() {
        assertEquals("Sign in again to use this server", accountStatus(account(null), isActive = true))
    }
}
