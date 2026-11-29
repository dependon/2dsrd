package com.srd.core

/**
 * 确定性的种子随机数（SplitMix64）。
 * 游戏内所有随机都必须经过这里，这样才能"给定种子完整复现一局"。
 */
class Rng(seed: Long) {
    var state: Long = seed

    private fun ushr(v: Long, n: Int): Long = (v.toULong() shr n).toLong()

    fun nextLong(): Long {
        state += -0x61c8864680b583ebL
        var z = state
        z = (z xor ushr(z, 30)) * -0x40a7b892e31b1a47L
        z = (z xor ushr(z, 27)) * -0x6b2fb644ecceee15L
        return z xor ushr(z, 31)
    }

    fun int(bound: Int): Int {
        require(bound > 0) { "bound must be positive" }
        return (nextLong() and 0x7FFFFFFFL).toInt() % bound
    }

    fun nextFloat(): Float = int(1 shl 24) / (1 shl 24).toFloat()

    fun chance(p: Double): Boolean = int(1_000_000) < (p * 1_000_000).toInt()

    fun range(a: Int, b: Int): Int = a + int(b - a + 1)

    fun <T> pick(list: List<T>): T = list[int(list.size)]

    fun <T> shuffle(list: MutableList<T>) {
        for (i in list.size - 1 downTo 1) {
            val j = int(i + 1)
            val tmp = list[i]
            list[i] = list[j]
            list[j] = tmp
        }
    }
}
