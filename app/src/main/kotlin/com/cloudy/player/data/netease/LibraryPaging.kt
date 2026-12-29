package com.cloudy.player.data.netease

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

internal fun subscriptionLimit(kind: SearchKind) = when (kind) {
  SearchKind.ARTIST -> 50
  SearchKind.ALBUM -> 100
  else -> error("Unsupported subscription type")
}

internal val LIBRARY_PAGE_RETRY_DELAYS_MS = longArrayOf(1500L, 4500L)

// The service expects offsets based on the requested page size, even on short pages.
// Supports per-page backoff retries (matching nya-owo/cloudy's savedAlbumsPage),
// progressive page streaming via [onProgress], and partial-result preservation if a later page fails.
internal suspend fun <T> libraryPages(
  limit: Int,
  maxPages: Int = Int.MAX_VALUE,
  id: (T) -> Long,
  retryDelaysMs: LongArray = LIBRARY_PAGE_RETRY_DELAYS_MS,
  shouldRetry: (Throwable) -> Boolean = { it !is NeteaseException || it.code != 301 },
  onProgress: ((List<T>) -> Unit)? = null,
  load: suspend (offset: Int) -> Pair<List<T>, Boolean>,
): List<T> {
  val rows = linkedMapOf<Long, T>()
  for (page in 0 until maxPages) {
    currentCoroutineContext().ensureActive()
    val result = loadPageWithRetry(
      offset = page * limit,
      retryDelaysMs = retryDelaysMs,
      shouldRetry = shouldRetry,
      load = load,
    )
    if (result.isFailure) {
      val err = result.exceptionOrNull()!!
      if (err is CancellationException || rows.isEmpty() || !shouldRetry(err)) throw err
      // Preserve pages already fetched instead of wiping out the library on a late-page hiccup.
      break
    }
    val (items, more) = result.getOrThrow()
    val before = rows.size
    items.forEach { item -> if (id(item) > 0) rows.putIfAbsent(id(item), item) }
    if (rows.size > before) {
      onProgress?.invoke(rows.values.toList())
    }
    if (!more || rows.size == before) break
  }
  return rows.values.toList()
}

private suspend fun <T> loadPageWithRetry(
  offset: Int,
  retryDelaysMs: LongArray,
  shouldRetry: (Throwable) -> Boolean,
  load: suspend (offset: Int) -> Pair<List<T>, Boolean>,
): Result<Pair<List<T>, Boolean>> {
  var attempt = 0
  while (true) {
    currentCoroutineContext().ensureActive()
    try {
      return Result.success(load(offset))
    } catch (e: CancellationException) {
      throw e
    } catch (t: Throwable) {
      if (attempt >= retryDelaysMs.size || !shouldRetry(t)) {
        return Result.failure(t)
      }
      val waitMs = retryDelaysMs[attempt++]
      if (waitMs > 0L) delay(waitMs)
    }
  }
}
