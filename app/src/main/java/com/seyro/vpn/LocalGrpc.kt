package com.seyro.vpn

import android.net.LocalSocket
import android.net.LocalSocketAddress
import io.grpc.okhttp.OkHttpChannelBuilder
import java.net.Socket
import java.net.SocketAddress
import java.net.InetAddress
import javax.net.SocketFactory

/** gRPC HTTP/2 over an app-private filesystem Unix socket, never TCP. */
internal object LocalGrpc {
    fun channel(path: String) = OkHttpChannelBuilder.forAddress("localhost", 1)
        .socketFactory(UnixFactory(path)).usePlaintext().build()

    class OwnedChannel(path: String) : AutoCloseable {
        private val factory = UnixFactory(path)
        private val callbacks = java.util.concurrent.Executors.newCachedThreadPool { task ->
            Thread(task, "seyro-grpc-callback")
        }
        private val transport = java.util.concurrent.Executors.newCachedThreadPool { task ->
            Thread(task, "seyro-grpc-transport")
        }
        val channel = OkHttpChannelBuilder.forAddress("localhost", 1)
            .executor(callbacks).transportExecutor(transport)
            .socketFactory(factory).usePlaintext().build()
        override fun close() {
            try {
                try {
                    factory.close()
                } finally {
                    channel.shutdownNow()
                    check(channel.awaitTermination(3, java.util.concurrent.TimeUnit.SECONDS)) {
                        "Local gRPC channel did not terminate"
                    }
                }
            } finally {
                callbacks.shutdownNow()
                transport.shutdownNow()
                val callbacksStopped = callbacks.awaitTermination(3, java.util.concurrent.TimeUnit.SECONDS)
                val transportStopped = transport.awaitTermination(3, java.util.concurrent.TimeUnit.SECONDS)
                check(callbacksStopped && transportStopped) { "Local gRPC executors did not terminate" }
            }
        }
    }

    internal class UnixFactory(private val path: String, private val namespace: LocalSocketAddress.Namespace = LocalSocketAddress.Namespace.FILESYSTEM) : SocketFactory(), AutoCloseable {
        private val sockets = mutableSetOf<UnixSocket>()
        private var closed = false
        @Synchronized override fun createSocket(): Socket {
            if (closed) throw java.net.SocketException("Unix socket factory closed")
            return UnixSocket(path, namespace) { socket -> synchronized(this) { sockets.remove(socket) } }
                .also { sockets.add(it) }
        }
        override fun close() {
            val snapshot = synchronized(this) {
                closed = true
                sockets.toList()
            }
            var failure: Throwable? = null
            snapshot.forEach { socket ->
                try { socket.close() } catch (e: Throwable) {
                    if (failure == null) failure = e else failure?.addSuppressed(e)
                }
            }
            failure?.let { throw it }
        }
        override fun createSocket(host: String, port: Int): Socket = createSocket().apply { connect(java.net.InetSocketAddress(host, port)) }
        override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int): Socket = createSocket(host, port)
        override fun createSocket(host: InetAddress, port: Int): Socket = createSocket(host.hostAddress ?: "localhost", port)
        override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket = createSocket(host, port)
    }

    private class UnixSocket(private val path: String, private val namespace: LocalSocketAddress.Namespace, private val onClosed: (UnixSocket) -> Unit) : Socket() {
        private val local = LocalSocket()
        @Volatile private var closed = false
        override fun connect(endpoint: SocketAddress?) = connect(endpoint, 0)
        @Synchronized override fun connect(endpoint: SocketAddress?, timeout: Int) {
            if (closed) throw java.net.SocketException("Unix socket closed")
            try {
                local.connect(LocalSocketAddress(path, namespace))
            } catch (failure: Throwable) {
                runCatching { close() }
                throw failure
            }
        }
        override fun getInputStream() = local.inputStream
        override fun getOutputStream() = local.outputStream
        override fun setTcpNoDelay(on: Boolean) {}
        override fun setKeepAlive(on: Boolean) {}
        override fun setSoTimeout(timeout: Int) { local.soTimeout = timeout }
        override fun getSoTimeout() = local.soTimeout
        override fun isConnected() = local.isConnected && !closed
        override fun isClosed() = closed
        override fun getRemoteSocketAddress(): SocketAddress = java.net.InetSocketAddress.createUnresolved("localhost", 1)
        override fun getLocalSocketAddress(): SocketAddress = java.net.InetSocketAddress.createUnresolved("localhost", 0)
        override fun shutdownInput() { local.shutdownInput() }
        override fun shutdownOutput() { local.shutdownOutput() }
        @Synchronized override fun close() { if (!closed) { closed = true; try {
            runCatching { local.shutdownInput() }
            runCatching { local.shutdownOutput() }
            local.close()
        } finally { try { super.close() } finally { onClosed(this) } } } }
    }
}
