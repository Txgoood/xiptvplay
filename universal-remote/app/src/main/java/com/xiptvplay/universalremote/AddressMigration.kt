package com.xiptvplay.universalremote

import org.json.JSONArray
import org.json.JSONObject

internal object AddressMigration {
    private val exact = listOf("favorites_","recent_targets_")
    private const val ALIAS = "input_label_"
    fun sources(keys: Set<String>, destination: String): List<String> =
        keys.mapNotNull { key ->
            val prefix = exact.firstOrNull { key.startsWith(it) }
            when {
                prefix != null -> key.removePrefix(prefix)
                key.startsWith(ALIAS) -> key.removePrefix(ALIAS).substringBefore('_')
                else -> null
            }
        }.filter { it != destination && LocalNetworkPolicy.privateIpv4(it) }.distinct().sorted()

    data class Plan(val copies: Map<String,String>, val preserved: Int)
    /** Keep destination entries and titles first; append only missing valid old entries. */
    private fun mergeLists(old: String, current: String, limit: Int): String? {
        return try {
            val before = JSONArray(current)
            val incoming = JSONArray(old)
            val seen = mutableSetOf<Pair<String,String>>()
            val out = JSONArray()
            fun identity(item: JSONObject): Pair<String,String>? {
                val kind = item.optString("kind")
                val id = item.optString("id")
                return if (kind.isNotBlank() && id.isNotBlank()) kind to id else null
            }
            // Never discard or rewrite an existing entry, even if malformed or duplicated.
            for (i in 0 until before.length()) {
                val item = before.opt(i)
                out.put(item)
                if (item is JSONObject) identity(item)?.let { seen.add(it) }
            }
            for (i in 0 until incoming.length()) {
                if (out.length() >= limit) break
                val item = incoming.optJSONObject(i) ?: continue
                val key = identity(item) ?: continue
                if (seen.add(key)) out.put(item)
            }
            if (out.length() == before.length()) null else out.toString()
        } catch (_: Exception) { null }
    }
    fun copies(values: Map<String,*>, old: String, destination: String): Map<String,String> = plan(values,old,destination).copies
    fun plan(values: Map<String,*>, old: String, destination: String): Plan {
        if (old == destination || !LocalNetworkPolicy.privateIpv4(old) || !LocalNetworkPolicy.privateIpv4(destination)) return Plan(emptyMap(),0)
        var preserved = 0
        val result = linkedMapOf<String,String>()
        for ((key,value) in values) {
            if (value !is String) continue
            val prefix = exact.firstOrNull { key == it + old }
            val target = when {
                prefix != null -> prefix + destination
                key.startsWith(ALIAS + old + "_") -> ALIAS + destination + key.removePrefix(ALIAS + old)
                else -> continue
            }
            if (!values.containsKey(target)) result[target] = value
            else {
                preserved++
                val existing = values[target]
                if (prefix != null && existing is String) {
                    mergeLists(value,existing,if (prefix == "favorites_") 100 else 10)?.let { result[target] = it }
                }
            }
        }
        return Plan(result,preserved)
    }
}
