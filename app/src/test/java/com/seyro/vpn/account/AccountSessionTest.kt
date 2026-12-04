package com.seyro.vpn.account
import org.junit.Test
import org.junit.Assert.*
class AccountSessionTest {
 @Test fun logoutInvalidatesPendingLogin() {
  val s = AccountSession()
  val request = s.begin()
  s.logout()
  assertFalse(s.complete(request, AccountState.SignedIn("Test","Trial",null)))
  assertEquals(AccountState.SignedOut,s.state)
 }
 @Test fun completionCannotBeReplayed() {
  val s = AccountSession()
  val request = s.begin()
  assertTrue(s.complete(request, AccountState.SignedIn("Test","Trial",null)))
  assertFalse(s.fail(request))
 }
}
