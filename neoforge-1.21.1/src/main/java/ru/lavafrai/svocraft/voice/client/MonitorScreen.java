package ru.lavafrai.svocraft.voice.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.ChatFormatting;
import ru.lavafrai.svocraft.voice.MonitorLayout;
import ru.lavafrai.svocraft.voice.MonitorMix;
import ru.lavafrai.svocraft.voice.MonitorRouting;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.function.DoubleConsumer;

/** A scrollable, paged mixer using native Minecraft controls at the current GUI scale. */
public final class MonitorScreen extends Screen {
    private final Screen parent;
    private MonitorRouting.Catalog displayed = MonitorRouting.Catalog.EMPTY;
    private String detail;
    private List<Row> rows = List.of();
    private int page, perPage, left, panelWidth, firstY;
    private MonitorLayout layout;
    private String hover;
    private final Map<String, Button> selectionButtons = new HashMap<>();
    private final Map<List<String>, Button> sideButtons = new HashMap<>();

    private record Row(MonitorRouting.Group group, MonitorRouting.Speaker speaker, boolean header, List<String> tokens) {}

    public MonitorScreen(Screen parent) {
        super(text("title"));
        this.parent = parent;
    }

    static MutableComponent text(String key, Object... args) { return Component.translatable("svovoice.monitor." + key, args); }

    private static Component side(MonitorRouting.Group group) {
        return switch (group.key().side()) {
            case "blue" -> text("blue");
            case "red" -> text("red");
            case "green" -> text("green");
            case "attack", "svo_attack" -> text("attack");
            case "defense", "svo_defence" -> text("defense");
            default -> group.sideName().isBlank() ? text("side", group.sideNumber()) : Component.literal(group.sideName());
        };
    }

    private static Component groupName(MonitorRouting.Group group) {
        return group.key().squad() == null ? text("team") : text("squad", group.squadNumber());
    }

    private static String qualifiedGroup(MonitorRouting.Group group) {
        return side(group).getString() + " · " + groupName(group).getString();
    }

    private static String speakerName(MonitorRouting.Speaker speaker) {
        return speaker.name().isBlank() ? text("player").getString() : speaker.name();
    }

    private static String memberNames(MonitorRouting.Group group) {
        return String.join(", ", group.speakers().stream().map(MonitorScreen::speakerName).toList());
    }

    private void makeRows() {
        var groups = displayed.groups();
        var result = new ArrayList<Row>();
        if (detail != null) {
            var group = MonitorClient.view().group(detail);
            if (group != null) {
                for (var speaker : group.speakers()) result.add(new Row(group, speaker, false, List.of()));
                rows = result;
                return;
            }
            detail = null;
        }
        Map<String, List<MonitorRouting.Group>> sides = new LinkedHashMap<>();
        for (var group : groups) sides.computeIfAbsent(group.key().side(), ignored -> new ArrayList<>()).add(group);
        sides.forEach((side, channels) -> {
            result.add(new Row(channels.getFirst(), null, true, channels.stream().map(MonitorRouting.Group::token).toList()));
            for (var group : channels) result.add(new Row(group, null, false, List.of()));
        });
        rows = result;
    }

    @Override protected void init() { rebuild(); }

    private void rebuild() {
        clearWidgets();
        selectionButtons.clear();
        sideButtons.clear();
        var mix = MonitorClient.view();
        displayed = mix.catalog();
        makeRows();
        layout = new MonitorLayout(width, height);
        panelWidth = layout.panelWidth();
        left = layout.left();
        firstY = MonitorLayout.FIRST_ROW;
        perPage = layout.rows();
        page = Math.clamp(page, 0, pages() - 1);

        button(left, 29, 68, text("stop"), text("stop_hint"), MonitorClient::stopAll);
        button(left + 72, 29, 64, detail == null ? text("all") : text("channels"), null, () -> {
            if (detail == null) MonitorClient.selectAll(displayed.groups().stream().map(MonitorRouting.Group::token).toList());
            else { detail = null; page = 0; }
        });
        int masterWidth = layout.masterWidth();
        slider(left + panelWidth - masterWidth, 29, masterWidth, mix.master(), text("master"), MonitorClient::master);

        for (int i = page * perPage; i < Math.min(rows.size(), (page + 1) * perPage); i++) {
            var row = rows.get(i);
            int y = firstY + (i % perPage) * layout.rowHeight();
            controls(row, y, mix);
        }
        int bottom = height - 27;
        button(left, bottom, 36, Component.literal("<"), text("previous"), () -> page = Math.max(0, page - 1)).active = page > 0;
        button(left + 40, bottom, 36, Component.literal(">"), text("next"), () -> page = Math.min(pages() - 1, page + 1)).active = page + 1 < pages();
        button(left + panelWidth - 68, bottom, 68, text("back"), null, this::onClose);
    }

    private int pages() { return Math.max(1, (rows.size() + perPage - 1) / perPage); }

    private Button button(int x, int y, int w, Component title, Component hint, Runnable action) {
        var button = Button.builder(title, ignored -> { action.run(); if (minecraft.screen == this) rebuild(); })
                .bounds(x, y, w, 20).build();
        if (hint != null) button.setTooltip(Tooltip.create(hint));
        return addRenderableWidget(button);
    }

    private void slider(int x, int y, int width, double value, Component label, DoubleConsumer action) {
        var control = new AbstractSliderButton(x, y, width, 20, Component.empty(), value) {
            { updateMessage(); }
            @Override protected void updateMessage() {
                setMessage(Component.literal(label.getString() + " " + Math.round(this.value * 100) + "%"));
            }
            @Override protected void applyValue() { action.accept(this.value); }
        };
        addRenderableWidget(control);
    }

    private void controls(Row row, int y, MonitorMix mix) {
        y += layout.compact() ? 1 : 14;
        int right = left + panelWidth;
        if (row.header) {
            boolean all = mix.solo() == null && !mix.paused() && mix.selected().containsAll(row.tokens);
            var control = button(right - 66, y, 66, text(all ? "unselect" : "select"), text("side_hint"), () -> MonitorClient.selectAll(row.tokens));
            sideButtons.put(row.tokens, control);
            return;
        }
        var group = row.group;
        String token = group.token();
        boolean playerRow = row.speaker != null;
        int x = right - 58;
        if (!playerRow) {
            button(x, y, 58, text("speakers"), text("speaker_hint"), () -> { detail = token; page = 0; });
            x -= 4;
        } else x = right;
        int sliderWidth = layout.sliderWidth();
        x -= sliderWidth;
        var speaker = playerRow ? new MonitorMix.SpeakerKey(token, row.speaker.id()) : null;
        if (playerRow) slider(x, y, sliderWidth, mix.speakerVolumes().getOrDefault(speaker, 1D), Component.empty(), v -> MonitorClient.volume(speaker, v));
        else slider(x, y, sliderWidth, mix.volumes().getOrDefault(token, 1D), Component.empty(), v -> MonitorClient.volume(token, v));
        x -= 38;
        boolean muted = playerRow ? mix.mutedSpeakers().contains(speaker) : mix.muted().contains(token);
        button(x, y, 34, text(muted ? "mute_on" : "mute_short").withStyle(muted ? ChatFormatting.RED : ChatFormatting.WHITE),
                text(muted ? "unmute" : "mute"),
                () -> { if (playerRow) MonitorClient.muteSpeaker(speaker); else MonitorClient.mute(token); });
        x -= 38;
        boolean solo = playerRow ? speaker.equals(mix.onlySpeaker()) : token.equals(mix.solo()) && mix.onlySpeaker() == null;
        button(x, y, 34, text(solo ? "solo_on" : "solo_short").withStyle(solo ? ChatFormatting.GREEN : ChatFormatting.WHITE),
                text(solo ? (playerRow ? "whole_channel" : "unsolo") : "solo"),
                () -> { if (playerRow) MonitorClient.soloSpeaker(speaker); else MonitorClient.solo(token); });
        if (!playerRow) {
            var control = button(right - layout.channelControlsWidth(), y, 22, Component.literal(mix.selected().contains(token) ? "✓" : "+"), text("toggle"), () -> MonitorClient.toggle(token));
            selectionButtons.put(token, control);
        }
    }

    @Override public void tick() {
        if (!MonitorClient.allowed()) { onClose(); return; }
        if (!displayed.equals(MonitorClient.view().catalog())) rebuild();
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0) return super.mouseScrolled(x, y, horizontal, vertical);
        int next = Math.clamp(page + (vertical < 0 ? 1 : -1), 0, pages() - 1);
        if (next != page) { page = next; rebuild(); }
        return true;
    }

    @Override public void onClose() { minecraft.setScreen(parent); }

    private String fit(String value, int width) {
        return font.width(value) <= width ? value : font.plainSubstrByWidth(value, Math.max(0, width - font.width("…"))) + "…";
    }

    // Screen.render calls renderBackground before widgets on 1.21.1. Draw our labels here
    // so the vanilla background/blur runs exactly once and cannot cover the list.
    @Override public void renderBackground(GuiGraphics gui, int mouseX, int mouseY, float delta) {
        super.renderBackground(gui, mouseX, mouseY, delta);
        var mix = MonitorClient.view();
        var detailed = detail == null ? null : mix.group(detail);
        Component heading = detailed == null ? title : Component.literal(qualifiedGroup(detailed));
        gui.drawCenteredString(font, fit(heading.getString(), panelWidth), width / 2, 8, 0xFFFFFFFF);
        Component status = mix.paused() ? text("paused") : text("status", mix.effective().size());
        gui.drawCenteredString(font, fit(status.getString(), panelWidth), width / 2, 18, mix.paused() ? 0xFFFFAA55 : 0xFFBDBDBD);
        hover = mouseX >= left && mouseX < left + panelWidth && mouseY >= 7 && mouseY < 28
                ? (mouseY < 18 ? heading.getString() : status.getString()) : null;
        for (int i = page * perPage; i < Math.min(rows.size(), (page + 1) * perPage); i++) {
            Row row = rows.get(i);
            int y = firstY + (i % perPage) * layout.rowHeight();
            var group = row.group;
            gui.fill(left, y, left + panelWidth, y + layout.rowHeight() - 2, row.header ? 0xAA313131 : 0xAA161616);
            String name, description = "";
            int color = 0xFFFFFFFF;
            int labelWidth = panelWidth - 10;
            if (row.header) name = side(group).getString();
            else if (row.speaker == null) {
                name = qualifiedGroup(group);
                var active = group.speakers().stream().filter(s -> MonitorClient.speaking(group.token(), s.id())).map(MonitorScreen::speakerName).toList();
                description = active.isEmpty() ? (group.key().squad() != null && !group.speakers().isEmpty() ? memberNames(group)
                        : text("members", group.speakers().size()).getString()) : String.join(", ", active);
                if (group.normal()) description = text("normal").getString() + " · " + description;
                if (!active.isEmpty()) color = 0xFF66FF66;
            } else {
                name = speakerName(row.speaker);
                if (MonitorClient.speaking(group.token(), row.speaker.id())) color = 0xFF66FF66;
                if (group.normal()) description = text("normal").getString();
            }
            if (layout.compact()) {
                int controlsWidth = row.header ? 66 : row.speaker == null ? layout.channelControlsWidth() : layout.speakerControlsWidth();
                labelWidth = panelWidth - controlsWidth - 10;
                if (!description.isEmpty()) gui.drawString(font, fit(description, labelWidth), left + 5, y + 12, 0xFFBBBBBB, false);
            } else if (!description.isEmpty()) {
                int descriptionWidth = Math.min(labelWidth / 3, font.width(description));
                String shown = fit(description, descriptionWidth);
                gui.drawString(font, shown, left + panelWidth - 5 - font.width(shown), y + 3, 0xFFBBBBBB, false);
                labelWidth -= descriptionWidth + 5;
            }
            gui.drawString(font, fit(name, labelWidth), left + 5, y + 3, color, false);
            int tooltipWidth = layout.compact() ? labelWidth + 5 : panelWidth;
            int tooltipHeight = layout.compact() ? layout.rowHeight() : 13;
            if (mouseX >= left && mouseX < left + tooltipWidth && mouseY >= y && mouseY < y + tooltipHeight) {
                hover = description.isEmpty() ? name : name + " · " + description;
                if (!row.header && group.normal()) hover += "\n" + text("normal_hint").getString();
            }
        }
        if (rows.isEmpty()) gui.drawCenteredString(font, text("empty"), width / 2, firstY + 10, 0xFFAAAAAA);
        gui.drawCenteredString(font, (page + 1) + " / " + pages(), width / 2, height - 20, 0xFFFFFFFF);
    }

    @Override public void render(GuiGraphics gui, int mouseX, int mouseY, float delta) {
        var mix = MonitorClient.view();
        selectionButtons.forEach((token, control) -> control.setMessage(Component.literal(mix.selected().contains(token) ? "✓" : "+")));
        sideButtons.forEach((tokens, control) -> control.setMessage(text(mix.solo() == null && !mix.paused()
                && mix.selected().containsAll(tokens) ? "unselect" : "select")));
        super.render(gui, mouseX, mouseY, delta);
        if (hover != null) gui.renderTooltip(font, font.split(Component.literal(hover), Math.min(panelWidth - 10, 300)), mouseX, mouseY);
    }

    @Override public boolean isPauseScreen() { return false; }
}
