package dev.baechka.BucketMute

import com.google.inject.Inject
import com.velocitypowered.api.command.CommandSource
import com.velocitypowered.api.command.SimpleCommand
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.connection.PluginMessageEvent
import com.velocitypowered.api.event.player.ServerPostConnectEvent
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent
import com.velocitypowered.api.plugin.annotation.DataDirectory
import com.velocitypowered.api.proxy.ConsoleCommandSource
import com.velocitypowered.api.proxy.Player
import com.velocitypowered.api.proxy.ProxyServer
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import org.slf4j.Logger
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** SvoCraft port of thefakedevs/BucketMute 4969f5b. Voice processing lives on the NeoForge nodes. */
class BucketMute @Inject constructor(
    private val server: ProxyServer,
    private val logger: Logger,
    @DataDirectory directory: Path,
) : SimpleCommand {
    private val channel = MinecraftChannelIdentifier.create("bucketmute", "mute_status")
    private val store = MuteStore(directory.resolve("mutes.properties"))
    private val owners = runCatching { VoiceOwners.load(directory.resolve("owners.txt")) }.getOrElse {
        logger.error("Cannot load owners.txt, only the console can moderate voice", it)
        emptySet()
    }
    private var broadcast = false
    private var refreshTicks = 0

    @Subscribe
    fun start(event: ProxyInitializeEvent) {
        Messages.load()
        server.channelRegistrar.register(channel)
        for (name in listOf("bucketmute", "bucketunmute", "bucketmutelist", "bucketbroadcast")) {
            val meta = server.commandManager.metaBuilder(name).plugin(this).build()
            server.commandManager.register(meta, this)
        }
        server.scheduler.buildTask(this, Runnable { refresh() }).repeat(1, TimeUnit.SECONDS).schedule()
        if (owners.isEmpty()) logger.warn("No UUIDs in plugins/bucketmute/owners.txt, console only")
        logger.info("BucketMute ready, {} saved mutes, {} configured owners", store.entries.size, owners.size)
    }

    @Subscribe
    fun intercept(event: PluginMessageEvent) {
        // A client cannot supply its own moderation status or relay it to another node.
        if (event.identifier == channel) event.result = PluginMessageEvent.ForwardResult.handled()
    }

    @Subscribe
    @Synchronized
    fun connected(event: ServerPostConnectEvent) {
        sync(event.player)
    }

    private fun sync(player: Player) {
        val connection = player.currentServer.orElse(null) ?: return
        val status: Byte = when {
            store.isMuted(player.uniqueId, System.currentTimeMillis()) -> 1
            !broadcast -> 0
            isOwner(player) -> 2
            else -> 1
        }
        connection.sendPluginMessage(channel, byteArrayOf(status))
    }

    @Synchronized
    private fun refresh() {
        val now = System.currentTimeMillis()
        val expired = store.entries.keys.filterNot { store.isMuted(it, now) }
        if (expired.isNotEmpty()) {
            try {
                store.save(store.entries - expired.toSet())
                for (id in expired) server.getPlayer(id).ifPresent { player ->
                    sync(player)
                    player.reply("mute-expired", NamedTextColor.GREEN)
                }
            } catch (e: IOException) {
                logger.error("Could not save expired voice mutes", e)
            }
        }
        // Re-send after a backend switch, world reload or a change to the owner's LP grants.
        if (++refreshTicks >= 5) {
            refreshTicks = 0
            server.allPlayers.forEach(::sync)
        }
    }

    private fun isOwner(player: Player) =
        player.uniqueId in owners && player.hasPermission("bucketmute.admin")

    override fun hasPermission(invocation: SimpleCommand.Invocation): Boolean {
        val source = invocation.source()
        return source is ConsoleCommandSource || source is Player && isOwner(source)
    }

    @Synchronized
    override fun execute(invocation: SimpleCommand.Invocation) {
        val source = invocation.source()
        if (!hasPermission(invocation)) return source.reply("no-permission", NamedTextColor.RED)
        val args = invocation.arguments()
        val alias = invocation.alias().lowercase()
        if (alias == "bucketmutelist") return listMutes(source)
        if (alias == "bucketbroadcast") return setBroadcast(source, args)
        val unmute = alias == "bucketunmute"
        if (args.isEmpty() || args.size > (if (unmute) 1 else 2)) {
            return source.reply(if (unmute) "usage-unmute" else "usage-mute", NamedTextColor.YELLOW)
        }
        val target = server.getPlayer(args.first()).orElse(null)
            ?: return source.reply("player-not-found", NamedTextColor.RED, args.first())
        val id = target.uniqueId
        try {
            if (unmute) {
                if (id !in store.entries) return source.reply("unmute-not-muted", NamedTextColor.RED, target.username)
                store.save(store.entries - id)
                sync(target)
                source.reply("unmute-success", NamedTextColor.GREEN, target.username)
                target.reply("unmute-notify", NamedTextColor.GREEN)
            } else {
                val now = System.currentTimeMillis()
                val end = MuteStore.deadline(args.getOrNull(1), now)
                    ?: return source.reply("invalid-time-format", NamedTextColor.RED)
                store.save(store.entries + (id to end))
                sync(target)
                source.reply("mute-success", NamedTextColor.GREEN, target.username, source.duration(end, now))
                target.reply("mute-notify", NamedTextColor.RED, target.duration(end, now))
            }
        } catch (e: IOException) {
            logger.error("Could not save voice mutes", e)
            source.reply("persistence-error", NamedTextColor.RED)
        }
    }

    private fun setBroadcast(source: CommandSource, args: Array<String>) {
        if (args.size > 1) return source.reply("usage-broadcast", NamedTextColor.YELLOW)
        val next = when (args.firstOrNull()?.lowercase()) {
            "on", "enable", "enabled", "true" -> true
            "off", "disable", "disabled", "false" -> false
            "status", null -> broadcast
            else -> return source.reply("usage-broadcast", NamedTextColor.YELLOW)
        }
        if (next != broadcast) {
            broadcast = next
            server.allPlayers.forEach(::sync)
        }
        source.reply(if (broadcast) "broadcast-enabled" else "broadcast-disabled", NamedTextColor.YELLOW)
    }

    private fun listMutes(source: CommandSource) {
        val now = System.currentTimeMillis()
        val active = store.entries.filterKeys { store.isMuted(it, now) }
        if (active.isEmpty()) return source.reply("mutelist-empty", NamedTextColor.YELLOW)
        source.reply("mutelist-header", NamedTextColor.GOLD)
        for ((id, end) in active) {
            val player = server.getPlayer(id).orElse(null)
            val status = source.localized(if (player == null) "status-offline" else "status-online")
            source.reply("mutelist-entry", NamedTextColor.GRAY, player?.username ?: id.toString(),
                status, source.duration(end, now))
        }
    }

    @Synchronized
    override fun suggest(invocation: SimpleCommand.Invocation): List<String> {
        if (!hasPermission(invocation)) return emptyList()
        val args = invocation.arguments()
        val options = when (invocation.alias().lowercase()) {
            "bucketmute" -> when (args.size) {
                0, 1 -> server.allPlayers.map { it.username }
                2 -> listOf("10s", "30s", "1m", "5m", "10m", "30m", "1h", "6h", "12h", "1d", "7d")
                else -> emptyList()
            }
            "bucketunmute" -> store.entries.keys.mapNotNull { server.getPlayer(it).orElse(null)?.username }
            "bucketbroadcast" -> listOf("on", "off", "status")
            else -> emptyList()
        }
        return options.filter { it.startsWith(args.lastOrNull().orEmpty(), ignoreCase = true) }
    }

    private fun CommandSource.duration(end: Long, now: Long): String {
        if (end == MuteStore.PERMANENT) return localized("duration-forever")
        val seconds = ((end - now - 1) / 1000 + 1).coerceAtLeast(1)
        return when {
            seconds < 60 -> localized("time-seconds", seconds)
            seconds < 3600 -> localized("time-minutes-seconds", seconds / 60, seconds % 60)
            seconds < 86400 -> localized("time-hours-minutes", seconds / 3600, seconds / 60 % 60)
            else -> localized("time-days-hours", seconds / 86400, seconds / 3600 % 24)
        }
    }

    private fun CommandSource.localized(key: String, vararg args: Any) =
        if (this is Player) Messages.get(this, key, *args) else Messages.get(key, *args)

    private fun CommandSource.reply(key: String, color: NamedTextColor, vararg args: Any) =
        sendMessage(Component.text(localized(key, *args), color))
}
