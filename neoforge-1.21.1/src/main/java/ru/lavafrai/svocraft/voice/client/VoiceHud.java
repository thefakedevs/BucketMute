package ru.lavafrai.svocraft.voice.client;

import de.maxhenkel.voicechat.VoicechatClient;
import de.maxhenkel.voicechat.intercompatibility.ClientCompatibilityManager;
import de.maxhenkel.voicechat.voice.client.ClientManager;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import ru.lavafrai.svocraft.voice.Channel;
import ru.lavafrai.svocraft.voice.SvoVoice;
import ru.lavafrai.svocraft.voice.VoiceIcons;
import ru.lavafrai.svocraft.voice.mixin.ChatLayoutAccessor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@EventBusSubscriber(modid = SvoVoice.ID, value = Dist.CLIENT)
public final class VoiceHud {
    private static final ResourceLocation MIC = svc("microphone");
    private static final ResourceLocation MUTE = svc("microphone_off");
    private static final ResourceLocation WHISPER = svc("microphone_whisper");
    private static final ResourceLocation SPEAKER = svc("speaker");
    private static final ResourceLocation BUCKET = icon("bucket_mute");
    private static final ResourceLocation SQUAD = icon("squad");
    private static final ResourceLocation TEAM = icon("team");
    private static final long TALK_MS = 250; // SVC TalkCache timeout
    private static final int TEXT_GAP = 5;
    private static final int HOTBAR_HEIGHT = 54;
    private static final ConcurrentHashMap<UUID, Activity> heard = new ConcurrentHashMap<>();
    private static volatile ClientCompatibilityManager.RenderHUDEvent renderer;
    private static volatile Activity sent;
    private static List<Line> lines = List.of();
    private static Component notice;
    private static long noticeEnd;

    private record Activity(Channel channel, long at, long start) {}
    record Line(String name, Channel channel, long start) {}

    private VoiceHud() {}

    public static void useRenderer(ClientCompatibilityManager.RenderHUDEvent render) {
        renderer = render;
    }

    @SubscribeEvent
    public static void registerLayer(RegisterGuiLayersEvent event) {
        event.registerAboveAll(ResourceLocation.fromNamespaceAndPath(SvoVoice.ID, "voice_hud"), (gui, tick) -> {
            var render = renderer;
            if (render != null && !Minecraft.getInstance().options.hideGui) {
                render.render(gui, tick.getRealtimeDeltaTicks());
            }
        });
    }

    private static ResourceLocation svc(String id) { return ResourceLocation.fromNamespaceAndPath("voicechat", "icons/" + id); }
    private static ResourceLocation icon(String id) { return ResourceLocation.fromNamespaceAndPath(SvoVoice.ID, "icons/" + id); }

    static ResourceLocation sprite(Channel channel) {
        return switch (channel) {
            case TEAM -> TEAM;
            case SQUAD -> SQUAD;
            case NEAR, HOST -> SPEAKER;
        };
    }

    static Component title(Channel channel) {
        return Component.translatable("svovoice.channel." + channel.id);
    }

    public static void sent(Channel channel) {
        long now = Util.getMillis();
        sent = channel == null ? null : new Activity(channel, now, now);
    }

    public static void heard(UUID id, String category) {
        Channel channel = Channel.incoming(category);
        if (channel == null || !VoiceIcons.ready() || !VoiceIcons.visible(id) || VoiceIcons.muted(id)
                || MonitorClient.view().nativeGain(channel, id) <= 0) return;
        long now = Util.getMillis();
        heard.compute(id, (key, old) -> new Activity(channel, now,
                old != null && now - old.at < TALK_MS ? old.start : now));
    }

    static void clear() {
        sent = null;
        heard.clear();
        lines = List.of();
        notice = null;
    }

    static void tick(Minecraft mc) {
        if (heard.isEmpty() || mc.player == null || mc.getConnection() == null) {
            lines = List.of();
            return;
        }
        long now = Util.getMillis();
        var next = new ArrayList<Line>();
        heard.forEach((id, activity) -> {
            if (now - activity.at >= TALK_MS || !VoiceIcons.visible(id) || VoiceIcons.muted(id)
                    || activity.channel == Channel.SQUAD && !VoiceIcons.view().squad()) {
                heard.remove(id, activity);
                return;
            }
            if (id.equals(mc.player.getUUID()) || VoicechatClient.PLAYER_VOLUME_CONFIG.getVolume(id) <= 0
                    || VoicechatClient.CATEGORY_VOLUME_CONFIG.getVolume(activity.channel.id) <= 0
                    || MonitorClient.view().nativeGain(activity.channel, id) <= 0) return;
            var info = mc.getConnection().getPlayerInfo(id);
            String name = info == null ? VoicechatClient.USERNAME_CACHE.getUsername(id) : info.getProfile().getName();
            if (name != null && !name.isBlank()) next.add(new Line(name, activity.channel, activity.start));
        });
        next.sort(Comparator.comparingLong(Line::start).thenComparing(Line::name));
        lines = next;
    }

    /** Called inside RenderEvents after SVC has checked onboarding, HUD visibility and disconnect. */
    public static boolean render(GuiGraphics gui) {
        var mc = Minecraft.getInstance();
        var state = ClientManager.getPlayerStateManager();
        if (mc.player == null || mc.options.hideGui || state.isDisabled() || state.getGroupID() != null) return false;
        var client = ClientManager.getClient();
        var microphone = client == null ? null : client.getMicThread();
        var activity = sent;
        boolean muted = state.isMuted() || VoiceIcons.ownMute();
        Channel tx = !muted && activity != null && Util.getMillis() - activity.at < TALK_MS ? activity.channel : null;
        ResourceLocation status = VoiceIcons.ownMute() ? BUCKET : muted ? MUTE
                : tx == Channel.NEAR && microphone != null && microphone.isWhispering() ? WHISPER : MIC;
        renderStack(gui, status, tx, lines);
        return true;
    }

    /** SVC renders disconnected and disabled states separately from the active voice HUD. */
    public static void renderStatus(GuiGraphics gui, ResourceLocation status) {
        renderStack(gui, status, null, List.of());
    }

    static void renderStack(GuiGraphics gui, ResourceLocation status, Channel tx, List<Line> incoming) {
        var config = VoicechatClient.CLIENT_CONFIG;
        int offsetX = config.hudIconPosX.get();
        int size = Math.max(1, (int) Math.round(16 * config.hudIconScale.get()));
        int x = offsetX < 0 ? gui.guiWidth() + offsetX - size : offsetX;
        // Mirror the SVC bottom margin at the top without rewriting the player's settings.
        int y = Math.abs(config.hudIconPosY.get());
        boolean right = offsetX < 0;
        int step = Math.max(12, size + 2);
        // Keep the native microphone anchored and align every sprite and baseline to whole GUI pixels.
        if (status.equals(MIC) && tx == null) gui.setColor(.64F, .64F, .64F, 1F);
        gui.blitSprite(status, x, y, size, size);
        gui.setColor(1F, 1F, 1F, 1F);
        if (tx != null) label(gui, x, y, size, right, title(tx).getString(), tx, true);
        // Newest speaker directly below the mic. Chat only limits the last visible row.
        int bottom = !right && !incoming.isEmpty() ? chatTop(gui) : gui.guiHeight();
        for (int i = incoming.size() - 1; i >= 0; --i) {
            y += step;
            if (y + size > bottom) break;
            var line = incoming.get(i);
            gui.blitSprite(sprite(line.channel), x, y, size, size);
            label(gui, x, y, size, right, line.name, line.channel, false);
        }
    }

    private static int chatTop(GuiGraphics gui) {
        var hud = Minecraft.getInstance().gui;
        var chat = hud.getChat();
        var layout = (ChatLayoutAccessor) chat;
        if (layout.svovoice$hidden()) return gui.guiHeight();
        var messages = layout.svovoice$lines();
        int count = Math.min(chat.getLinesPerPage(), messages.size());
        if (!chat.isChatFocused()) {
            // Same lifetime as ChatComponent.render. Older wrapped lines are last.
            while (count > 0 && hud.getGuiTicks() - messages.get(count - 1).addedTime() >= 200) --count;
        }
        return count == 0 ? gui.guiHeight() : gui.guiHeight() - 42
                - (int) Math.ceil(count * layout.svovoice$lineHeight() * chat.getScale());
    }

    private static int besideHotbar(GuiGraphics gui, int x, int size, boolean right) {
        return gui.guiWidth() / 2 - 99 - (right ? gui.guiWidth() - x : x + size);
    }

    private static void label(GuiGraphics gui, int x, int y, int size, boolean right, String name,
                              Channel channel, boolean self) {
        var font = Minecraft.getInstance().font;
        String signal = !channel.isRadio() ? "" : self ? "TX " : "RX ";
        int space = (right ? x : gui.guiWidth() - x - size) - TEXT_GAP - 2;
        if (y + size > gui.guiHeight() - HOTBAR_HEIGHT)
            space = Math.min(space, besideHotbar(gui, x, size, right));
        if (font.width(signal + name) > space) signal = "";
        if (self && channel.isRadio() && font.width(name) > space && space >= size) {
            gui.blitSprite(sprite(channel), right ? x - size - 2 : x + size + 2, y, size, size);
            return;
        }
        if (space <= 0) return;
        if (font.width(name) > space) name = font.plainSubstrByWidth(name, space);
        int width = font.width(signal + name);
        if (width <= 0) return;
        int start = right ? x - width - TEXT_GAP : x + size + TEXT_GAP;
        int baseline = y + (size - font.lineHeight) / 2 + 1;
        gui.fill(start - 2, baseline - 1, start + width + 2, baseline + font.lineHeight, 0xB0000000);
        if (!signal.isEmpty()) gui.drawString(font, signal, start, baseline, self ? 0xFFFF6666 : 0xFF66FF66, false);
        start += font.width(signal);
        gui.drawString(font, name, start, baseline, 0xFFFFFFFF, false);
    }

    static void notice(Component message, long now) {
        notice = message;
        noticeEnd = now + 1450;
    }

    static void renderNotice(GuiGraphics gui, long now) {
        if (notice != null && now < noticeEnd)
            caption(gui, notice, gui.guiWidth() / 2, gui.guiHeight() - 72);
    }

    static void caption(GuiGraphics gui, Component text, int x, int y) {
        var font = Minecraft.getInstance().font;
        int left = x - font.width(text) / 2;
        gui.fill(left - 3, y - 6, left + font.width(text) + 3, y + 6, 0xCC0A0A0C);
        gui.drawString(font, text, left, y - 4, 0xFFFFFFFF, false);
    }
}
