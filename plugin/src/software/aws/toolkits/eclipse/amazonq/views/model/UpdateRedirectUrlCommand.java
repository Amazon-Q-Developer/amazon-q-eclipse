// Copyright 2024 Amazon.com, Inc. or its affiliates. All Rights Reserved.
// SPDX-License-Identifier: Apache-2.0

package software.aws.toolkits.eclipse.amazonq.views.model;

import com.fasterxml.jackson.core.io.JsonStringEncoder;

public record UpdateRedirectUrlCommand(String redirectUrl) {

    /**
     * Returns the script that hands the redirect URL to the login page. The URL is
     * written as an escaped string literal, so the page always receives it as text.
     */
    public String toScript() {
        var escapedUrl = new String(JsonStringEncoder.getInstance().quoteAsString(String.valueOf(redirectUrl)))
                .replace("\u2028", "\\u2028")
                .replace("\u2029", "\\u2029");
        return "ideClient.updateRedirectUrl(\"" + escapedUrl + "\")";
    }
}
