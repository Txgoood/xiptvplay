package com.xiptvplay.universalremote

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

    fun copies(values: Map<String,*>, old: String, destination: String): Map<String,String> {
        if (old == destination || !LocalNetworkPolicy.privateIpv4(old) || !LocalNetworkPolicy.privateIpv4(destination)) return emptyMap()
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
        }
        return result
    }
}
