package com.liskovsoft.smartyoutubetv2.common.app.models.errors;

import java.util.List;
import java.util.Map;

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
     * The changes of each version newer than the installed one, under its name, the newest first, never null: each version is shown
     * as its name, its changes under it, and an empty line before the next version
     */
    public abstract Map<String, List<String>> getChangesByVersion();

    /**
     * The heading and the changes as one text: each version's name, then its changes a line each, an empty line between versions
     */
    @Override
    public String getMessage() {
        StringBuilder message = new StringBuilder(getTitle()).append(':');

        boolean isFirst = true;

        for (Map.Entry<String, List<String>> version : getChangesByVersion().entrySet()) {
            message.append(isFirst ? "\n" : "\n\n").append(version.getKey());
            isFirst = false;

            for (String change : version.getValue()) {
                message.append('\n').append(CHANGE_PREFIX).append(change);
            }
        }

        return message.toString();
    }
}
