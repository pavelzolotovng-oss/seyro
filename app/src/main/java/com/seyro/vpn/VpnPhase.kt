package com.seyro.vpn

internal enum class VpnPhase(val label: String) {
    DISCONNECTED("Не подключено"), CONNECTING("Подключение…"),
    CORE_STARTED("Ядро запущено"), CONNECTED("Подключено"),
    UNREACHABLE("VPN: нет ответа"), SWITCHING("Переключение сервера…"),
    STOPPING("Отключение…"), ERROR("Ошибка запуска VPN");

    fun allows(next: VpnPhase): Boolean = when (next) {
        CONNECTING -> this == DISCONNECTED || this == ERROR
        SWITCHING -> this == CONNECTED || this == UNREACHABLE
        CORE_STARTED -> this == CONNECTING
        CONNECTED, UNREACHABLE -> this in setOf(CORE_STARTED, CONNECTED, UNREACHABLE, SWITCHING)
        STOPPING -> this != STOPPING && this != ERROR
        ERROR -> this != STOPPING && this != DISCONNECTED
        DISCONNECTED -> this == STOPPING
    }
}
