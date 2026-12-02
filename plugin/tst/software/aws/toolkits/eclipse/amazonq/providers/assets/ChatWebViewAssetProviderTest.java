// Copyright 2024 Amazon.com, Inc. or its affiliates. All Rights Reserved.
// SPDX-License-Identifier: Apache-2.0

package software.aws.toolkits.eclipse.amazonq.providers.assets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.eclipse.swt.browser.Browser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import software.aws.toolkits.eclipse.amazonq.chat.ChatCommunicationManager;
import software.aws.toolkits.eclipse.amazonq.chat.ChatTheme;
import software.aws.toolkits.eclipse.amazonq.configuration.DeprecationAcknowledgmentStore;
import software.aws.toolkits.eclipse.amazonq.extensions.implementation.ActivatorStaticMockExtension;
import software.aws.toolkits.eclipse.amazonq.extensions.implementation.LspManagerProviderStaticMockExtension;
import software.aws.toolkits.eclipse.amazonq.lsp.manager.LspInstallResult;
import software.aws.toolkits.eclipse.amazonq.util.PluginPlatform;
import software.aws.toolkits.eclipse.amazonq.util.PluginUtils;
import software.aws.toolkits.eclipse.amazonq.util.ThreadingUtils;
import software.aws.toolkits.eclipse.amazonq.util.WebviewAssetServer;

public final class ChatWebViewAssetProviderTest {

    private static final String CHAT_UI_URL = "http://127.0.0.1:8080/amazonq-ui.js";
    private static final String THEME_VARIABLES = ":root{--mynah-color-bg:rgb(47,47,47) !important;}";
    private static final String NONCE_TOKEN = "page-script-nonce";
    private static final int NONCE_BYTES = 32;
    private static final int GENERATED_PAGES = 50;

    private static final Pattern POLICY_PATTERN = Pattern
            .compile("http-equiv=\"Content-Security-Policy\"\\s+content=\"([^\"]*)\"");
    private static final Pattern SCRIPT_PATTERN = Pattern.compile("<script([^>]*)>(.*?)</script>", Pattern.DOTALL);
    private static final Pattern ELEMENT_PATTERN = Pattern.compile("<([a-zA-Z][a-zA-Z0-9]*)([^>]*)>");
    private static final Pattern EVENT_HANDLER_ATTRIBUTE_PATTERN = Pattern.compile("(^|[\\s\"'/])on[a-zA-Z]+\\s*=");

    @RegisterExtension
    private static ActivatorStaticMockExtension activatorStaticMockExtension = new ActivatorStaticMockExtension();

    @RegisterExtension
    private static LspManagerProviderStaticMockExtension lspManagerProviderStaticMockExtension =
            new LspManagerProviderStaticMockExtension();

    @TempDir
    private Path chatUiDirectory;

    private MockedStatic<PluginUtils> pluginUtilsStaticMock;
    private MockedStatic<ThreadingUtils> threadingUtilsStaticMock;
    private MockedStatic<ChatCommunicationManager> chatCommunicationManagerStaticMock;
    private MockedStatic<DeprecationAcknowledgmentStore> deprecationAcknowledgmentStoreStaticMock;
    private MockedConstruction<ChatTheme> chatThemeConstructionMock;
    private MockedConstruction<WebviewAssetServer> webviewAssetServerConstructionMock;

    @BeforeEach
    void setupBeforeEach() {
        pluginUtilsStaticMock = mockStatic(PluginUtils.class);
        threadingUtilsStaticMock = mockStatic(ThreadingUtils.class);
        threadingUtilsStaticMock.when(() -> ThreadingUtils.executeAsyncTask(any(Runnable.class)))
                .thenAnswer(invocation -> {
                    invocation.getArgument(0, Runnable.class).run();
                    return null;
                });
        chatCommunicationManagerStaticMock = mockStatic(ChatCommunicationManager.class);
        chatCommunicationManagerStaticMock.when(ChatCommunicationManager::getInstance)
                .thenReturn(mock(ChatCommunicationManager.class));
        deprecationAcknowledgmentStoreStaticMock = mockStatic(DeprecationAcknowledgmentStore.class);
        deprecationAcknowledgmentStoreStaticMock.when(DeprecationAcknowledgmentStore::getInstance)
                .thenReturn(mock(DeprecationAcknowledgmentStore.class));
        chatThemeConstructionMock = mockConstruction(ChatTheme.class,
                (chatTheme, context) -> when(chatTheme.getThemeVariables()).thenReturn(THEME_VARIABLES));
        webviewAssetServerConstructionMock = mockConstruction(WebviewAssetServer.class, (server, context) -> {
            when(server.resolve(anyString())).thenReturn(true);
            when(server.getUri()).thenReturn(CHAT_UI_URL.replace("amazonq-ui.js", ""));
        });
        when(lspManagerProviderStaticMockExtension.getMock(LspInstallResult.class).getClientDirectory())
                .thenReturn(chatUiDirectory.toString());
    }

    @AfterEach
    void tearDownAfterEach() {
        webviewAssetServerConstructionMock.close();
        chatThemeConstructionMock.close();
        deprecationAcknowledgmentStoreStaticMock.close();
        chatCommunicationManagerStaticMock.close();
        threadingUtilsStaticMock.close();
        pluginUtilsStaticMock.close();
    }

    @ParameterizedTest
    @EnumSource(PluginPlatform.class)
    void scriptPolicyListsTheChatUiAndThePageScripts(final PluginPlatform platform) {
        String html = generatePage(platform);

        assertEquals("default-src 'none'; "
                + "script-src " + CHAT_UI_URL + " 'nonce-" + getScriptNonce(html) + "'; "
                + "style-src " + CHAT_UI_URL + " 'unsafe-inline'; "
                + "img-src 'self' data:; "
                + "object-src 'none'; "
                + "base-uri 'none'; "
                + "connect-src swt:;", getPolicy(html));
    }

    @Test
    void pageHasOnePolicy() {
        Matcher matcher = POLICY_PATTERN.matcher(generatePage(PluginPlatform.MAC));

        int policies = 0;
        while (matcher.find()) {
            policies++;
        }
        assertEquals(1, policies);
    }

    @Test
    void nonceHas256RandomBits() {
        String nonce = getScriptNonce(generatePage(PluginPlatform.MAC));

        assertTrue(nonce.matches("[A-Za-z0-9+/]+={0,2}"), "the nonce should be base64 text");
        assertEquals(NONCE_BYTES, Base64.getDecoder().decode(nonce).length);
    }

    @Test
    void eachPageUsesANewNonce() {
        ChatWebViewAssetProvider provider = createProvider(PluginPlatform.MAC);

        Set<String> nonces = new HashSet<>();
        for (int i = 0; i < GENERATED_PAGES; i++) {
            nonces.add(getScriptNonce(getPage(provider)));
        }

        assertEquals(GENERATED_PAGES, nonces.size());
    }

    @ParameterizedTest
    @EnumSource(PluginPlatform.class)
    void everyInlineScriptCarriesThePolicyNonce(final PluginPlatform platform) {
        String html = generatePage(platform);
        String nonce = getScriptNonce(html);

        List<Script> inlineScripts = getInlineScripts(html);

        assertEquals(platform == PluginPlatform.WINDOWS ? 1 : 2, inlineScripts.size());
        for (Script script : inlineScripts) {
            assertEquals(nonce, getAttribute(script.attributes(), "nonce"));
        }
    }

    @ParameterizedTest
    @EnumSource(PluginPlatform.class)
    void nonceAppearsOnlyInThePolicyAndOnTheInlineScripts(final PluginPlatform platform) {
        String html = generatePage(platform);
        String nonce = getScriptNonce(html);

        int occurrences = html.split(Pattern.quote(nonce), -1).length - 1;

        assertEquals(1 + getInlineScripts(html).size(), occurrences);
    }

    @ParameterizedTest
    @EnumSource(PluginPlatform.class)
    void inlineScriptsRemoveTheirNonceAttributeFirst(final PluginPlatform platform) {
        for (Script script : getInlineScripts(generatePage(platform))) {
            String firstStatement = Arrays.stream(script.body().split("\\R"))
                    .map(String::trim)
                    .filter(line -> !line.isEmpty() && !line.startsWith("//"))
                    .findFirst()
                    .orElse("");

            assertTrue(firstStatement.startsWith("document.currentScript.removeAttribute('nonce');"),
                    "unexpected first statement: " + firstStatement);
        }
    }

    @ParameterizedTest
    @EnumSource(PluginPlatform.class)
    void chatUiScriptIsLoadedBySource(final PluginPlatform platform) {
        List<Script> sourcedScripts = getScripts(generatePage(platform)).stream()
                .filter(script -> getAttribute(script.attributes(), "src") != null)
                .toList();

        assertEquals(1, sourcedScripts.size());
        Script chatUiScript = sourcedScripts.get(0);
        assertEquals(CHAT_UI_URL, getAttribute(chatUiScript.attributes(), "src"));
        assertTrue(chatUiScript.attributes().matches("(?s).*\\sdefer(\\s.*|$)"));
        assertNull(getAttribute(chatUiScript.attributes(), "nonce"));
        assertTrue(chatUiScript.body().isBlank());
    }

    @ParameterizedTest
    @EnumSource(PluginPlatform.class)
    void startupScriptCreatesChatWhenThePageHasLoaded(final PluginPlatform platform) {
        List<Script> inlineScripts = getInlineScripts(generatePage(platform));

        String startupScript = inlineScripts.get(inlineScripts.size() - 1).body();
        assertTrue(startupScript.contains("function waitForFunction(functionName, timeout = 120000)"));
        assertTrue(startupScript.contains("waitForFunction('ideCommand')"));
        assertTrue(startupScript.contains("amazonQChat.createChat("));
        assertTrue(startupScript.contains("ideCommand(JSON.stringify(message));"));
        assertTrue(startupScript.contains("deprecationNoticeAcknowledged: false,"));
        assertTrue(startupScript.contains("window.addEventListener('load', init);"));
    }

    @ParameterizedTest
    @EnumSource(PluginPlatform.class)
    void webkitScriptIsEmittedForWebkitPlatforms(final PluginPlatform platform) {
        String html = generatePage(platform);

        assertEquals(platform != PluginPlatform.WINDOWS,
                html.contains("document.body.classList.add('eclipse-swt-webkit');"));
    }

    @ParameterizedTest
    @EnumSource(PluginPlatform.class)
    void elementsHaveNoEventHandlerAttributes(final PluginPlatform platform) {
        String html = generatePage(platform);
        // The nonce is random text, so keep it out of the attribute scan.
        html = html.replace(getScriptNonce(html), NONCE_TOKEN);

        Matcher matcher = ELEMENT_PATTERN.matcher(html);
        int elements = 0;
        while (matcher.find()) {
            elements++;
            assertFalse(EVENT_HANDLER_ATTRIBUTE_PATTERN.matcher(matcher.group(2)).find(),
                    "<" + matcher.group(1) + "> should not declare an event handler attribute");
        }
        assertTrue(elements > 0);
    }

    private String generatePage(final PluginPlatform platform) {
        return getPage(createProvider(platform));
    }

    private ChatWebViewAssetProvider createProvider(final PluginPlatform platform) {
        pluginUtilsStaticMock.when(PluginUtils::getPlatform).thenReturn(platform);
        ChatWebViewAssetProvider provider = new ChatWebViewAssetProvider();
        provider.initialize();
        return provider;
    }

    private static String getPage(final ChatWebViewAssetProvider provider) {
        Browser browser = mock(Browser.class);
        provider.setContent(browser);

        ArgumentCaptor<String> page = ArgumentCaptor.forClass(String.class);
        verify(browser).setText(page.capture());
        return page.getValue();
    }

    private static String getPolicy(final String html) {
        Matcher matcher = POLICY_PATTERN.matcher(html);
        assertTrue(matcher.find(), "the page should declare a policy");
        return matcher.group(1).replaceAll("\\s+", " ");
    }

    private static String getScriptNonce(final String html) {
        List<String> nonces = new ArrayList<>();
        for (String directive : getPolicy(html).split(";")) {
            String[] tokens = directive.trim().split(" ");
            if (!tokens[0].equals("script-src")) {
                continue;
            }
            for (String token : tokens) {
                if (token.startsWith("'nonce-") && token.endsWith("'")) {
                    nonces.add(token.substring("'nonce-".length(), token.length() - 1));
                }
            }
        }

        assertEquals(1, nonces.size(), "the script policy should list one nonce");
        return nonces.get(0);
    }

    private static List<Script> getScripts(final String html) {
        List<Script> scripts = new ArrayList<>();
        Matcher matcher = SCRIPT_PATTERN.matcher(html);
        while (matcher.find()) {
            scripts.add(new Script(matcher.group(1), matcher.group(2)));
        }
        return scripts;
    }

    private static List<Script> getInlineScripts(final String html) {
        return getScripts(html).stream()
                .filter(script -> getAttribute(script.attributes(), "src") == null)
                .toList();
    }

    private static String getAttribute(final String attributes, final String name) {
        Matcher matcher = Pattern.compile("(^|\\s)" + Pattern.quote(name) + "=\"([^\"]*)\"").matcher(attributes);
        return matcher.find() ? matcher.group(2) : null;
    }

    private record Script(String attributes, String body) {
    }

}
