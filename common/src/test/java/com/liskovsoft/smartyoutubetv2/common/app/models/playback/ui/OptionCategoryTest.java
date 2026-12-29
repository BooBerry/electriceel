package com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class OptionCategoryTest {
    @Test
    public void toggleList_itemsAreSwitches() {
        OptionItem first = UiOptionItem.from("First", option -> {}, true);
        OptionItem second = UiOptionItem.from("Second", "A description", option -> {}, false);

        OptionCategory category = OptionCategory.toggleList("Title", new ArrayList<>(Arrays.asList(first, second)));

        assertEquals(OptionCategory.TYPE_CHECKBOX_LIST, category.type);
        assertEquals("Title", category.title);
        assertEquals(-1, category.id);
        assertTrue(first.isToggle());
        assertTrue(second.isToggle());
    }

    @Test
    public void toggleList_keepsItsId() {
        OptionItem item = UiOptionItem.from("Item", option -> {}, false);

        OptionCategory category = OptionCategory.toggleList(42, "Title", new ArrayList<>(Arrays.asList(item)));

        assertEquals(OptionCategory.TYPE_CHECKBOX_LIST, category.type);
        assertEquals(42, category.id);
        assertTrue(item.isToggle());
    }

    /**
     * Rows without a check of their own, and radio items, stay what they are
     */
    @Test
    public void toggleList_notTheRowsWithoutACheck() {
        OptionItem note = UiOptionItem.from("Note");
        note.setNote(true);
        OptionItem separator = UiOptionItem.from("Separator");
        separator.setSeparator(true);
        OptionItem label = UiOptionItem.from("Label");
        label.setLabel(true);
        OptionItem menu = UiOptionItem.from("Menu", option -> {});
        menu.setMenu(true);
        OptionItem radio = UiOptionItem.from("Radio", option -> {}, false);
        OptionItem other = UiOptionItem.from("Other", option -> {}, false);
        radio.setRadio(other);
        List<OptionItem> items = new ArrayList<>(Arrays.asList(note, separator, label, menu, radio, other));

        OptionCategory category = OptionCategory.toggleList("Title", items);

        assertSame(items, category.options);
        assertFalse(note.isToggle());
        assertFalse(separator.isToggle());
        assertFalse(label.isToggle());
        assertFalse(menu.isToggle());
        assertFalse(radio.isToggle());
        assertTrue(other.isToggle());
    }

    /**
     * Each choice greyed out: nothing to pick. A note isn't a choice.
     */
    @Test
    public void radioList_isLockedWithEachChoiceGreyedOut() {
        OptionItem first = UiOptionItem.from("First", option -> {}, true);
        OptionItem second = UiOptionItem.from("Second", option -> {}, false);
        OptionItem note = UiOptionItem.from("Note");
        note.setNote(true);
        OptionCategory list = OptionCategory.radioList("Title", new ArrayList<>(Arrays.asList(first, second, note)));

        first.setEnabled(false);
        assertFalse("One can be picked", list.isLocked());

        second.setEnabled(false);
        assertTrue(list.isLocked());

        assertFalse("No choices", OptionCategory.radioList("Title", new ArrayList<>(Arrays.asList(note))).isLocked());
    }

    @Test
    public void checkedList_keepsItsCheckboxes() {
        OptionItem item = UiOptionItem.from("Item", option -> {}, false);

        OptionCategory.checkedList("Title", new ArrayList<>(Arrays.asList(item)));

        assertFalse(item.isToggle());
    }
}
