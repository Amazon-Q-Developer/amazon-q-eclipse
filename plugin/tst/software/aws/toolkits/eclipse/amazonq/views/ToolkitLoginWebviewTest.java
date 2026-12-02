// Copyright 2024 Amazon.com, Inc. or its affiliates. All Rights Reserved.
// SPDX-License-Identifier: Apache-2.0

package software.aws.toolkits.eclipse.amazonq.views;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.eclipse.swt.browser.Browser;
import org.eclipse.swt.widgets.Display;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import software.aws.toolkits.eclipse.amazonq.extensions.implementation.ActivatorStaticMockExtension;
import software.aws.toolkits.eclipse.amazonq.providers.assets.ToolkitLoginWebViewAssetProvider;
import software.aws.toolkits.eclipse.amazonq.providers.browser.AmazonQBrowserProvider;
import software.aws.toolkits.eclipse.amazonq.views.model.UpdateRedirectUrlCommand;

public final class ToolkitLoginWebviewTest {

    @RegisterExtension
    private static ActivatorStaticMockExtension activatorStaticMockExtension = new ActivatorStaticMockExtension();

    private MockedStatic<AmazonQBrowserProvider> browserProviderStatic;
    private MockedStatic<Display> displayStatic;
    private MockedConstruction<ToolkitLoginWebViewAssetProvider> assetProviderConstruction;
    private Browser browser;

    @BeforeEach
    void setupBeforeEach() {
        browser = mock(Browser.class);
        AmazonQBrowserProvider browserProvider = mock(AmazonQBrowserProvider.class);
        when(browserProvider.getBrowser(anyString())).thenReturn(browser);
        browserProviderStatic = mockStatic(AmazonQBrowserProvider.class);
        browserProviderStatic.when(AmazonQBrowserProvider::getInstance).thenReturn(browserProvider);

        Display display = mock(Display.class);
        doAnswer(invocation -> {
            invocation.<Runnable>getArgument(0).run();
            return null;
        }).when(display).asyncExec(any(Runnable.class));
        displayStatic = mockStatic(Display.class);
        displayStatic.when(Display::getDefault).thenReturn(display);

        assetProviderConstruction = mockConstruction(ToolkitLoginWebViewAssetProvider.class);
    }

    @AfterEach
    void tearDown() {
        assetProviderConstruction.close();
        displayStatic.close();
        browserProviderStatic.close();
    }

    @Test
    void testOnEventPassesRedirectUrlToThePageAsText() {
        var command = new UpdateRedirectUrlCommand("https://example.com/a');other('");

        new ToolkitLoginWebview().onEvent(command);

        verify(browser).execute("ideClient.updateRedirectUrl(\"https://example.com/a');other('\")");
    }

    @Test
    void testOnEventWithDisposedBrowser() {
        when(browser.isDisposed()).thenReturn(true);

        new ToolkitLoginWebview().onEvent(new UpdateRedirectUrlCommand("https://example.com/authorize"));

        verify(browser, never()).execute(anyString());
    }
}
