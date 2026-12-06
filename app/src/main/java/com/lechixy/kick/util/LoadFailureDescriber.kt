package com.lechixy.kick.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException

/**
 * Short, human-readable reason for a failed network/resolve step, e.g.
 * "HTTP 403 /api/v1/stream/123/playback {...} [KickRepository.kt:131]".
 * Used so errors that used to be swallowed can be read straight from the screen.
 */
suspend fun describeLoadFailure(error: Throwable): String = withContext(Dispatchers.IO) {
    val where = error.stackTrace.firstOrNull { it.className.startsWith("com.lechixy.kick") }
        ?.let { "${it.fileName}:${it.lineNumber}" }
    val what = if (error is HttpException) {
        val path = error.response()?.raw()?.request?.url?.encodedPath.orEmpty()
        val body = runCatching { error.response()?.errorBody()?.string() }.getOrNull()
            ?.replace(Regex("\\s+"), " ")?.take(160).orEmpty()
        "HTTP ${error.code()} $path $body"
    } else {
        "${error.javaClass.simpleName}: ${error.message.orEmpty().take(200)}"
    }
    listOfNotNull(what.trim(), where?.let { "[$it]" }).joinToString(" ")
}
