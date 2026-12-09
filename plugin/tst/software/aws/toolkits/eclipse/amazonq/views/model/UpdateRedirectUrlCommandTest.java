// Copyright 2024 Amazon.com, Inc. or its affiliates. All Rights Reserved.
// SPDX-License-Identifier: Apache-2.0

package software.aws.toolkits.eclipse.amazonq.views.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

public class UpdateRedirectUrlCommandTest {

    private static final String PREFIX = "ideClient.updateRedirectUrl(";
    private static final String SUFFIX = ")";

    @Test
    void testPlainUrlIsPassedUnchanged() {
        var url = "https://oidc.us-east-1.amazonaws.com/authorize?response_type=code&client_id=abc&state=1";

        assertEquals("ideClient.updateRedirectUrl(\"" + url + "\")", new UpdateRedirectUrlCommand(url).toScript());
    }

    @Test
    void testQuotesAndBackslashesStayInsideTheStringLiteral() {
        var url = "https://example.com/a');other('\"\\";

        assertEquals("ideClient.updateRedirectUrl(\"https://example.com/a');other('\\\"\\\\\")",
                new UpdateRedirectUrlCommand(url).toScript());
    }

    @Test
    void testLineTerminatorsAreEscaped() {
        var url = "https://example.com/a\nb\rc\u2028d\u2029e";

        var script = new UpdateRedirectUrlCommand(url).toScript();

        assertEquals("ideClient.updateRedirectUrl(\"https://example.com/a\\nb\\rc\\u2028d\\u2029e\")", script);
        assertFalse(script.matches("(?s).*[\\n\\r\\u2028\\u2029].*"));
    }

    @Test
    void testArgumentDecodesBackToTheOriginalUrl() throws Exception {
        var mapper = new ObjectMapper();
        var urls = List.of(
                "https://example.com/authorize?scope=a%20b#fragment",
                "https://example.com/a');other('",
                "https://example.com/\"quoted\"",
                "https://example.com/back\\slash",
                "https://example.com/line\nbreak\u2028\u2029",
                "https://example.com/</script>",
                "https://example.com/control\u0000\u0007\u001f",
                "");

        for (var url : urls) {
            var script = new UpdateRedirectUrlCommand(url).toScript();

            assertTrue(script.startsWith(PREFIX) && script.endsWith(SUFFIX));
            var argument = script.substring(PREFIX.length(), script.length() - SUFFIX.length());
            assertEquals(url, mapper.readValue(argument, String.class));
        }
    }

    @Test
    void testNullUrlIsPassedAsText() {
        assertEquals("ideClient.updateRedirectUrl(\"null\")", new UpdateRedirectUrlCommand(null).toScript());
    }
}
