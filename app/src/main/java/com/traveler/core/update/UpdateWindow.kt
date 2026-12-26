package com.traveler.core.update

import java.net.SocketTimeoutException

/** One budget across redirects, page fallback and manifest reads. APK transfers have a separate budget. */
internal class UpdateWindow(private val clock: () -> Long = System::nanoTime) {
    private val start = clock()
    fun timeout(): Int {
        val left = 35_000L - (clock() - start) / 1_000_000L
        if (left <= 0) throw SocketTimeoutException("업데이트 확인 시간이 초과됐습니다.")
        return left.coerceAtMost(15_000).toInt()
    }

    companion object {
        suspend fun <T> firstAppPage(read: suspend (Int) -> Pair<Int, List<T>>): List<T> {
            for (page in 1..3) {
                val (size, items) = read(page)
                if (items.isNotEmpty() || size < 30) return items
            }
            return emptyList()
        }
    }
}
