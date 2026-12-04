package com.seyro.vpn.account
import org.junit.Test
import org.junit.Assert.*
class CatalogEpochTest {
 @Test fun newerCatalogWins() {
  val s=AccountSession()
  val old=s.beginCatalog()
  val current=s.beginCatalog()
  val items=listOf(AccountTariff("new","New",true))
  assertTrue(s.completeCatalog(current,items))
  assertFalse(s.completeCatalog(old,emptyList()))
  assertFalse(s.completeCatalog(current,emptyList()))
  assertEquals(items,s.tariffs)
 }
 @Test fun logoutInvalidatesCatalog() {
  val s=AccountSession()
  val request=s.beginCatalog()
  s.logout()
  assertFalse(s.completeCatalog(request,listOf(AccountTariff("old","Old",true))))
  assertTrue(s.tariffs.isEmpty())
 }
}
