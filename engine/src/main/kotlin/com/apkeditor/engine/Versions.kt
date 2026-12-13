package com.apkeditor.engine

object Versions {
    fun isNewer(latest: String, current: String): Boolean {
        val a = parts(latest)
        val b = parts(current)
        val n = maxOf(a.size, b.size)
        for (i in 0 until n) {
            val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    private fun parts(value: String): List<Int> =
        value.trim().removePrefix("v").removePrefix("V").split('.', '-', '_')
            .map { token -> token.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
}
