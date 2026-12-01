package com.seyro.vpn

import com.google.protobuf.CodedInputStream
import com.google.protobuf.CodedOutputStream
import io.grpc.MethodDescriptor
import io.grpc.CallOptions
import io.grpc.stub.ClientCalls
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow

object TrafficStats {
 data class Speed(val down: Double, val up: Double)
 val speed = MutableStateFlow<Speed?>(null)
 private val codec = object : MethodDescriptor.Marshaller<ByteArray> {
  override fun stream(value: ByteArray): InputStream = ByteArrayInputStream(value)
  override fun parse(stream: InputStream): ByteArray = stream.readBytes()
 }
 private val method = MethodDescriptor.newBuilder<ByteArray, ByteArray>()
  .setType(MethodDescriptor.MethodType.UNARY)
  .setFullMethodName("xray.app.stats.command.StatsService/QueryStats")
  .setRequestMarshaller(codec).setResponseMarshaller(codec).build()
 class Sampler(port: String) : AutoCloseable {
  private val channel = LocalGrpc.channel(port)
  private var previous: Pair<Long, Long>? = null
  private var time = 0L
  fun sample(): Speed? {
   val bytes = ByteArrayOutputStream()
   val output = CodedOutputStream.newInstance(bytes)
   output.writeString(1, "outbound>>>proxy>>>traffic>>>")
   output.flush()
   val response = ClientCalls.blockingUnaryCall(channel, method, CallOptions.DEFAULT.withDeadlineAfter(800, TimeUnit.MILLISECONDS), bytes.toByteArray())
   val input = CodedInputStream.newInstance(response)
   var down = 0L
   var up = 0L
   while (!input.isAtEnd) {
    val tag = input.readTag()
    if (tag != 10) { if (!input.skipField(tag)) break; continue }
    val stat = CodedInputStream.newInstance(input.readByteArray())
    var name = ""
    var value = 0L
    while (!stat.isAtEnd) {
     when (val field = stat.readTag()) {
      10 -> name = stat.readString()
      16 -> value = stat.readInt64()
      else -> if (!stat.skipField(field)) break
     }
    }
    when (name) {
     "outbound>>>proxy>>>traffic>>>downlink" -> down = value
     "outbound>>>proxy>>>traffic>>>uplink" -> up = value
    }
   }
   val now = android.os.SystemClock.elapsedRealtime()
   val old = previous
   val elapsed = now - time
   previous = down to up
   time = now
   if (old == null || elapsed <= 0 || down < old.first || up < old.second) return null
   return Speed((down - old.first) * 0.008 / elapsed, (up - old.second) * 0.008 / elapsed)
  }
  override fun close() {
   channel.shutdownNow()
   check(channel.awaitTermination(3, TimeUnit.SECONDS)) { "Statistics gRPC channel did not terminate" }
  }
 }
}
