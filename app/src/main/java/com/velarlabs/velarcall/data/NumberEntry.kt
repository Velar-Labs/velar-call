package com.velarlabs.velarcall.data

/** Entrada de um número nas listas do app (permitidos, bloqueados ou lista online). */
enum class ListType { ALLOW, BLOCK, ONLINE }

data class NumberEntry(val key: String, val type: ListType, val label: String)
