package com.seyro.vpn
import org.junit.Test
import org.junit.Assert.*
class VpnProcessEpochTest {
 @Test fun oldProcessCannotPublishOrDetachNewProcess() {
  val guard=VpnProcessEpoch()
  val old=guard.attach()
  assertTrue(guard.accept(old,0))
  val current=guard.attach()
  assertFalse(guard.detach(old))
  assertFalse(guard.accept(old,100))
  assertTrue(guard.accept(current,0))
  assertFalse(guard.accept(current,0))
  assertTrue(guard.accept(current,1))
 }
 @Test fun detachedProcessCannotPublish() {
  val guard=VpnProcessEpoch()
  val epoch=guard.attach()
  assertTrue(guard.detach(epoch))
  assertFalse(guard.accept(epoch,0))
  assertFalse(guard.detach(epoch))
 }
}
