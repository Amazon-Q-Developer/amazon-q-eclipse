// Copyright 2024 Amazon.com, Inc. or its affiliates. All Rights Reserved.
// SPDX-License-Identifier: Apache-2.0

package software.aws.toolkits.eclipse.amazonq.views;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import software.aws.toolkits.eclipse.amazonq.views.ChatPageLoadReport.Level;

public final class ChatPageLoadReportTest {

    private static final int LONG_VALUE_LENGTH = 300;
    private static final int SHORTENED_LENGTH = 200;
    private static final int NUMBER = 5;

    @Test
    void describesTheChatUiScriptThatDidNotLoad() {
        assertEquals(Optional.of(new ChatPageLoadReport(Level.ERROR, "the Chat UI script did not load")),
                ChatPageLoadReport.describe(Map.of("source", "chatUiScript")));
    }

    @Test
    void describesTheChatUiScriptThatDidNotDefineTheChatUi() {
        assertEquals(
                Optional.of(new ChatPageLoadReport(Level.ERROR, "the Chat UI script loaded without defining the Chat UI")),
                ChatPageLoadReport.describe(Map.of("source", "chatUiNotDefined")));
    }

    @Test
    void describesWhatThePagePolicyDidNotAllow() {
        assertEquals(Optional.of(new ChatPageLoadReport(Level.WARN, "the page policy did not allow \"inline\" (script-src-attr)")),
                describePolicyReport("script-src-attr", "inline"));
    }

    @Test
    void limitsTheLengthOfReportedValues() {
        String start = "https://example.com/";

        assertEquals(policyReport("d".repeat(SHORTENED_LENGTH), start + "a".repeat(SHORTENED_LENGTH - start.length())),
                describePolicyReport("d".repeat(LONG_VALUE_LENGTH), start + "a".repeat(LONG_VALUE_LENGTH)));
    }

    @Test
    void leavesOutTheQueryAndFragmentOfReportedValues() {
        assertEquals(policyReport("script-src-elem", "https://example.com/file.js"),
                describePolicyReport("script-src-elem", "https://example.com/file.js?name=value#part"));
        assertEquals(policyReport("script-src-elem", "https://example.com/file.js"),
                describePolicyReport("script-src-elem#part", "https://example.com/file.js#part?name=value"));
        assertEquals(policyReport("", "https://example.com/"),
                describePolicyReport("?name=value", "https://example.com/?" + "a".repeat(LONG_VALUE_LENGTH)));
    }

    @Test
    void keepsPrintableCharactersOfReportedValuesOnly() {
        assertEquals(policyReport("script-src-elem?second line", "https://example.com/??/?.js"),
                describePolicyReport("script-src-elem\nsecond line", "https://example.com/\u0000\u001b/\u00e9.js"));
    }

    @Test
    void leavesOutReportedValuesThatAreNotText() {
        Map<String, Object> params = new HashMap<>();
        params.put("source", "policy");
        params.put("directive", NUMBER);
        params.put("blockedUri", Map.of("href", "https://example.com/"));
        assertEquals(policyReport("", ""), ChatPageLoadReport.describe(params));

        params.put("directive", List.of("script-src-elem"));
        params.put("blockedUri", null);
        assertEquals(policyReport("", ""), ChatPageLoadReport.describe(params));

        assertEquals(policyReport("", ""), ChatPageLoadReport.describe(Map.of("source", "policy")));
    }

    @Test
    void doesNotDescribeOtherSources() {
        Map<String, Object> params = new HashMap<>();
        assertEquals(Optional.empty(), ChatPageLoadReport.describe(params));

        for (Object source : new Object[] {null, "", "other", "connectorAdapter", "POLICY", NUMBER, true, List.of("policy"),
                Map.of("source", "policy")}) {
            params.put("source", source);
            assertEquals(Optional.empty(), ChatPageLoadReport.describe(params), "source: " + source);
        }
    }

    @Test
    void doesNotDescribeParamsThatAreNotAnObject() {
        for (Object params : new Object[] {null, "policy", NUMBER, true, List.of(Map.of("source", "policy"))}) {
            assertEquals(Optional.empty(), ChatPageLoadReport.describe(params), "params: " + params);
        }
    }

    private static Optional<ChatPageLoadReport> describePolicyReport(final String directive, final String blockedUri) {
        return ChatPageLoadReport.describe(Map.of("source", "policy", "directive", directive, "blockedUri", blockedUri));
    }

    private static Optional<ChatPageLoadReport> policyReport(final String directive, final String blockedUri) {
        return Optional.of(new ChatPageLoadReport(Level.WARN,
                String.format("the page policy did not allow \"%s\" (%s)", blockedUri, directive)));
    }

}
