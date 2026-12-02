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

    data class Plan(val copies: Map<String,String>, val preserved: Int)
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
            if (!values.containsKey(target)) result[target] = value else preserved++
        }
        return Plan(result,preserved)
    }
}
