package com.seyro.vpn

import com.google.protobuf.CodedOutputStream
import io.grpc.CallOptions
import io.grpc.MethodDescriptor
import io.grpc.okhttp.OkHttpChannelBuilder
import io.grpc.stub.ClientCalls
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

object HotRouting {
 private fun encode(block: CodedOutputStream.() -> Unit): ByteArray {
  val bytes = ByteArrayOutputStream()
  CodedOutputStream.newInstance(bytes).apply { block(); flush() }
  return bytes.toByteArray()
 }
 internal fun request(ru: Boolean, lan: Boolean): ByteArray {
  val config = encode {
   writeEnum(1, 2)
   fun ipRule(code: String, tag: String): ByteArray = encode {
    writeString(1, "direct")
    writeString(19, tag)
    writeByteArray(10, encode { writeByteArray(1, encode { writeString(1, "geoip.dat"); writeString(2, code) }) })
   }
   if (lan) writeByteArray(2, ipRule("PRIVATE", "seyro-lan"))
   if (ru) {
    writeByteArray(2, encode {
     writeString(1, "direct")
     writeString(19, "seyro-ru-domain")
     for (domain in listOf("ru", "рф", "xn--p1ai")) {
      writeByteArray(2, encode { writeByteArray(2, encode { writeEnum(1, 2); writeString(2, domain) }) })
     }
     writeByteArray(2, encode { writeByteArray(1, encode { writeString(1, "geosite.dat"); writeString(2, "CATEGORY-RU") }) })
    })
    writeByteArray(2, ipRule("RU", "seyro-ru-ip"))
   }
  }
  return encode {
   writeByteArray(1, encode { writeString(1, "xray.app.router.Config"); writeByteArray(2, config) })
   writeBool(2, false)
  }
 }
 private val codec = object : MethodDescriptor.Marshaller<ByteArray> {
  override fun stream(value: ByteArray): InputStream = ByteArrayInputStream(value)
  override fun parse(stream: InputStream): ByteArray = stream.readBytes()
 }
 private val method = MethodDescriptor.newBuilder<ByteArray, ByteArray>()
  .setType(MethodDescriptor.MethodType.UNARY)
  .setFullMethodName("xray.app.router.command.RoutingService/AddRule")
  .setRequestMarshaller(codec).setResponseMarshaller(codec).build()
 fun apply(port: Int, ru: Boolean, lan: Boolean) {
  val channel = OkHttpChannelBuilder.forAddress("127.0.0.1", port).usePlaintext().build()
  try {
   ClientCalls.blockingUnaryCall(channel, method, CallOptions.DEFAULT.withDeadlineAfter(8, TimeUnit.SECONDS), request(ru, lan))
  } finally { channel.shutdownNow() }
 }
}
