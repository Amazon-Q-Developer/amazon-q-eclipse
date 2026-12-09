// Copyright 2024 Amazon.com, Inc. or its affiliates. All Rights Reserved.
// SPDX-License-Identifier: Apache-2.0

package software.aws.toolkits.eclipse.amazonq.views;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import software.aws.toolkits.eclipse.amazonq.chat.ChatCommunicationManager;
import software.aws.toolkits.eclipse.amazonq.extensions.implementation.ActivatorStaticMockExtension;
import software.aws.toolkits.eclipse.amazonq.util.LoggingService;
import software.aws.toolkits.eclipse.amazonq.views.model.ParsedCommand;

public final class AmazonQChatViewActionHandlerTest {

    private static final String CHAT_UI_URL = "http://127.0.0.1:8080/amazonq-ui.js";
    private static final String ERROR_LINE_END = " (Chat UI script and allowed script source: " + CHAT_UI_URL + ")";

    @RegisterExtension
    private static ActivatorStaticMockExtension activatorStaticMockExtension = new ActivatorStaticMockExtension();

    private ChatCommunicationManager chatCommunicationManager;
    private LoggingService logger;
    private AmazonQChatViewActionHandler handler;

    @BeforeEach
    void setUp() {
        chatCommunicationManager = mock(ChatCommunicationManager.class);
        logger = activatorStaticMockExtension.getMock(LoggingService.class);
        handler = new AmazonQChatViewActionHandler(chatCommunicationManager, mock(ChatPromptAcknowledgmentHandler.class));
        handler.setChatUiScriptLocation(CHAT_UI_URL);
    }

    @Test
    void logsTheChatUiScriptThatDidNotLoadAsAnError() {
        handleMessageFromPage("{\"command\":\"chatPageLoadReport\",\"params\":{\"source\":\"chatUiScript\"}}");

        verify(logger).error("Amazon Q chat page: the Chat UI script did not load" + ERROR_LINE_END);
        verifyNoMoreInteractions(logger);
        verifyNoInteractions(chatCommunicationManager);
    }

    @Test
    void logsTheChatUiScriptThatDidNotDefineTheChatUiAsAnError() {
        handleMessageFromPage("{\"command\":\"chatPageLoadReport\",\"params\":{\"source\":\"chatUiNotDefined\"}}");

        verify(logger).error("Amazon Q chat page: the Chat UI script loaded without defining the Chat UI" + ERROR_LINE_END);
        verifyNoMoreInteractions(logger);
        verifyNoInteractions(chatCommunicationManager);
    }

    @Test
    void logsWhatThePagePolicyDidNotAllowAsAWarning() {
        handleMessageFromPage("{\"command\":\"chatPageLoadReport\",\"params\":{\"source\":\"policy\","
                + "\"directive\":\"script-src-elem\\nsecond line\",\"blockedUri\":\"https://example.com/file.js?name=value\"}}");

        verify(logger).warn("Amazon Q chat page: the page policy did not allow \"https://example.com/file.js\""
                + " (script-src-elem?second line)");
        verifyNoMoreInteractions(logger);
        verifyNoInteractions(chatCommunicationManager);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"command\":\"chatPageLoadReport\"}",
            "{\"command\":\"chatPageLoadReport\",\"params\":null}",
            "{\"command\":\"chatPageLoadReport\",\"params\":\"chatUiScript\"}",
            "{\"command\":\"chatPageLoadReport\",\"params\":5}",
            "{\"command\":\"chatPageLoadReport\",\"params\":[{\"source\":\"chatUiScript\"}]}",
            "{\"command\":\"chatPageLoadReport\",\"params\":{}}",
            "{\"command\":\"chatPageLoadReport\",\"params\":{\"source\":\"other\"}}",
            "{\"command\":\"chatPageLoadReport\",\"params\":{\"source\":[\"policy\"]}}",
            "{\"command\":\"chatPageLoadReport\",\"params\":{\"source\":\"other\",\"tabId\":\"tab-1\",\"link\":\"https://example.com/\"}}"
    })
    void handlesOtherReportsWithoutLoggingThem(final String message) {
        handleMessageFromPage(message);

        verifyNoInteractions(logger);
        verifyNoInteractions(chatCommunicationManager);
    }

    private void handleMessageFromPage(final String message) {
        Optional<ParsedCommand> parsedCommand = new LoginViewCommandParser().parseCommand(new Object[] {message});

        assertTrue(parsedCommand.isPresent(), "the message should be a known command");
        handler.handleCommand(parsedCommand.get(), null);
    }

}
