package app.vdvoem.core.sync

import app.vdvoem.core.domain.repository.PublishedEntry

fun interface IncomingNeedHandler {
    suspend fun onChanged(need: PublishedEntry)
}
