package com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class OptionCategory {
    /**
     * The items of a list that's put in order (see {@link #reorderList})
     */
    public interface OnReorder {
        /**
         * @param items all of them, in their new order
         */
        void onReorder(List<OptionItem> items);
    }

    public static OptionCategory radioList(CharSequence title, List<OptionItem> items) {
        return new OptionCategory(title, items, TYPE_RADIO_LIST);
    }

    public static OptionCategory checkedList(CharSequence title, List<OptionItem> items) {
        return new OptionCategory(title, items, TYPE_CHECKBOX_LIST);
    }

    /**
     * A checked list whose items are each a switch (see {@link OptionItem#setToggle}): settings of their own, not choices of one
     * setting. Notes, separators, labels, menus and radio items keep their own rows.
     */
    public static OptionCategory toggleList(CharSequence title, List<OptionItem> items) {
        return checkedList(title, markToggles(items));
    }

    /**
     * See {@link #toggleList(CharSequence, List)}
     */
    public static OptionCategory toggleList(int id, CharSequence title, List<OptionItem> items) {
        return from(id, TYPE_CHECKBOX_LIST, title, markToggles(items));
    }

    private static List<OptionItem> markToggles(List<OptionItem> items) {
        for (OptionItem item : items) {
            if (!item.isNote() && !item.isSeparator() && !item.isLabel() && !item.isMenu() && item.getRadio() == null) {
                item.setToggle(true);
            }
        }

        return items;
    }

    public static OptionCategory stringList(CharSequence title, List<OptionItem> items) {
        return new OptionCategory(title, items, TYPE_STRING_LIST);
    }

    /**
     * Its items are moved up and down: one is picked up and moved to its place. Told of the new order at each move.
     */
    public static OptionCategory reorderList(CharSequence title, List<OptionItem> items, OnReorder onReorder) {
        return new OptionCategory(title, items, TYPE_REORDER_LIST, -1, null, onReorder);
    }

    public static OptionCategory longText(CharSequence title, OptionItem item) {
        return longText(title, item, true);
    }

    /**
     * @param isLinkified its addresses and time codes are links (e.g. not in JSON, where a name like OMX.google reads as one)
     */
    public static OptionCategory longText(CharSequence title, OptionItem item, boolean isLinkified) {
        return new OptionCategory(title, Collections.singletonList(item), TYPE_LONG_TEXT, -1, null, null, isLinkified);
    }

    public static OptionCategory chat(CharSequence title, OptionItem item) {
        return new OptionCategory(title, Collections.singletonList(item), TYPE_CHAT);
    }

    /**
     * @param subtitle on its own line under the title (e.g. the number of comments), null for none
     */
    public static OptionCategory comments(CharSequence title, CharSequence subtitle, OptionItem item) {
        return new OptionCategory(title, Collections.singletonList(item), TYPE_COMMENTS, -1, null, null, true, subtitle);
    }

    /**
     * A QR code with its title above it. Nothing to press.
     *
     * @param text e.g. an address, made into the code on the device (see QrCodeEncoder): shown at once, offline too
     */
    public static OptionCategory qrCode(CharSequence title, String text) {
        return new OptionCategory(title, Collections.<OptionItem>emptyList(), TYPE_QR_CODE, -1, text);
    }

    public static OptionCategory singleSwitch(OptionItem item) {
        ArrayList<OptionItem> items = new ArrayList<>();
        items.add(item);
        return new OptionCategory(null, items, TYPE_SINGLE_SWITCH);
    }

    public static OptionCategory singleButton(OptionItem item) {
        ArrayList<OptionItem> items = new ArrayList<>();
        items.add(item);
        return new OptionCategory(null, items, TYPE_SINGLE_BUTTON);
    }

    /**
     * The first item of a checked list, when all the others require it (see {@link OptionItem#setRequired}), e.g. the auto frame rate's
     * switch: with it off, the others do nothing. Null: none.
     */
    public OptionItem getMaster() {
        if (type != TYPE_CHECKBOX_LIST || options == null || options.size() < 2) {
            return null;
        }

        OptionItem master = options.get(0);

        for (OptionItem item : options.subList(1, options.size())) {
            if (item.getRequired() == null || !Arrays.asList(item.getRequired()).contains(master)) {
                return null;
            }
        }

        return master;
    }

    public boolean isMasterOff() {
        OptionItem master = getMaster();

        return master != null && !master.isSelected();
    }

    public static OptionCategory from(int id, int type, CharSequence title, List<OptionItem> options) {
        return new OptionCategory(title, options, type, id);
    }

    public static OptionCategory from(int id, int type, CharSequence title, OptionItem option) {
        return new OptionCategory(title, Collections.singletonList(option), type, id);
    }

    private OptionCategory(CharSequence title, List<OptionItem> options, int type) {
        this(title, options, type, -1);
    }

    private OptionCategory(CharSequence title, List<OptionItem> options, int type, int id) {
        this(title, options, type, id, null);
    }

    private OptionCategory(CharSequence title, List<OptionItem> options, int type, int id, String qrCodeText) {
        this(title, options, type, id, qrCodeText, null);
    }

    private OptionCategory(CharSequence title, List<OptionItem> options, int type, int id, String qrCodeText, OnReorder onReorder) {
        this(title, options, type, id, qrCodeText, onReorder, true);
    }

    private OptionCategory(CharSequence title, List<OptionItem> options, int type, int id, String qrCodeText, OnReorder onReorder,
                           boolean isLinkified) {
        this(title, options, type, id, qrCodeText, onReorder, isLinkified, null);
    }

    private OptionCategory(CharSequence title, List<OptionItem> options, int type, int id, String qrCodeText, OnReorder onReorder,
                           boolean isLinkified, CharSequence subtitle) {
        this.id = id;
        this.type = type;
        this.title = title;
        this.options = options;
        this.qrCodeText = qrCodeText;
        this.onReorder = onReorder;
        this.isLinkified = isLinkified;
        this.subtitle = subtitle;
    }

    /**
     * A radio list with nothing to pick, each of its choices greyed out (e.g. Network engine while something needs OkHttp): the row
     * that opens it is greyed out too
     */
    public boolean isLocked() {
        if (type != TYPE_RADIO_LIST || options == null) {
            return false;
        }

        boolean hasChoices = false;

        for (OptionItem item : options) {
            if (item.isNote() || item.isSeparator() || item.isLabel()) {
                continue;
            }

            if (item.isEnabled()) {
                return false;
            }

            hasChoices = true;
        }

        return hasChoices;
    }

    public static final int TYPE_RADIO_LIST = 0;
    public static final int TYPE_CHECKBOX_LIST = 1;
    public static final int TYPE_SINGLE_SWITCH = 2;
    public static final int TYPE_SINGLE_BUTTON = 3;
    public static final int TYPE_STRING_LIST = 4;
    public static final int TYPE_LONG_TEXT = 5;
    public static final int TYPE_CHAT = 6;
    public static final int TYPE_COMMENTS = 7;
    public static final int TYPE_QR_CODE = 8;
    public static final int TYPE_REORDER_LIST = 9;
    public final int id;
    public final int type;
    public final CharSequence title;
    public final List<OptionItem> options;
    /**
     * Of {@link #TYPE_QR_CODE}, null for the others
     */
    public final String qrCodeText;
    /**
     * Of {@link #TYPE_REORDER_LIST}, null for the others
     */
    public final OnReorder onReorder;
    /**
     * Of {@link #TYPE_LONG_TEXT}: its addresses and time codes are links
     */
    public final boolean isLinkified;
    /**
     * Of {@link #TYPE_COMMENTS}: the line under the title (the number of comments), null for none and for the others
     */
    public final CharSequence subtitle;
}
