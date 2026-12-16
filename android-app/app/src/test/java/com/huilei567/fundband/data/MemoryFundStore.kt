package com.huilei567.fundband.data

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap

internal fun memoryStore(): FundStore {
  val values = ConcurrentHashMap<String, Any>()
  val types = arrayOf(SharedPreferences::class.java, SharedPreferences.Editor::class.java)
  val prefs = Proxy.newProxyInstance(FundStore::class.java.classLoader, types) { proxy, method, args ->
    when (method.name) {
      "getAll" -> values.toMap()
      "getString", "getLong" -> values[args[0]] ?: args[1]
      "edit" -> proxy
      "clear" -> proxy.also { values.clear() }
      "putString", "putLong" -> proxy.also { values[args[0] as String] = args[1] }
      "apply" -> null
      else -> error(method.name)
    }
  }
  return FundStore(prefs as SharedPreferences)
}
