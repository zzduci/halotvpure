package app.orchard.tv.island

import android.os.SystemClock
import java.io.FilterInputStream
import java.io.InputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

internal enum class IslandTask { Photos, Video, Update }

internal data class IslandProgress(
    val task: IslandTask,
    val percent: Int? = null,
    val finishedAt: Long? = null,
) {
    fun remaining(now: Long): Long? = finishedAt?.let { (it + RESULT_MS - now).coerceAtLeast(0L) }

    companion object {
        const val RESULT_MS = 6_000L
    }
}

internal fun preferredTask(transfer: IslandProgress?, update: IslandProgress?): IslandProgress? = when {
    transfer != null && transfer.finishedAt == null -> transfer
    update != null && update.finishedAt == null -> update
    transfer?.finishedAt != null && update?.finishedAt != null ->
        if (transfer.finishedAt >= update.finishedAt) transfer else update
    transfer?.finishedAt != null -> transfer
    update?.finishedAt != null -> update
    else -> transfer ?: update
}

internal fun readyIslandResult(readyAt: Long, now: Long): IslandProgress? =
    IslandProgress(IslandTask.Update, finishedAt = readyAt).takeUnless { it.remaining(now) == 0L }

/** An upload gets a handle only while Home is listening. Handles never survive their observer. */
internal class IslandTransferEvents(private val now: () -> Long) {
    private class Observer {
        val updates = MutableStateFlow<IslandProgress?>(null)
        val active = linkedMapOf<Transfer, IslandProgress>()
        var result: IslandProgress? = null
        fun publish() { updates.value = active.values.lastOrNull() ?: result }
    }

    private var observer: Observer? = null

    fun observe() = flow {
        val current = Observer()
        synchronized(this@IslandTransferEvents) { observer = current }
        try {
            emitAll(current.updates)
        } finally {
            synchronized(this@IslandTransferEvents) {
                if (observer === current) observer = null
            }
        }
    }

    @Synchronized
    fun begin(task: IslandTask): Transfer? {
        val current = observer ?: return null
        return Transfer(this, task).also {
            current.active[it] = IslandProgress(task)
            current.publish()
        }
    }

    @Synchronized
    private fun progress(transfer: Transfer, percent: Int?) {
        val current = observer?.takeIf { transfer in it.active } ?: return
        current.active[transfer] = IslandProgress(transfer.task, percent?.coerceIn(0, 100))
        current.publish()
    }

    @Synchronized
    private fun finish(transfer: Transfer, saved: Boolean) {
        val current = observer ?: return
        if (current.active.remove(transfer) == null) return
        if (saved) current.result = IslandProgress(transfer.task, finishedAt = now())
        current.publish()
    }

    class Transfer internal constructor(
        private val owner: IslandTransferEvents,
        internal val task: IslandTask,
    ) {
        fun finish(saved: Boolean) = owner.finish(this, saved)

        fun track(input: InputStream, length: Long): InputStream {
            if (length <= 0) return input
            return object : FilterInputStream(input) {
                private var received = 0L
                private var lastReport = Long.MIN_VALUE

                override fun read(): Int = input.read().also { if (it != -1) report(1L) }

                override fun read(bytes: ByteArray, offset: Int, count: Int): Int =
                    input.read(bytes, offset, count).also { if (it > 0) report(it.toLong()) }

                override fun skip(n: Long): Long = input.skip(n).also { if (it > 0L) report(it) }

                private fun report(count: Long) {
                    received += count
                    val now = owner.now()
                    if (received >= length || lastReport == Long.MIN_VALUE || now - lastReport >= 300L) {
                        lastReport = now
                        owner.progress(this@Transfer, (received.coerceAtMost(length) * 100 / length).toInt())
                    }
                }
            }
        }
    }
}

internal val islandTransfers = IslandTransferEvents(SystemClock::elapsedRealtime)
