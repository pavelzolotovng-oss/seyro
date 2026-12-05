package com.seyro.vpn.account

import org.junit.Assert.*
import org.junit.Test

class AccountStateFlowTest {
    @Test fun publishesServerConfirmedProfileAndLogout() {
        val session = AccountSession()
        assertEquals(AccountState.SignedOut, session.stateFlow.value)
        val request = session.begin()
        assertEquals(AccountState.Loading, session.stateFlow.value)
        val profile = AccountState.SignedIn("Test", "Trial", null)
        assertTrue(session.complete(request, profile))
        assertEquals(profile, session.stateFlow.value)
        session.logout()
        assertEquals(AccountState.SignedOut, session.stateFlow.value)
        assertFalse(session.complete(request, profile))
        assertEquals(AccountState.SignedOut, session.stateFlow.value)
    }

    @Test fun staleFailureCannotReplaceNewRequest() {
        val session = AccountSession()
        val old = session.begin()
        val current = session.begin()
        assertFalse(session.fail(old))
        assertEquals(AccountState.Loading, session.stateFlow.value)
        assertTrue(session.fail(current))
        assertTrue(session.stateFlow.value is AccountState.Failure)
    }
}
