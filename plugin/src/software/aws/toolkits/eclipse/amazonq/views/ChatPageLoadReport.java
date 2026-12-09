// Copyright 2024 Amazon.com, Inc. or its affiliates. All Rights Reserved.
// SPDX-License-Identifier: Apache-2.0

package software.aws.toolkits.eclipse.amazonq.views;

import java.util.Map;
import java.util.Optional;

/**
 * What the chat page reported about one of its script files or its policy, described for the log.
 */
public record ChatPageLoadReport(Level level, String text) {

    public enum Level {
        ERROR, WARN
    }

    private static final int MAX_VALUE_LENGTH = 200;

    /**
     * Describes the params of a load report from the chat page, or returns empty when they are not a known report.
     * The reported values come from the page, so they are shortened and limited to printable characters.
     */
    public static Optional<ChatPageLoadReport> describe(final Object params) {
        if (!(params instanceof Map<?, ?> report) || !(report.get("source") instanceof String source)) {
            return Optional.empty();
        }

        switch (source) {
            case "chatUiScript":
                return Optional.of(new ChatPageLoadReport(Level.ERROR, "the Chat UI script did not load"));
            case "chatUiNotDefined":
                return Optional.of(new ChatPageLoadReport(Level.ERROR,
                        "the Chat UI script loaded without defining the Chat UI"));
            case "policy":
                return Optional.of(new ChatPageLoadReport(Level.WARN, String.format(
                        "the page policy did not allow \"%s\" (%s)",
                        printable(report.get("blockedUri")), printable(report.get("directive")))));
            default:
                return Optional.empty();
        }
    }

    private static String printable(final Object value) {
        if (!(value instanceof String text)) {
            return "";
        }
        String shortened = text.split("[?#]", 2)[0].replaceAll("[^\\x20-\\x7e]", "?");
        return shortened.length() > MAX_VALUE_LENGTH ? shortened.substring(0, MAX_VALUE_LENGTH) : shortened;
    }

}
