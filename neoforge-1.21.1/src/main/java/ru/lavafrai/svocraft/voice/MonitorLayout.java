package ru.lavafrai.svocraft.voice;

/** Minecraft GUI units; independent of the window's physical pixel scale. */
public record MonitorLayout(int width, int height) {
    public static final int FIRST_ROW = 54;
    public static final int BOTTOM_SPACE = 32;

    public int panelWidth() { return Math.min(570, width - 16); }
    public int left() { return (width - panelWidth()) / 2; }
    public boolean compact() { return panelWidth() >= 430; }
    public int rowHeight() { return compact() ? 24 : 36; }
    public int rows() { return Math.max(1, (height - FIRST_ROW - BOTTOM_SPACE) / rowHeight()); }
    public int sliderWidth() { return Math.min(72, Math.max(48, panelWidth() / 5)); }
    public int masterWidth() { return Math.min(126, panelWidth() - 142); }
    public int channelControlsWidth() { return 58 + 4 + sliderWidth() + 38 + 38 + 26; }
    public int speakerControlsWidth() { return sliderWidth() + 38 + 38; }
}
