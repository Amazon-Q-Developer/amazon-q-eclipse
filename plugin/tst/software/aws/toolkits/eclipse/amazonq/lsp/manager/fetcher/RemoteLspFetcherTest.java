// Copyright 2024 Amazon.com, Inc. or its affiliates. All Rights Reserved.
// SPDX-License-Identifier: Apache-2.0

package software.aws.toolkits.eclipse.amazonq.lsp.manager.fetcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.apache.maven.artifact.versioning.InvalidVersionSpecificationException;
import org.apache.maven.artifact.versioning.VersionRange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.mockito.MockedStatic;
import org.mockito.MockitoAnnotations;

import software.aws.toolkits.eclipse.amazonq.exception.AmazonQPluginException;
import software.aws.toolkits.eclipse.amazonq.exception.LspError;
import software.aws.toolkits.eclipse.amazonq.extensions.implementation.ActivatorStaticMockExtension;
import software.aws.toolkits.eclipse.amazonq.extensions.implementation.ArtifactUtilsStaticMockExtension;
import software.aws.toolkits.eclipse.amazonq.lsp.manager.LspFetchResult;
import software.aws.toolkits.eclipse.amazonq.lsp.manager.model.ManifestArtifactVersion;
import software.aws.toolkits.eclipse.amazonq.lsp.manager.model.Content;
import software.aws.toolkits.eclipse.amazonq.lsp.manager.model.Manifest;
import software.aws.toolkits.eclipse.amazonq.lsp.manager.model.Target;
import software.aws.toolkits.eclipse.amazonq.plugin.Activator;
import software.aws.toolkits.eclipse.amazonq.telemetry.LanguageServerTelemetryProvider;
import software.aws.toolkits.eclipse.amazonq.util.LoggingService;
import software.aws.toolkits.eclipse.amazonq.util.PluginArchitecture;
import software.aws.toolkits.eclipse.amazonq.util.PluginPlatform;
import software.aws.toolkits.telemetry.TelemetryDefinitions.LanguageServerLocation;
import software.aws.toolkits.telemetry.TelemetryDefinitions.Result;

public final class RemoteLspFetcherTest {
    private static VersionRange versionRange;
    private static String majorVersion;
    static {
        try {
            versionRange = VersionRange.createFromVersionSpec("[1.0.0, 2.0.0]");
            majorVersion = "1";
        } catch (InvalidVersionSpecificationException e) {
            throw new AmazonQPluginException("Failed to parse LSP supported version range", e);
        }
    }

    private final String sampleVersion = "1.7.0";
    private LspFetcher lspFetcher;
    private Manifest sampleManifest;
    private final ManifestArtifactVersion sampleLspVersion;
    private HttpClient httpClient;

    @RegisterExtension
    private static ActivatorStaticMockExtension activatorStaticMockExtension = new ActivatorStaticMockExtension();

    @RegisterExtension
    private static ArtifactUtilsStaticMockExtension artifactUtilsStaticMockExtension = new ArtifactUtilsStaticMockExtension();

    private RemoteLspFetcherTest() {
        sampleLspVersion = createLspVersion(sampleVersion);
        sampleManifest = createManifest(List.of(sampleLspVersion));
        httpClient = mock(HttpClient.class);
        lspFetcher = createFetcher();
    }

    private MockedStatic<Activator> staticMockedActivator;
    private MockedStatic<ArtifactUtils> staticMockedArtifactUtils;
    private MockedStatic<LanguageServerTelemetryProvider> mockTelemetryProvider;

    private LoggingService mockLogger;

    @TempDir(cleanup = CleanupMode.ALWAYS)
    private Path tempDir;

    @BeforeEach
    void setupBeforeEach() {
        MockitoAnnotations.openMocks(this);
        staticMockedActivator = activatorStaticMockExtension.getStaticMock();
        mockLogger = activatorStaticMockExtension.getMock(LoggingService.class);
        staticMockedArtifactUtils = artifactUtilsStaticMockExtension.getStaticMock();
        mockTelemetryProvider = mockStatic(LanguageServerTelemetryProvider.class);
    }

    @AfterEach
    void tearDown() {
        mockTelemetryProvider.close();
    }

    @Test
    void fetchWhenManifestIsNull() {
        sampleManifest = null;
        lspFetcher = createFetcher();
        var exception = assertThrows(AmazonQPluginException.class, () -> {
            lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());
        });
        assertExceptionThrownWithMessage(exception, "No valid manifest");
    }

    @ParameterizedTest
    @MethodSource("incompatibleManifestVersions")
    void fetchWhenNoMatchingVersionFound(final String version) {
        var lspVersion = createLspVersion(version);
        sampleManifest = createManifest(List.of(lspVersion));
        lspFetcher = createFetcher();

        var exception = assertThrows(AmazonQPluginException.class, () -> {
            lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());
        });
        assertExceptionThrownWithMessage(exception, "language server that satisfies one or more of these conditions");
    }

    @Test
    void fetchWhenNoMatchingPlatform() {
        var exception = assertThrows(AmazonQPluginException.class, () -> {
            lspFetcher.fetch(PluginPlatform.WINDOWS, PluginArchitecture.ARM_64, tempDir, Instant.now());
        });

        assertExceptionThrownWithMessage(exception, "language server that satisfies one or more of these conditions");
    }

    @Test
    void fetchWhenNoMatchingArchitecture() {
        var exception = assertThrows(AmazonQPluginException.class, () -> {
            lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.X86_64, tempDir, Instant.now());
        });

        assertExceptionThrownWithMessage(exception, "language server that satisfies one or more of these conditions");
    }

    @Test
    void fetchWhenTargetContentEmpty() {
        var exception = assertThrows(AmazonQPluginException.class, () -> {
            lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());
        });

        assertExceptionThrownWithMessage(exception, "language server that satisfies one or more of these conditions");
    }

    @Test
    void fetchWhenCacheExists() throws IOException {
        var zipPath = Paths.get(tempDir.toString(), sampleVersion, "servers.zip");
        var unzippedPath = Paths.get(tempDir.toString(), sampleVersion, "servers");
        setupZipTargetContent(zipPath, sampleLspVersion);

        var result = lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());

        assertInstallResult(result, LanguageServerLocation.CACHE, sampleVersion);
        assertTrue(zipContentsMatchUnzipped(zipPath, unzippedPath));
    }

    @Test
    void fetchWhenCachedZipHasEntryOutsideFolder() throws IOException, InterruptedException {
        var cachedZip = Paths.get(tempDir.toString(), sampleVersion, "servers.zip");
        Files.createDirectories(cachedZip.getParent());
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(cachedZip))) {
            zos.putNextEntry(new ZipEntry("../../outside.txt"));
            zos.write("outside".getBytes());
            zos.closeEntry();
        }
        var cachedContent = new Content("servers.zip", "https://example.com",
                List.of("sha384:" + ArtifactUtils.calculateHash(cachedZip)), 0);

        sampleLspVersion.targets().get(0).contents().add(cachedContent);

        var mockResponse = createMockHttpResponse(cachedZip, HttpURLConnection.HTTP_BAD_REQUEST);
        when(httpClient.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<Path>>any()))
                .thenReturn(mockResponse);

        lspFetcher = createFetcher();
        var exception = assertThrows(AmazonQPluginException.class, () -> {
            lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());
        });

        assertExceptionThrownWithMessage(exception, "Unable to find a compatible version");
        assertFalse(Files.exists(tempDir.resolve("outside.txt")));
        assertFalse(Files.exists(tempDir.getParent().resolve("outside.txt")));
        assertFalse(Files.exists(tempDir.resolve(sampleVersion)));
    }

    @Test
    void fetchWhenCacheExistsForZipWithMissingFile() throws IOException {
        var zipPath = Paths.get(tempDir.toString(), sampleVersion, "servers.zip");
        var unzippedPath = Paths.get(tempDir.toString(), sampleVersion, "servers");
        setupZipTargetContent(zipPath, sampleLspVersion);

        var fileToBeDeleted = Files.list(unzippedPath).findFirst().get();
        ArtifactUtils.deleteFile(fileToBeDeleted);

        var result = lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());

        assertInstallResult(result, LanguageServerLocation.CACHE, sampleVersion);
        assertTrue(zipContentsMatchUnzipped(zipPath, unzippedPath));
    }

    @ParameterizedTest
    @ValueSource(strings = {"sha384:1234", "md5:678", "abc", ""})
    void fetchWhenHashesDoNotMatch(final String hash) throws IOException, InterruptedException {
        setupFileTargetContent("foo.txt", sampleLspVersion, hash);

        when(httpClient.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<Path>>any()))
                .thenThrow(new IOException("Simulated network error"));

        var exception = assertThrows(AmazonQPluginException.class, () -> {
            lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());
        });

        assertExceptionThrownWithMessage(exception, " find a compatible version");
    }

    @Test
    void fetchWhenFromRemote() throws IOException, InterruptedException {
        var zipPath = Paths.get(tempDir.toString(), "remote", "servers.zip");
        var unzippedPath = Paths.get(tempDir.toString(), "remote", "servers");
        setupZipTargetContent(zipPath, sampleLspVersion);

        var mockResponse = createMockHttpResponse(zipPath, HttpURLConnection.HTTP_OK);
        when(httpClient.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<Path>>any()))
                .thenReturn(mockResponse);

        lspFetcher = createFetcher();

        var result = lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());

        assertInstallResult(result, LanguageServerLocation.REMOTE, sampleVersion);
        assertTrue(zipContentsMatchUnzipped(zipPath, unzippedPath));
    }

    @ParameterizedTest
    @ValueSource(strings = {"../outside.zip", "nested/outside.zip", "/outside.zip", "..", ".", " ",
            "..\\outside.zip", "nested\\outside.zip", "C:outside.zip", "servers.zip:stream", "servers.zip.",
            "servers.zip ", "...", "ser\tvers.zip", "servers\n.zip"})
    void fetchWhenContentFileNameIsNotASingleFileName(final String filename) throws IOException, InterruptedException {
        var remoteFile = Paths.get(tempDir.toString(), "remote", "servers.zip");
        setupFile(remoteFile);
        var content = new Content(filename, "https://example.com",
                List.of("sha384:" + ArtifactUtils.calculateHash(remoteFile)), 0);
        sampleLspVersion.targets().get(0).contents().add(content);

        var mockResponse = createMockHttpResponse(remoteFile, HttpURLConnection.HTTP_OK);
        when(httpClient.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<Path>>any()))
                .thenReturn(mockResponse);

        lspFetcher = createFetcher();

        var exception = assertThrows(AmazonQPluginException.class, () -> {
            lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());
        });

        assertExceptionThrownWithMessage(exception, "Unable to find a compatible version");
        verify(httpClient, never()).send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<Path>>any());
        assertFalse(Files.exists(tempDir.resolve("outside.zip")));
        mockTelemetryProvider.verify(() -> LanguageServerTelemetryProvider.emitSetupGetServer(eq(Result.FAILED),
                argThat(args -> args != null && LspError.ARTIFACT_VALIDATION_ERROR.toString().equals(args.getReason())
                        && LanguageServerLocation.REMOTE.equals(args.getLocation()))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"...zip", "..zip", ".zip"})
    void fetchWhenZipFolderNameIsNotASingleFileName(final String filename) throws IOException, InterruptedException {
        var zipPath = Paths.get(tempDir.toString(), "remote", "servers.zip");
        var zipContentPath = Paths.get(tempDir.toString(), "remote", "servers");
        createTestFiles(zipContentPath.toString());
        createZipFile(zipContentPath, zipPath);
        var content = new Content(filename, "https://example.com",
                List.of("sha384:" + ArtifactUtils.calculateHash(zipPath)), 0);
        sampleLspVersion.targets().get(0).contents().add(content);

        var mockResponse = createMockHttpResponse(zipPath, HttpURLConnection.HTTP_OK);
        when(httpClient.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<Path>>any()))
                .thenReturn(mockResponse);

        lspFetcher = createFetcher();

        var exception = assertThrows(AmazonQPluginException.class, () -> {
            lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());
        });

        assertExceptionThrownWithMessage(exception, "Unable to find a compatible version");
        verify(httpClient, never()).send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<Path>>any());
        assertFalse(Files.exists(tempDir.resolve("1")));
        assertFalse(Files.exists(tempDir.resolve(sampleVersion)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"...zip", "..zip", ".zip", "servers .zip", "servers..zip"})
    void resolveUnzipFolderWhenFolderNameIsNotASingleFileName(final String zipName) {
        var downloadDirectory = tempDir.resolve(sampleVersion);
        var zipFile = downloadDirectory.resolve("servers").resolve(zipName);

        assertThrows(IOException.class, () -> RemoteLspFetcher.resolveUnzipFolder(zipFile, downloadDirectory));
    }

    @Test
    void resolveUnzipFolderForZipInsideExtractedFolder() throws IOException {
        var downloadDirectory = tempDir.resolve(sampleVersion);
        var zipFile = downloadDirectory.resolve("servers").resolve("nested.zip");

        assertEquals(downloadDirectory.resolve("nested"), RemoteLspFetcher.resolveUnzipFolder(zipFile, downloadDirectory));
    }

    @Test
    void fetchWhenOnlyServerVersionIsNotASingleFileName() throws IOException, InterruptedException {
        var installDir = tempDir.resolve("install");
        Files.createDirectories(installDir.resolve("1.4.0"));
        var otherFile = tempDir.resolve("other").resolve("keep.txt");
        setupFile(otherFile);

        var zipPath = Paths.get(tempDir.toString(), "remote", "servers.zip");
        var lspVersion = createLspVersion("1.4.0/../../other");
        setupZipTargetContent(zipPath, lspVersion);
        sampleManifest = createManifest(List.of(lspVersion));

        var mockResponse = createMockHttpResponse(zipPath, HttpURLConnection.HTTP_OK);
        when(httpClient.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<Path>>any()))
                .thenReturn(mockResponse);

        lspFetcher = createFetcher();

        var exception = assertThrows(AmazonQPluginException.class, () -> {
            lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, installDir, Instant.now());
        });

        assertExceptionThrownWithMessage(exception, "language server that satisfies one or more of these conditions");
        verify(httpClient, never()).send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<Path>>any());
        assertTrue(Files.exists(otherFile));
        assertFalse(Files.exists(otherFile.resolveSibling("servers.zip")));
    }

    @Test
    void fetchFromFallbackWhenManifestHasVersionWithoutName() throws IOException, InterruptedException {
        var remoteZipPath = Paths.get(tempDir.toString(), sampleVersion, "servers.zip");
        setupZipTargetContent(remoteZipPath, sampleLspVersion);
        ArtifactUtils.deleteFile(remoteZipPath);

        String testFallbackVersion = "1.0.2";
        var zipPath = Paths.get(tempDir.toString(), testFallbackVersion, "servers.zip");
        ManifestArtifactVersion testFallbackSampleLspVersion = createLspVersion(testFallbackVersion);
        setupZipTargetContent(zipPath, testFallbackSampleLspVersion);

        sampleManifest = createManifest(List.of(createLspVersion(null), sampleLspVersion, testFallbackSampleLspVersion));

        var mockResponse = createMockHttpResponse(remoteZipPath, HttpURLConnection.HTTP_BAD_REQUEST);
        when(httpClient.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<Path>>any()))
                .thenReturn(mockResponse);

        lspFetcher = createFetcher();
        var result = lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());

        assertInstallResult(result, LanguageServerLocation.FALLBACK, testFallbackVersion);
    }

    @Test
    void fetchWhenContentFileNameStartsWithADot() throws IOException, InterruptedException {
        var zipPath = Paths.get(tempDir.toString(), "remote", ".servers.zip");
        var unzippedPath = Paths.get(tempDir.toString(), "remote", ".servers");
        setupZipTargetContent(zipPath, sampleLspVersion);

        var mockResponse = createMockHttpResponse(zipPath, HttpURLConnection.HTTP_OK);
        when(httpClient.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<Path>>any()))
                .thenReturn(mockResponse);

        lspFetcher = createFetcher();

        var result = lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());

        assertInstallResult(result, LanguageServerLocation.REMOTE, sampleVersion);
        assertTrue(zipContentsMatchUnzipped(Paths.get(tempDir.toString(), sampleVersion, ".servers.zip"),
                Paths.get(tempDir.toString(), sampleVersion, ".servers")));
        assertTrue(Files.isDirectory(unzippedPath));
    }

    @Test
    void fetchWhenCachedContentFileNameIsNotASingleFileName() throws IOException, InterruptedException {
        var cachedFile = tempDir.resolve("outside.txt");
        setupFile(cachedFile);
        Files.createDirectories(tempDir.resolve(sampleVersion));
        var content = new Content("../outside.txt", "https://example.com",
                List.of("sha384:" + ArtifactUtils.calculateHash(cachedFile)), 0);
        sampleLspVersion.targets().get(0).contents().add(content);

        lspFetcher = createFetcher();

        var exception = assertThrows(AmazonQPluginException.class, () -> {
            lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());
        });

        assertExceptionThrownWithMessage(exception, "Unable to find a compatible version");
        verify(httpClient, never()).send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<Path>>any());
    }

    @ParameterizedTest
    @MethodSource("versionsWithUnexpectedName")
    void fetchWhenServerVersionIsNotASingleFileName(final String version, final String loggedName) throws IOException {
        var zipPath = Paths.get(tempDir.toString(), sampleVersion, "servers.zip");
        var unzippedPath = Paths.get(tempDir.toString(), sampleVersion, "servers");
        setupZipTargetContent(zipPath, sampleLspVersion);

        var otherLspVersion = createLspVersion(version);
        otherLspVersion.targets().get(0).contents()
                .add(new Content("servers.zip", "https://example.com", List.of("sha384:1234"), 0));
        sampleManifest = createManifest(List.of(sampleLspVersion, otherLspVersion));

        lspFetcher = createFetcher();
        var result = lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());

        assertInstallResult(result, LanguageServerLocation.CACHE, sampleVersion);
        assertEquals(sampleVersion, result.version());
        assertTrue(zipContentsMatchUnzipped(zipPath, unzippedPath));
        verify(mockLogger).warn("Skipping Amazon Q language server versions with an unexpected name: \"" + loggedName + "\"");
    }

    @Test
    void fetchFromFallbackWhenRemoteReturnsHttpErrorAndNoFallBackVersionFound()
            throws IOException, InterruptedException {
        var zipPath = Paths.get(tempDir.toString(), "remote", "servers.zip");
        setupZipTargetContent(zipPath, sampleLspVersion);

        var mockResponse = createMockHttpResponse(zipPath, HttpURLConnection.HTTP_BAD_REQUEST);
        when(httpClient.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<Path>>any()))
                .thenReturn(mockResponse);

        lspFetcher = createFetcher();

        var exception = assertThrows(AmazonQPluginException.class, () -> {
            lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());
        });

        staticMockedArtifactUtils.verify(() -> ArtifactUtils.deleteDirectory(any(Path.class)), times(2));
        staticMockedArtifactUtils.verify(() -> ArtifactUtils.parseVersion(any(String.class)), times(4));

        assertExceptionThrownWithMessage(exception, "Unable to find a compatible version");
    }

    @Test
    void fetchFromFallbackWhenRemoteReturnsHttpError() throws IOException, InterruptedException {
        var remoteZipPath = Paths.get(tempDir.toString(), sampleVersion, "servers.zip");
        setupZipTargetContent(remoteZipPath, sampleLspVersion);
        ArtifactUtils.deleteFile(remoteZipPath);

        String testFallbackVersion = "1.0.2";
        var zipPath = Paths.get(tempDir.toString(), testFallbackVersion, "servers.zip");
        var unzippedPath = Paths.get(tempDir.toString(), testFallbackVersion, "servers");
        ManifestArtifactVersion testFallbackSampleLspVersion = createLspVersion(testFallbackVersion);

        setupZipTargetContent(zipPath, testFallbackSampleLspVersion);

        sampleManifest = createManifest(List.of(sampleLspVersion, testFallbackSampleLspVersion));

        var mockResponse = createMockHttpResponse(remoteZipPath, HttpURLConnection.HTTP_BAD_REQUEST);
        when(httpClient.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<Path>>any()))
                .thenReturn(mockResponse);

        lspFetcher = createFetcher();
        var result = lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());

        assertInstallResult(result, LanguageServerLocation.FALLBACK, testFallbackVersion);
        assertTrue(zipContentsMatchUnzipped(zipPath, unzippedPath));
    }

    @Test
    void fetchWhenMultipleVersionsChooseLatest() throws IOException, InterruptedException {
        var oneAdditionalVersion = "1.8.3-rc.1";
        var oneAdditionalLspVersion = createLspVersion(oneAdditionalVersion);
        var secondAdditionalVersion = "1.8.3";
        var secondAdditionalLspVersion = createLspVersion(secondAdditionalVersion);
        sampleManifest = createManifest(List.of(sampleLspVersion, secondAdditionalLspVersion));

        var zipPath = Paths.get(tempDir.toString(), "remote", "servers.zip");
        var unzippedPath = Paths.get(tempDir.toString(), "remote", "servers");

        setupZipTargetContent(zipPath, secondAdditionalLspVersion);

        var mockResponse = createMockHttpResponse(zipPath, HttpURLConnection.HTTP_OK);
        when(httpClient.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<Path>>any()))
                .thenReturn(mockResponse);

        lspFetcher = createFetcher();
        var result = lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());

        var expectedAssetDirectory = Paths.get(tempDir.toString(), secondAdditionalVersion);
        assertEquals(expectedAssetDirectory.toString(), result.assetDirectory());
        assertEquals(LanguageServerLocation.REMOTE, result.location());
        assertEquals(secondAdditionalVersion, result.version());

        assertTrue(zipContentsMatchUnzipped(zipPath, unzippedPath));
    }

    @Test
    void fetchWhenMultipleLabelVersionsChooseLatest() throws IOException, InterruptedException {
        var oneAdditionalVersion = "1.8.3-beta.1";
        var oneAdditionalLspVersion = createLspVersion(oneAdditionalVersion);
        var secondAdditionalVersion = "1.8.3-rc.1";
        var secondAdditionalLspVersion = createLspVersion(secondAdditionalVersion);
        var thirdAdditionalVersion = "1.8.3-rc.2";
        var thirdAdditionalLspVersion = createLspVersion(thirdAdditionalVersion);

        sampleManifest = createManifest(List.of(sampleLspVersion, oneAdditionalLspVersion,
                secondAdditionalLspVersion, thirdAdditionalLspVersion));

        var zipPath = Paths.get(tempDir.toString(), "remote", "servers.zip");
        var unzippedPath = Paths.get(tempDir.toString(), "remote", "servers");

        setupZipTargetContent(zipPath, thirdAdditionalLspVersion);

        var mockResponse = createMockHttpResponse(zipPath, HttpURLConnection.HTTP_OK);
        when(httpClient.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<Path>>any()))
                .thenReturn(mockResponse);

        lspFetcher = createFetcher();
        var result = lspFetcher.fetch(PluginPlatform.MAC, PluginArchitecture.ARM_64, tempDir, Instant.now());

        var expectedAssetDirectory = Paths.get(tempDir.toString(), thirdAdditionalVersion);
        assertEquals(expectedAssetDirectory.toString(), result.assetDirectory());
        assertEquals(LanguageServerLocation.REMOTE, result.location());
        assertEquals(thirdAdditionalVersion, result.version());

        assertTrue(zipContentsMatchUnzipped(zipPath, unzippedPath));
    }

    @Test
    void testCleanup() throws IOException {

        //set up compatible versions
        String sampleLspVersionV2 = String.format("%s.1.0", majorVersion);
        String sampleLspVersionV3 = String.format("%s.2.0", majorVersion);
        sampleManifest = createManifest(
                List.of(
                        sampleLspVersion,
                        createLspVersion(sampleLspVersionV2),
                        createLspVersion(sampleLspVersionV3))
                );

        //create the compatible versions
        Path acceptedVersion1 = Files.createDirectory(tempDir.resolve("1.7.0"));
        Path acceptedVersion2 = Files.createDirectory(tempDir.resolve("1.2.0"));

        //create delisted versions
        Path delistedVersion1 = Files.createDirectory(tempDir.resolve("2.0.0"));
        Path delistedVersion2 = Files.createDirectory(tempDir.resolve("1.0.0"));

        //create extra version
        Path extraVersion1 = Files.createDirectory(tempDir.resolve("1.1.0"));

        //verify existence of files
        assertTrue(Files.exists(acceptedVersion1));
        assertTrue(Files.exists(acceptedVersion2));
        assertTrue(Files.exists(extraVersion1));
        assertTrue(Files.exists(delistedVersion1));
        assertTrue(Files.exists(delistedVersion2));

        lspFetcher = createFetcher();
        lspFetcher.cleanup(tempDir);

        //verify compatible versions still exist
        assertTrue(Files.exists(acceptedVersion1));
        assertTrue(Files.exists(acceptedVersion2));

        //verify delisted versions were deleted
        assertFalse(Files.exists(delistedVersion1));
        assertFalse(Files.exists(delistedVersion2));
        verify(mockLogger).info("Cleaning up 2 cached de-listed versions for Amazon Q Language Server");

        //verify extra versions were deleted
        assertFalse(Files.exists(extraVersion1));
        verify(mockLogger).info("Cleaning up 1 cached extra versions for Amazon Q Language Server");
    }

    @Test
    void testCleanupNullManifest() throws IOException {
        sampleManifest = null;
        Path delistedVersion1 = Files.createDirectory(tempDir.resolve("1.0.0"));
        lspFetcher = createFetcher();
        lspFetcher.cleanup(tempDir);

        assertTrue(Files.exists(tempDir));
        assertTrue(Files.exists(delistedVersion1));
    }

    private HttpResponse<Path> createMockHttpResponse(final Path file, final int statusCode) {
        @SuppressWarnings("unchecked")
        HttpResponse<Path> response = mock(HttpResponse.class);

        when(response.statusCode()).thenReturn(statusCode);
        when(response.body()).thenReturn(file);
        when(response.headers()).thenReturn(HttpHeaders.of(new HashMap<>(), (x, y) -> true));
        when(response.previousResponse()).thenReturn(Optional.empty());
        when(response.sslSession()).thenReturn(Optional.empty());
        when(response.version()).thenReturn(HttpClient.Version.HTTP_1_1);
        when(response.request()).thenReturn(null);
        when(response.uri()).thenReturn(null);

        return response;
    }

    private void assertInstallResult(final LspFetchResult result, final LanguageServerLocation expectedLocation,
            final String testVersion) {
        var expectedAssetDirectory = Paths.get(tempDir.toString(), testVersion);
        assertEquals(expectedAssetDirectory.toString(), result.assetDirectory());
        assertEquals(expectedLocation, result.location());
    }

    private void setupFileTargetContent(final String filename, final ManifestArtifactVersion lspVersion, final String hash)
            throws IOException, FileNotFoundException {
        var sampleContentPath = Paths.get(tempDir.toString(), lspVersion.serverVersion(), filename);

        setupFile(sampleContentPath);

        var contentHash = hash == null ? ArtifactUtils.calculateHash(sampleContentPath) : hash;
        var content = new Content(filename, "https://example.com", List.of("sha384:" + contentHash), 0);
        lspVersion.targets().get(0).contents().add(content);
    }

    private void setupZipTargetContent(final Path zipPath, final ManifestArtifactVersion lspVersion)
            throws IOException, FileNotFoundException {
        var unzippedPath = zipPath.getParent().resolve(ArtifactUtils.getFilenameWithoutExtension(zipPath));

        createTestFiles(unzippedPath.toString());
        createZipFile(unzippedPath, zipPath);

        var contentHash = ArtifactUtils.calculateHash(zipPath);
        var content = new Content(zipPath.getFileName().toString(), "https://example.com",
                List.of("sha384:" + contentHash), 0);
        lspVersion.targets().get(0).contents().add(content);
    }

    private boolean zipContentsMatchUnzipped(final Path zipPath, final Path unzippedFolder) {
        if (!Files.exists(zipPath) || !Files.isDirectory(unzippedFolder)) {
            return false;
        }

        try {
            var zipFiles = getFilesInZip(zipPath);
            var unzippedFiles = Files.list(unzippedFolder).map(Path::getFileName).map(Path::toString)
                    .collect(Collectors.toList());

            return zipFiles.stream().allMatch(unzippedFiles::contains);
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
    }

    private List<String> getFilesInZip(final Path zipPath) throws IOException {
        try (ZipFile zip = new ZipFile(zipPath.toFile())) {
            return zip.stream().map(entry -> Paths.get(entry.getName()).getFileName().toString())
                    .collect(Collectors.toList());
        }
    }

    private void createTestFiles(final String directory) throws IOException {
        for (int i = 1; i <= 3; i++) {
            setupFile(Paths.get(directory, String.valueOf(i)));
        }
    }

    private void setupFile(final Path filePath) throws IOException {
        Files.createDirectories(filePath.getParent());

        if (Files.notExists(filePath)) {
            Files.writeString(filePath, "hello");
        }
    }

    private void createZipFile(final Path folderToZip, final Path zipFilePath) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipFilePath))) {
            Files.walkFileTree(folderToZip, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) throws IOException {
                    ZipEntry zipEntry = new ZipEntry(folderToZip.relativize(file).toString());
                    zos.putNextEntry(zipEntry);
                    Files.copy(file, zos);
                    zos.closeEntry();
                    return FileVisitResult.CONTINUE;
                }
            });
        }
    }

    private static Stream<Arguments> versionsWithUnexpectedName() {
        return Stream.of(Arguments.of("1.9.0-a/../../b", "1.9.0-a/../../b"),
                Arguments.of("1.9.0-a\\..\\..\\b", "1.9.0-a\\\\..\\\\..\\\\b"),
                Arguments.of("1.9.0-a:b", "1.9.0-a:b"),
                Arguments.of("1.9.0.", "1.9.0."),
                Arguments.of("1.9.0 ", "1.9.0 "),
                Arguments.of("1.9.0-a\nb", "1.9.0-a\\nb"));
    }

    private static Stream<Arguments> incompatibleManifestVersions() {
        return Stream.of(Arguments.of("0.0.2"),
                Arguments.of("2.0.2"),
                Arguments.of("3.0.2"));
    }

    private void assertExceptionThrownWithMessage(final Exception exception, final String expectedMessage) {
        assertTrue(exception instanceof AmazonQPluginException);
        assertTrue(exception.getMessage().contains(expectedMessage));
    }

    private ManifestArtifactVersion createLspVersion(final String version) {
        var content = new ArrayList<Content>();
        var target = new Target(PluginPlatform.MAC.getValue(), PluginArchitecture.ARM_64.getValue(), content);
        var targets = List.of(target);
        return new ManifestArtifactVersion(version, false, null, null, null, null, targets);
    }

    private Manifest createManifest(final List<ManifestArtifactVersion> lspVersions) {
        return new Manifest(null, null, null, false, lspVersions);
    }

    private LspFetcher createFetcher() {
        return new RemoteLspFetcher.Builder().withManifest(sampleManifest).withVersionRange(versionRange)
                .withHttpClient(httpClient).build();
    }
}
