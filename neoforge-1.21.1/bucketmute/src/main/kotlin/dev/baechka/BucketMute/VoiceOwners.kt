package dev.baechka.BucketMute

import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

/** Separate from LP so an unrelated wildcard or a temporary admin grant cannot unlock voice moderation. */
internal object VoiceOwners {
    fun load(path: Path): Set<UUID> {
        if (!Files.exists(path)) return emptySet()
        return Files.readAllLines(path).mapNotNull { line ->
            val text = line.removePrefix("\uFEFF").substringBefore('#').trim()
            if (text.isEmpty()) return@mapNotNull null
            val id = UUID.fromString(text)
            require(id.toString().equals(text, ignoreCase = true)) { "Expected a full UUID in owners.txt" }
            id
        }.toSet()
    }
}
