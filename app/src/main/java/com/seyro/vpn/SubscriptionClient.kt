package com.seyro.vpn

import java.net.URI
import javax.net.ssl.HttpsURLConnection
import android.util.Base64

object SubscriptionClient {
    private const val LIMIT = 1024 * 1024
    class Failure(val reason: String) : Exception(reason)

    fun validUrl(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme.equals("https", true) &&
            uri.host?.lowercase(java.util.Locale.ROOT) in setOf("sub.seyro.link", "sub.seyro.ru") &&
            uri.userInfo == null && uri.fragment == null &&
            (uri.port == -1 || uri.port == 443) &&
            !uri.rawPath.isNullOrBlank() && uri.rawPath != "/"
    }.getOrDefault(false)

    fun fetch(url: String): List<String> {
        var current = url.trim()
        repeat(6) {
            if (!validUrl(current)) throw Failure("Недопустимый адрес подписки или перенаправления")
            val connection = URI(current).toURL().openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10000
                connection.readTimeout = 15000
                connection.useCaches = false
                connection.setRequestProperty("Accept", "text/plain, application/octet-stream, */*")
                connection.setRequestProperty("User-Agent", "SEYRO-Android/2.0")
                val code = connection.responseCode
                if (code in setOf(301, 302, 303, 307, 308)) {
                    val location = connection.getHeaderField("Location") ?: throw Failure("Пустое перенаправление")
                    current = URI(current).resolve(location).toString()
                    return@repeat
                }
                if (code != 200) throw Failure("Сервер подписки: HTTP $code")
                if (connection.contentLengthLong > LIMIT) throw Failure("Подписка слишком большая")
                val bytes = connection.inputStream.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (output.size() + n > LIMIT) throw Failure("Подписка слишком большая")
                        output.write(buffer, 0, n)
                    }
                    output.toByteArray()
                }
                return parse(bytes.toString(Charsets.UTF_8))
            } finally { connection.disconnect() }
        }
        throw Failure("Слишком много перенаправлений")
    }

    fun parse(body: String): List<String> {
        val raw = body.trim().removePrefix("\uFEFF").trim()
        if (raw.startsWith("<")) throw Failure("Сервер вернул HTML вместо подписки")
        val decoded = if (raw.lineSequence().any { it.trim().startsWith("vless://", true) }) raw else {
            val data = runCatching { Base64.decode(raw, Base64.DEFAULT) }
                .recoverCatching { Base64.decode(raw, Base64.URL_SAFE) }
                .getOrElse { throw Failure("Неизвестный формат подписки") }
            data.toString(Charsets.UTF_8)
        }
        return decoded.lineSequence().map { it.trim().removePrefix("\uFEFF") }.filter { line ->
            runCatching {
                val uri = URI(line.substringBefore('#'))
                uri.scheme.equals("vless", true) && !uri.host.isNullOrBlank() &&
                    uri.port in 1..65535 && !uri.userInfo.isNullOrBlank()
            }.getOrDefault(false)
        }.distinct().take(1000).toList().also {
            if (it.isEmpty()) throw Failure("В подписке нет серверов VLESS")
        }
    }

    fun errorReason(error: Exception): String = when (error) {
        is Failure -> error.reason
        is javax.net.ssl.SSLException -> "Ошибка TLS"
        is java.net.SocketTimeoutException -> "Истекло время ожидания"
        is java.net.UnknownHostException -> "Не удалось разрешить DNS"
        is java.io.IOException -> "Ошибка сетевого соединения"
        else -> "Ошибка обработки подписки"
    }
}
