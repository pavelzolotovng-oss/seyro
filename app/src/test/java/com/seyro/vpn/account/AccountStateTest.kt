package com.seyro.vpn.account
import org.junit.Test
import org.junit.Assert.*
class AccountStateTest {
 @Test fun signedOutIsNotAuthenticated() { assertFalse((AccountState.SignedOut as AccountState) is AccountState.SignedIn) }
 @Test fun tariffDetails() { val state = AccountState.SignedIn("Test","Trial",null); assertEquals("Trial",state.tariff); assertNull(state.expiresAt) }
}
