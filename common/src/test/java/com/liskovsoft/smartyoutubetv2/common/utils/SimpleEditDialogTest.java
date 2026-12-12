package com.liskovsoft.smartyoutubetv2.common.utils;

import android.widget.EditText;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

/**
 * An IPv4 address's field: the keyboard's number pad, and an address typed on it whole. A pasted text in one line.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SimpleEditDialogTest {
    private EditText mField;

    @Before
    public void setUp() {
        mField = new EditText(RuntimeEnvironment.getApplication());
        SimpleEditDialog.setCharacters(mField, SimpleEditDialog.IPV4_CHARACTERS, SimpleEditDialog.IPV4_INPUT_TYPE);
    }

    /**
     * What the keyboard is told: its number pad, with the dot
     */
    @Test
    public void theKeyboardIsTheNumberPad() {
        assertEquals(SimpleEditDialog.IPV4_INPUT_TYPE, mField.getInputType());
    }

    /**
     * The number pad's own filter takes one dot: 192.0.2.1 would end as 192.021
     */
    @Test
    public void anAddressKeepsEachOfItsDots() {
        typeKeys("192.0.2.1");

        assertEquals("192.0.2.1", mField.getText().toString());
    }

    /**
     * Pasted or typed, what isn't in an IPv4 address is left out
     */
    @Test
    public void lettersAndColonsAreLeftOut() {
        mField.getText().append("dns 1.1.1.1: a,b");

        assertEquals("1.1.1.1", mField.getText().toString());
    }

    /**
     * A pasted text is one line, as the fields are
     */
    @Test
    public void aPastedTextIsOneLine() {
        assertEquals("http://host:8080/path", SimpleEditDialog.toOneLine(" http://host:8080/path \n", SimpleEditDialog.LINE_SEPARATOR));
        assertEquals("a b c", SimpleEditDialog.toOneLine("a\r\n  b\n\n c", SimpleEditDialog.LINE_SEPARATOR));
        assertEquals("", SimpleEditDialog.toOneLine(" \n ", SimpleEditDialog.LINE_SEPARATOR));
        assertEquals("", SimpleEditDialog.toOneLine(null, SimpleEditDialog.LINE_SEPARATOR));
    }

    /**
     * In a list's field each line of a pasted list stays an item, the blank ones left out
     */
    @Test
    public void aPastedListKeepsItsLinesAsItems() {
        assertEquals("Keyword 1, Keyword xyz 2, abc 3",
                SimpleEditDialog.toOneLine("\nKeyword 1\nKeyword xyz 2\r\n\n  abc 3\n", SimpleEditDialog.LIST_LINE_SEPARATOR));
    }

    /**
     * As a keyboard commits them: one at a time, each through the field's filters
     */
    private void typeKeys(String keys) {
        for (char key : keys.toCharArray()) {
            mField.getText().insert(mField.getText().length(), String.valueOf(key));
        }
    }
}
