package com.seyro.vpn.account

data class AccountTariff(val id: String, val title: String, val trial: Boolean) {
    init { require(id.isNotBlank() && title.isNotBlank()) }
}

/** Server-confirmed profile only. No credentials persisted or fabricated. */
class AccountSession {
    private var generation = 0L
    var state: AccountState = AccountState.SignedOut
        private set

    @Synchronized fun begin(): Long {
        generation++
        state = AccountState.Loading
        return generation
    }
    @Synchronized fun complete(request: Long, profile: AccountState.SignedIn): Boolean {
        if (request != generation || state != AccountState.Loading) return false
        state = profile
        return true
    }
    @Synchronized fun fail(request: Long): Boolean {
        if (request != generation || state != AccountState.Loading) return false
        state = AccountState.Failure("Не удалось получить данные аккаунта")
        return true
    }
    @Synchronized fun logout() {
        generation++
        state = AccountState.SignedOut
    }
}
