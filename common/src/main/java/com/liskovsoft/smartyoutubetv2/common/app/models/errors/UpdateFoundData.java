package com.liskovsoft.smartyoutubetv2.common.app.models.errors;

import java.util.List;

/**
 * Data of the pinned "Update" section: the new version and its changelog, and the install action.<br/>
 * A type of its own so the views can tell the long changelog from the short error messages: they show Install update at the top,
 * then the heading and the changes apart, left-justified, the changes scrolled.
 */
public abstract class UpdateFoundData implements ErrorFragmentData {
    /**
     * Before each change where the changes are lines of a text
     */
    public static final String CHANGE_PREFIX = "- ";

    /**
     * The app and its new version, e.g. "Electric Eel 32.80.9.2 Changelog"
     */
    public abstract String getTitle();

    /**
     * The changes of the new version, one entry each, never null
     */
    public abstract List<String> getChanges();

    /**
     * The heading and the changes as one text, a change a line
     */
    @Override
    public String getMessage() {
        StringBuilder message = new StringBuilder(getTitle()).append(':');

        for (String change : getChanges()) {
            message.append('\n').append(CHANGE_PREFIX).append(change);
        }

        return message.toString();
    }
}
