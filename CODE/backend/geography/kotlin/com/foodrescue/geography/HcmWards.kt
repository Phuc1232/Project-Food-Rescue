package com.foodrescue.geography

data class HcmWard(val code: String, val name: String, val districts: List<String>)

object HcmWards {
    val entries: List<HcmWard> by lazy {
        checkNotNull(javaClass.getResourceAsStream("/hcm-wards.txt")).bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
                val (code, name, districts) = line.split('|')
                HcmWard(code, name, districts.split(';'))
            }.toList()
        }
    }
    val districts by lazy { entries.flatMap { it.districts }.distinct().sorted() }
    fun choices(district: String) = entries.filter { district.isBlank() || district in it.districts }.sortedBy { it.name }
    fun find(name: String, district: String) = entries.singleOrNull {
        it.name == name && (district.isBlank() || district in it.districts)
    }
}
