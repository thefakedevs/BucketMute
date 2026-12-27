package dev.baechka.BucketMute

import java.nio.file.Files
import java.util.UUID

fun main() {
    val start = 1_798_000_000_000L
    val one = UUID.randomUUID()
    val two = UUID.randomUUID()
    val path = Files.createTempDirectory("mute-test-").resolve("mutes.properties")
    val owners = path.resolveSibling("owners.txt")
    try {
        check(VoiceOwners.load(owners).isEmpty())
        Files.writeString(owners, "\uFEFF$one\n# owner two\n \n$two # account\n$two\n")
        check(VoiceOwners.load(owners) == setOf(one, two))
        Files.writeString(owners, "$one\n1-1-1-1-1")
        check(runCatching { VoiceOwners.load(owners) }.isFailure)
        Files.writeString(owners, "*")
        check(runCatching { VoiceOwners.load(owners) }.isFailure)
        check(MuteStore.deadline(null, start) == MuteStore.PERMANENT)
        check(MuteStore.deadline("10s", start) == start + 10_000)
        check(MuteStore.deadline("30M", start) == start + 1_800_000)
        check(MuteStore.deadline("3h", start) == start + 10_800_000)
        check(MuteStore.deadline("2d", start) == start + 172_800_000)
        for (invalid in listOf("0s", "-1h", "2x", "0", "9223372036854775807d", "99999999999999999999999m")) {
            check(MuteStore.deadline(invalid, start) == null)
        }
        val first = MuteStore(path)
        first.save(mapOf(one to MuteStore.PERMANENT, two to start + 10_000))
        val second = MuteStore(path)
        check(second.isMuted(two, start + 9_999))
        check(!second.isMuted(two, start + 10_000))
        check(second.isMuted(one, Long.MAX_VALUE))
        second.save(second.entries - two)
        check(MuteStore(path).entries == mapOf(one to MuteStore.PERMANENT))
        second.save(emptyMap())
        check(MuteStore(path).entries.isEmpty())
        println("PASS BucketMute owner UUIDs, timed, permanent, expiry boundary, invalid time and restart")
    } finally {
        Files.deleteIfExists(owners)
        Files.deleteIfExists(path)
        Files.delete(path.parent)
    }
}
