package app.vdvoem.core.sync

import app.vdvoem.core.domain.repository.PublishedEntry

fun interface IncomingQuizHandler {
    suspend fun onStarted(start: PublishedEntry)
}
