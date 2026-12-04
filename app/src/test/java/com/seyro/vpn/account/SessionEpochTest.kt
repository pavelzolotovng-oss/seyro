package com.seyro.vpn.account
import org.junit.Test
import org.junit.Assert.*
class SessionEpochTest {
 @Test fun oldResponseRejected() {
  val epoch=SessionEpoch()
  val old=epoch.capture()
  epoch.invalidate()
  assertFalse(epoch.applyIfCurrent(old){fail("stale response applied")})
 }
 @Test fun currentResponseAccepted() {
  val epoch=SessionEpoch()
  var applied=false
  assertTrue(epoch.applyIfCurrent(epoch.capture()){applied=true})
  assertTrue(applied)
 }
}
