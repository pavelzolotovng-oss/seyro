package com.seyro.vpn

import org.junit.Assert.assertEquals
import org.junit.Test

class CellularRadioTest {
 @Test fun generations() {
  for (type in listOf(1,2,4,7,11,16)) assertEquals("2G", radioLabel(type))
  for (type in listOf(3,5,6,8,9,10,12,14,15,17)) assertEquals("3G", radioLabel(type))
  for (type in listOf(13,19)) assertEquals("4G/LTE", radioLabel(type))
  assertEquals("5G", radioLabel(20))
 }
 @Test fun displayOverrides() {
  for (overrideType in listOf(3,4,5)) assertEquals("5G", radioLabel(13, overrideType))
  for (overrideType in listOf(0,1,2,99)) assertEquals("4G/LTE", radioLabel(13, overrideType))
  assertEquals("3G", radioLabel(3,3))
 }
 @Test fun unknownDoesNotGuess() {
  for (type in listOf(-1,0,18,99)) assertEquals("Сотовая сеть", radioLabel(type,3))
 }
}
