package wato.mod.chatplusplus;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.graphics.Colors;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.GlyphLayout;
import arc.scene.Element;
import arc.scene.ui.layout.Cell;
import arc.struct.ObjectMap;
import arc.util.Log;
import arc.input.KeyBind.Axis;
import arc.input.KeyCode;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.Label;
import arc.scene.ui.ImageButton;
import arc.scene.ui.TextField;
import arc.scene.ui.TextButton;
import arc.scene.ui.TextButton.TextButtonStyle;
import arc.scene.ui.Tooltip;
import arc.scene.ui.layout.Table;
import arc.scene.event.InputEvent;
import arc.scene.event.InputListener;
import arc.struct.ObjectIntMap;
import arc.scene.ui.layout.Scl;
import mindustry.Vars;
import mindustry.game.EventType.ClientLoadEvent;
import mindustry.gen.Iconc;
import mindustry.input.Binding;
import mindustry.mod.Mod;
import mindustry.ui.Fonts;
import mindustry.ui.Styles;
import mindustry.ui.fragments.ChatFragment;

import java.util.TreeSet;
import java.util.TreeMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import java.lang.reflect.Field;
import java.util.Locale;

public class chatplusplus extends Mod {
    private static final int columns = 7;
    private static final float iconCell = 38f;
    private static final float pickerWidth = columns * 42f + 8f;
    private static final float pickerHeight = 252f;

    private ChatFragment chat;
    private TextField chatField;
    private Label chatPrompt;
    private ImageButton uploadButton;
    private Table overlay;
    private Table picker;
    private Table colorToolbar;
    private Table colorGrid;
    private int colorSelectionStart = -1;
    private int colorSelectionEnd = -1;
    private String colorSelectionText;
    private boolean colorToolbarRequested;
    private Table grid;
    private TextField searchField;
    private ScrollPane emojiScroll;
    private TextButton openButton;
    private boolean pickerOpen;
    private Axis savedChatScroll;
    private Axis blockedChatScroll;
    private final TreeSet<String> emojiNames = new TreeSet<>();
    private final Vec2 fieldPosition = new Vec2();
    private final GlyphLayout prefixLayout = new GlyphLayout();

    public chatplusplus() {
        Events.on(ClientLoadEvent.class, event -> Core.app.post(this::installPicker));
    }

    private void installPicker() {
        try {
            installPickerInternal();
        } catch (Throwable failure) {
            Log.err("Emoji Picker: unexpected failure while installing the chat picker.", failure);
        }
    }

    private void installPickerInternal() {
        if (Core.scene == null || Core.scene.root == null || Vars.ui == null || Vars.ui.chatfrag == null) {
            Log.warn("Emoji Picker: UI was not ready during client load; button was not installed.");
            return;
        }

        chat = Vars.ui.chatfrag;
        chatField = findChatField(chat);
        if (chatField == null) {
            Log.warn("Emoji Picker: could not find the chat input field; button was not installed.");
            return;
        }
        chatField.addListener(new InputListener() {
            @Override
            public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
                if (button == KeyCode.mouseRight) {
                    colorToolbarRequested = false;
                    captureColorSelection();
                    colorToolbarRequested = colorSelectionText != null;
                }
                return false;
            }
        });
        for (arc.scene.Element child : chat.getChildren()) {
            if (chatPrompt == null && child instanceof Label && ">".equals(((Label)child).getText().toString().trim())) {
                chatPrompt = (Label)child;
            }else if (uploadButton == null && child instanceof ImageButton) {
                uploadButton = (ImageButton)child;
            }
        }
        if (chatPrompt == null) {
            Log.warn("Emoji Picker: could not find the chat prompt; button was not installed.");
            return;
        }

        overlay = new Table();
        overlay.setFillParent(true);
        overlay.update(this::updateOverlay);

        TextButtonStyle openStyle = new TextButtonStyle(Styles.defaultt);
        openStyle.up = null;
        openStyle.down = null;
        openStyle.over = null;
        openStyle.checked = null;
        openStyle.checkedOver = null;
        openStyle.disabled = null;
        openButton = new TextButton(emojiGlyph("bookOpen"), openStyle);
        openButton.setSize(Scl.scl(27f), Scl.scl(25f));
        openButton.addListener(new Tooltip(tip -> {
            tip.background(Styles.black8);
            tip.add("Emoji picker").pad(4f);
        }));
        openButton.clicked(() -> {
            setPickerOpen(!pickerOpen);
            if (pickerOpen) picker.toFront();
            Core.scene.setKeyboardFocus(chatField);
        });

        picker = buildPicker();
        picker.setSize(Scl.scl(pickerWidth), Scl.scl(pickerHeight));
        picker.visible = false;
        colorToolbar = buildColorToolbar();
        colorToolbar.visible = false;

        overlay.addChild(openButton);
        overlay.addChild(picker);
        overlay.addChild(colorToolbar);
        Core.scene.root.addChild(overlay);

        // Apply chat layout changes only after the picker is fully installed.
        chat.marginLeft(34f);
        Cell<?> chatFieldCell = chat.getCell(chatField);
        if (chatFieldCell != null) chatFieldCell.padLeft(4f);
        else Log.warn("Emoji Picker: chat input cell was not found; chat spacing was not adjusted.");
        if (uploadButton != null && chat.getCell(uploadButton) != null) {
            chat.getCell(uploadButton).padRight(1f);
        }
    }

    private Table buildColorToolbar() {
        Table toolbar = new Table(Styles.black8);
        colorGrid = new Table();
        colorGrid.top().left();
        colorGrid.defaults().size(20f).pad(2f);
        TreeMap<String, Color> byNormalizedName = new TreeMap<>();
        for (ObjectMap.Entry<String, Color> entry : Colors.getColors().entries()) {
            String colorName = entry.key.toLowerCase(Locale.ROOT);
            String normalizedName = colorName.replace(" ", "").replace("_", "");
            if (normalizedName.equals("clear") || Colors.get(normalizedName) == null) continue;
            byNormalizedName.putIfAbsent(normalizedName, new Color(entry.value));
        }
        TreeMap<String, String> namesByHex = new TreeMap<>();
        TreeMap<String, Boolean> canonicalByHex = new TreeMap<>();
        TreeMap<String, Color> colorByHex = new TreeMap<>();
        for (Map.Entry<String, Color> entry : byNormalizedName.entrySet()) {
            String hex = entry.getValue().toString().toLowerCase(Locale.ROOT);
            Color uppercaseAlias = Colors.get(entry.getKey().toUpperCase(Locale.ROOT));
            boolean canonical = uppercaseAlias != null && uppercaseAlias.toString().equalsIgnoreCase(hex);
            if (!namesByHex.containsKey(hex) || (canonical && !canonicalByHex.get(hex))) {
                namesByHex.put(hex, entry.getKey());
                canonicalByHex.put(hex, canonical);
                colorByHex.put(hex, entry.getValue());
            }
        }
        TreeMap<String, Color> palette = new TreeMap<>();
        for (Map.Entry<String, String> entry : namesByHex.entrySet()) palette.put(entry.getValue(), colorByHex.get(entry.getKey()));
        List<Map.Entry<String, Color>> sortedColors = new ArrayList<>(palette.entrySet());
        sortedColors.sort((first, second) -> {
            Color a = first.getValue(), b = second.getValue();
            float aHue = a.saturation() < 0.06f ? 360f : a.hue();
            float bHue = b.saturation() < 0.06f ? 360f : b.hue();
            int hueOrder = Float.compare(aHue, bHue);
            if (hueOrder != 0) return hueOrder;
            int saturationOrder = Float.compare(b.saturation(), a.saturation());
            if (saturationOrder != 0) return saturationOrder;
            int brightnessOrder = Float.compare(b.value(), a.value());
            return brightnessOrder != 0 ? brightnessOrder : first.getKey().compareTo(second.getKey());
        });
        int colorIndex = 0;
        for (Map.Entry<String, Color> entry : sortedColors) {
            String colorName = entry.getKey();
            ColorSwatch swatch = new ColorSwatch(entry.getValue());
            swatch.addListener(new Tooltip(tip -> {
                tip.background(Styles.black8);
                tip.add(colorName).pad(4f);
            }));
            swatch.clicked(() -> applyColor(colorName));
            colorGrid.add(swatch);
            if (++colorIndex % 9 == 0) colorGrid.row();
        }
        int rows = Math.max(1, (colorIndex + 8) / 9);
        toolbar.add(colorGrid).size(9f * 24f, rows * 24f).pad(4f);
        toolbar.pack();
        return toolbar;
    }

    private void applyColor(String colorName) {
        String selected = colorSelectionText;
        if (selected == null || selected.isEmpty()) return;
        int start = Math.min(colorSelectionStart, colorSelectionEnd);
        int end = Math.max(colorSelectionStart, colorSelectionEnd);
        String text = chatField.getText();
        if (start < 0 || end < start || end > text.length() || !text.substring(start, end).equals(selected)) return;
        String replacement = "[" + colorName.toLowerCase(Locale.ROOT) + "]" + selected + "[]";
        int maxLength = chatField.getMaxLength();
        if (maxLength > 0 && text.length() - (end - start) + replacement.length() > maxLength) return;
        chatField.setText(text.substring(0, start) + replacement + text.substring(end));
        chatField.setCursorPosition(start + replacement.length());
        chatField.clearSelection();
        colorSelectionText = null;
        colorToolbarRequested = false;
        Core.scene.setKeyboardFocus(chatField);
    }

    private static class ColorSwatch extends Element {
        private final Color color;

        ColorSwatch(Color color) {
            this.color = color;
            setSize(Scl.scl(16f), Scl.scl(16f));
        }

        @Override
        public void draw() {
            Draw.color(color);
            Fill.rect(x + getWidth() / 2f, y + getHeight() / 2f, getWidth() - Scl.scl(2f), getHeight() - Scl.scl(2f));
            Draw.reset();
        }
    }

    private Table buildPicker() {
        Table panel = new Table(Styles.black8);
        grid = new Table();
        grid.top().left();
        emojiScroll = new ScrollPane(grid, Styles.noBarPane);
        emojiScroll.setScrollingDisabled(true, false);
        emojiScroll.setFadeScrollBars(false);
        emojiScroll.setOverscroll(false, false);

        for (ObjectIntMap.Entry<String> entry : Iconc.codes.entries()) {
            if (entry.key != null) emojiNames.add(entry.key);
        }

        // Fonts also registers aliases accepted by the chat parser, such as alternate team names.
        try {
            Field iconsField = Fonts.class.getDeclaredField("stringIcons");
            iconsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            ObjectMap<String, String> fontIcons = (ObjectMap<String, String>)iconsField.get(null);
            for (ObjectMap.Entry<String, String> entry : fontIcons.entries()) {
                if (entry.key != null && entry.value != null && !entry.value.isEmpty()) emojiNames.add(entry.key);
            }
        } catch (ReflectiveOperationException | SecurityException e) {
            Log.warn("Emoji Picker: font aliases unavailable; using Iconc names only. @", e.getMessage());
        }

        searchField = new TextField("", Styles.defaultField);
        searchField.changed(this::rebuildGrid);

        Table searchRow = new Table();
        searchRow.add(new Label(emojiGlyph("zoom"), Styles.defaultLabel))
            .size(20f).padLeft(3f).padRight(3f);
        searchRow.add(searchField).growX().height(32f).padRight(3f);
        panel.add(searchRow).width(pickerWidth - 12f).height(32f).pad(4f).row();
        searchField.setMessageText("Search");
        panel.add(emojiScroll).size(pickerWidth - 8f, pickerHeight - 48f).pad(4f);
        panel.pack();
        rebuildGrid();
        return panel;
    }

    private void rebuildGrid() {
        grid.clearChildren();
        String query = searchField.getText().trim().toLowerCase(Locale.ROOT);
        int index = 0;
        for (String name : emojiNames) {
            if (!query.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(query)) continue;
            String glyph = Fonts.getUnicodeStr(name);
            if (glyph == null || glyph.isEmpty()) {
                int code = Iconc.codes.get(name, -1);
                if (code < 0) continue;
                glyph = Character.toString((char)code);
            }

            String glyphValue = glyph;
            // Render through the same default font glyph path chat uses. Large-icon atlas
            // lookups can substitute a fallback texture for some valid chat emoji.
            TextButton button = new TextButton(glyphValue, Styles.defaultt);
            button.addListener(new Tooltip(tip -> {
                tip.background(Styles.black8);
                tip.add(name).pad(4f);
            }));
            button.clicked(() -> insertGlyph(glyphValue));
            grid.add(button).size(iconCell).pad(2f);

            index++;
            if (index % columns == 0) grid.row();
        }
        grid.invalidateHierarchy();
        emojiScroll.setScrollY(0f);
    }

    private TextField findChatField(ChatFragment fragment) {
        Class<?> type = fragment.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField("chatfield");
                field.setAccessible(true);
                return (TextField)field.get(fragment);
            } catch (NoSuchFieldException e) {
                type = type.getSuperclass();
            } catch (ReflectiveOperationException | SecurityException e) {
                Log.warn("Emoji Picker: could not access the chat input field. @", e.getMessage());
                return null;
            }
        }
        return null;
    }

    private void setPickerOpen(boolean open) {
        pickerOpen = open;
        if (open && blockedChatScroll == null) {
            savedChatScroll = Binding.chatScroll.value;
            blockedChatScroll = new Axis(KeyCode.unknown);
            Binding.chatScroll.value = blockedChatScroll;
        }else if (!open && blockedChatScroll != null) {
            if (Binding.chatScroll.value == blockedChatScroll) Binding.chatScroll.value = savedChatScroll;
            savedChatScroll = null;
            blockedChatScroll = null;
        }
    }

    private String emojiGlyph(String name) {
        String glyph = Fonts.getUnicodeStr(name);
        if (glyph != null && !glyph.isEmpty()) return glyph;
        int code = Iconc.codes.get(name, -1);
        return code < 0 ? "" : Character.toString((char)code);
    }

    private void insertGlyph(String glyph) {
        String text = chatField.getText();
        int start = chatField.getCursorPosition();
        int end = start;
        String selection = chatField.getSelection();
        if (selection != null && !selection.isEmpty()) {
            int anchor = chatField.getSelectionStart();
            int cursor = chatField.getCursorPosition();
            start = Math.min(anchor, cursor);
            end = Math.max(anchor, cursor);
            if (start < 0 || end > text.length()) return;
        }

        chatField.setText(text.substring(0, start) + glyph + text.substring(end));
        chatField.setCursorPosition(start + glyph.length());
        chatField.clearSelection();
        Core.scene.setKeyboardFocus(chatField);
    }

    private void updateOverlay() {
        if (chat == null || chatField == null) return;

        boolean chatShown = chat.visible && chat.shown();
        openButton.visible = chatShown;
        if (!chatShown) setPickerOpen(false);
        picker.visible = chatShown && pickerOpen;

        String selectedText = chatField.getSelection();
        if (selectedText == null || selectedText.isEmpty()) {
            colorToolbarRequested = false;
            colorSelectionText = null;
        } else if (colorToolbarRequested) {
            captureColorSelection();
        }
        colorToolbar.visible = chatShown && colorToolbarRequested && colorSelectionText != null;
        if (!chatShown) {
            colorToolbarRequested = false;
            colorSelectionText = null;
        }

        fieldPosition.set(0f, 0f);
        Element anchor = uploadButton == null ? chatPrompt : uploadButton;
        anchor.localToStageCoordinates(fieldPosition);
        float buttonWidth = openButton.getWidth();
        float buttonX = fieldPosition.x - buttonWidth - Scl.scl(4f);
        float buttonY = fieldPosition.y + (anchor.getHeight() - openButton.getHeight()) / 2f;
        openButton.setPosition(buttonX, buttonY);

        float pickerX = Mathf.clamp(buttonX, Scl.scl(4f), Core.graphics.getWidth() - picker.getWidth() - Scl.scl(4f));
        float pickerY = fieldPosition.y + chatField.getHeight() + Scl.scl(6f);
        pickerY = Mathf.clamp(pickerY, Scl.scl(4f), Core.graphics.getHeight() - picker.getHeight() - Scl.scl(4f));
        picker.setPosition(pickerX, pickerY);
        fieldPosition.set(0f, 0f);
        chatField.localToStageCoordinates(fieldPosition);
        if (colorToolbar.visible) {
            String fieldText = chatField.getText();
            int selectionStart = Math.min(Math.max(colorSelectionStart, 0), fieldText.length());
            prefixLayout.setText(chatField.getStyle().font, fieldText.substring(0, selectionStart));
            float selectionX = fieldPosition.x + Scl.scl(5f) + prefixLayout.width;
            float toolbarX = Mathf.clamp(selectionX - colorToolbar.getWidth() / 2f,
                Scl.scl(4f), Core.graphics.getWidth() - colorToolbar.getWidth() - Scl.scl(4f));
            float toolbarY = fieldPosition.y + chatField.getHeight() + Scl.scl(4f);
            colorToolbar.setPosition(toolbarX,
                Mathf.clamp(toolbarY, Scl.scl(4f), Core.graphics.getHeight() - colorToolbar.getHeight() - Scl.scl(4f)));
        }
    }

    private void captureColorSelection() {
        String selected = chatField.getSelection();
        if (selected == null || selected.isEmpty()) return;
        String text = chatField.getText();
        int anchor = chatField.getSelectionStart();
        int cursor = chatField.getCursorPosition();
        int start = Math.min(anchor, cursor);
        int end = Math.max(anchor, cursor);
        if (start < 0 || end > text.length() || end - start != selected.length()) return;
        colorSelectionText = selected;
        colorSelectionStart = start;
        colorSelectionEnd = end;
    }
}

