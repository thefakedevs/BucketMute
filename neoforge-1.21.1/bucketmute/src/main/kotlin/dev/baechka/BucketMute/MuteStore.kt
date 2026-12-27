package dev.baechka.BucketMute

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID

/** Access is serialized by BucketMute. Publish a new snapshot only after the file is in place. */
internal class MuteStore(private val path: Path) {
    var entries: Map<UUID, Long> = if (Files.exists(path)) {
        Files.readAllLines(path).associate { line ->
            UUID.fromString(line.substringBefore('=')) to line.substringAfter('=').toLong()
        }
    } else emptyMap()
        private set

    fun save(next: Map<UUID, Long>) {
        if (next == entries) return
        Files.createDirectories(path.parent)
        val staging = Files.createTempFile(path.parent, "mutes-", ".tmp")
        try {
            Files.write(staging, next.map { (id, end) -> "$id=$end" })
            Files.move(staging, path, ATOMIC_MOVE, REPLACE_EXISTING)
            entries = next
        } finally {
            Files.deleteIfExists(staging)
        }
    }

    fun isMuted(id: UUID, now: Long): Boolean {
        val end = entries[id] ?: return false
        return end == PERMANENT || end > now
    }

    companion object {
        const val PERMANENT = -1L
        private val duration = Regex("([0-9]+)([smhd])", RegexOption.IGNORE_CASE)

        fun deadline(raw: String?, now: Long): Long? {
            if (raw == null) return PERMANENT
            val match = duration.matchEntire(raw) ?: return null
            val count = match.groupValues[1].toLongOrNull() ?: return null
            val unit = when (match.groupValues[2].lowercase()) {
                "d" -> 86_400_000L
                "h" -> 3_600_000L
                "m" -> 60_000L
                else -> 1_000L
            }
            if (count < 1 || count > (Long.MAX_VALUE - now) / unit) return null
            return now + count * unit
        }
    }
}
