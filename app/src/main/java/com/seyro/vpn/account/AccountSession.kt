package com.seyro.vpn.account

data class AccountTariff(val id: String, val title: String, val trial: Boolean,
    val description: String = "", val durationDays: Int? = null,
    val trafficLimitBytes: Long? = null, val price: String? = null, val currency: String? = null) {
    init { require(id.isNotBlank() && title.isNotBlank()) }
}

/** Server-confirmed profile only. No credentials persisted or fabricated. */
class AccountSession {
    private val epoch = SessionEpoch()
    private val catalogEpoch = SessionEpoch()
    private var pendingCatalog: Long? = null
    private val catalog = kotlinx.coroutines.flow.MutableStateFlow<List<AccountTariff>>(emptyList())
    val tariffFlow: kotlinx.coroutines.flow.StateFlow<List<AccountTariff>> = catalog
    val tariffs: List<AccountTariff> get() = catalog.value
    @Synchronized fun beginCatalog(): Long {
        catalogEpoch.invalidate()
        return catalogEpoch.capture().also { pendingCatalog = it }
    }
    @Synchronized fun completeCatalog(request: Long, items: List<AccountTariff>): Boolean {
        if (request != pendingCatalog || request != catalogEpoch.capture()) return false
        pendingCatalog = null
        catalogEpoch.invalidate()
        catalog.value = items.toList()
        return true
    }
    private val profileState = kotlinx.coroutines.flow.MutableStateFlow<AccountState>(AccountState.SignedOut)
    val stateFlow: kotlinx.coroutines.flow.StateFlow<AccountState> = profileState
    var state: AccountState
        get() = profileState.value
        private set(value) { profileState.value = value }

    @Synchronized fun begin(): Long {
        epoch.invalidate()
        catalogEpoch.invalidate()
        pendingCatalog = null
        catalog.value = emptyList()
        state = AccountState.Loading
        return epoch.capture()
    }
    @Synchronized fun complete(request: Long, profile: AccountState.SignedIn): Boolean {
        if (request != epoch.capture() || state != AccountState.Loading) return false
        state = profile
        return true
    }
    @Synchronized fun fail(request: Long): Boolean {
        if (request != epoch.capture() || state != AccountState.Loading) return false
        state = AccountState.Failure("Не удалось получить данные аккаунта")
        return true
    }
    @Synchronized fun logout() {
        epoch.invalidate()
        catalogEpoch.invalidate()
        pendingCatalog = null
        catalog.value = emptyList()
        state = AccountState.SignedOut
    }
}
