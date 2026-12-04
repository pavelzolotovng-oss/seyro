package com.seyro.vpn.account
import org.junit.Test
import org.junit.Assert.*
import java.util.concurrent.*
class ConcurrentAccountSessionTest {
 @Test fun onlyOneCompletionWins() {
  val pool=Executors.newFixedThreadPool(2)
  try {
   repeat(100) {
    val session=AccountSession()
    val request=session.begin()
    val gate=CyclicBarrier(2)
    val jobs=(1..2).map { i -> pool.submit<Boolean> {
     gate.await(5,TimeUnit.SECONDS)
     session.complete(request,AccountState.SignedIn("user$i","trial",null))
    } }
    assertEquals(1,jobs.count { it.get(5,TimeUnit.SECONDS) })
    assertTrue(session.state is AccountState.SignedIn)
   }
  } finally { pool.shutdownNow(); assertTrue(pool.awaitTermination(5,TimeUnit.SECONDS)) }
 }
}
