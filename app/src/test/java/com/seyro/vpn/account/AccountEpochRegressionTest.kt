package com.seyro.vpn.account
import org.junit.Test
import org.junit.Assert.*
class AccountEpochRegressionTest {
 @Test fun staleLoginCannotReplaceNewSession() {
  val session=AccountSession()
  val old=session.begin()
  session.logout()
  val current=session.begin()
  assertFalse(session.fail(old))
  assertFalse(session.complete(old, AccountState.SignedIn("old","old",null)))
  assertTrue(session.complete(current, AccountState.SignedIn("new","new",null)))
  assertEquals("new",(session.state as AccountState.SignedIn).displayName)
 }
}
