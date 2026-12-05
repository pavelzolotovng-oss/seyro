package com.seyro.vpn

import android.content.Context
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.SubscriptionManager
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager

internal fun radioLabel(type: Int, overrideType: Int = 0): String = when {
 type == 13 && overrideType in setOf(3, 4, 5) -> "5G"
 type == 20 -> "5G"
 type in setOf(13, 19) -> "4G/LTE"
 type in setOf(3, 5, 6, 8, 9, 10, 12, 14, 15, 17) -> "3G"
 type in setOf(1, 2, 4, 7, 11, 16) -> "2G"
 else -> "Сотовая сеть"
}

@Suppress("DEPRECATION")
internal class CellularRadio(private val context: Context) : AutoCloseable {
 private var manager: TelephonyManager? = null
 private var listener: PhoneStateListener? = null
 private var subscription = -1
 private var overrideType = 0
 private var displayType = 0

 fun label(): String {
  return try {
   if (context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
    close()
    return "Сотовая сеть"
   }
   val id = if (Build.VERSION.SDK_INT >= 30) SubscriptionManager.getActiveDataSubscriptionId() else SubscriptionManager.getDefaultDataSubscriptionId()
   if (id < 0) { close(); return "Сотовая сеть" }
   if (id != subscription || manager == null) {
    close()
    val base = context.getSystemService(TelephonyManager::class.java) ?: return "Сотовая сеть"
    val selected = base.createForSubscriptionId(id)
    manager = selected
    subscription = id
    if (Build.VERSION.SDK_INT >= 30) {
     val callback = object : PhoneStateListener() {
      override fun onDisplayInfoChanged(info: TelephonyDisplayInfo) {
       if (listener === this) {
        displayType = info.networkType
        overrideType = info.overrideNetworkType
       }
      }
     }
     listener = callback
     try { selected.listen(callback, PhoneStateListener.LISTEN_DISPLAY_INFO_CHANGED) }
     catch (_: RuntimeException) { listener = null; overrideType = 0; displayType = 0 }
    }
   }
   val type = manager?.dataNetworkType ?: 0
   radioLabel(type, if (displayType == type) overrideType else 0)
  } catch (_: RuntimeException) {
   close()
   "Сотовая сеть"
  }
 }

 override fun close() {
  val old = listener
  listener = null
  if (old != null) runCatching { manager?.listen(old, PhoneStateListener.LISTEN_NONE) }
  manager = null
  subscription = -1
  overrideType = 0
  displayType = 0
 }
}
