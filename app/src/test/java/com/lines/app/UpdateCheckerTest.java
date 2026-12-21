package com.lines.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UpdateCheckerTest {

    private static final String RELEASE = "{"
            + "\"tag_name\":\"v1.2\","
            + "\"html_url\":\"https://github.com/entat/LinesApp/releases/tag/v1.2\","
            + "\"assets\":[{\"name\":\"LinesApp.apk\",\"state\":\"uploaded\","
            + "\"size\":15000000,"
            + "\"browser_download_url\":\"https://example.com/LinesApp.apk\"}]}";

    @Test
    public void newerReleaseOffersApkDownload() {
        UpdateChecker.Update update = UpdateChecker.parse(RELEASE, "1.1");
        assertNotNull(update);
        assertEquals("1.2", update.version);
        assertEquals("https://example.com/LinesApp.apk", update.downloadUrl);
    }

    @Test
    public void currentOrOlderReleaseIsIgnored() {
        assertNull(UpdateChecker.parse(RELEASE, "1.2"));
        assertNull(UpdateChecker.parse(RELEASE, "2.0"));
    }

    @Test
    public void releaseWithoutApkFallsBackToReleasePage() {
        String json = "{\"tag_name\":\"v2.0\",\"html_url\":"
                + "\"https://github.com/entat/LinesApp/releases/tag/v2.0\","
                + "\"assets\":[]}";
        UpdateChecker.Update update = UpdateChecker.parse(json, "1.1");
        assertNotNull(update);
        assertTrue(update.downloadUrl.endsWith("/v2.0"));
    }

    @Test
    public void brokenApkAssetFallsBackToReleasePage() {
        String json = "{\"tag_name\":\"v2.0\",\"html_url\":"
                + "\"https://github.com/entat/LinesApp/releases/tag/v2.0\","
                + "\"assets\":["
                + "{\"name\":\"LinesApp.apk\",\"state\":\"starter\","
                + "\"size\":15000000,"
                + "\"browser_download_url\":\"https://example.com/a.apk\"},"
                + "{\"name\":\"empty.apk\",\"state\":\"uploaded\",\"size\":0,"
                + "\"browser_download_url\":\"https://example.com/b.apk\"},"
                + "{\"name\":\"plain.apk\",\"state\":\"uploaded\","
                + "\"size\":15000000,"
                + "\"browser_download_url\":\"http://example.com/c.apk\"}]}";
        UpdateChecker.Update update = UpdateChecker.parse(json, "1.1");
        assertNotNull(update);
        assertTrue(update.downloadUrl.endsWith("/v2.0"));
    }

    @Test
    public void appNamedApkWinsOverOtherApks() {
        String json = "{\"tag_name\":\"v2.0\",\"html_url\":"
                + "\"https://github.com/entat/LinesApp/releases/tag/v2.0\","
                + "\"assets\":["
                + "{\"name\":\"other.apk\",\"state\":\"uploaded\","
                + "\"size\":100,"
                + "\"browser_download_url\":\"https://example.com/other.apk\"},"
                + "{\"name\":\"LinesApp-2.0.apk\",\"state\":\"uploaded\","
                + "\"size\":15000000,"
                + "\"browser_download_url\":\"https://example.com/lines.apk\"}]}";
        UpdateChecker.Update update = UpdateChecker.parse(json, "1.1");
        assertNotNull(update);
        assertEquals("https://example.com/lines.apk", update.downloadUrl);
    }

    @Test
    public void draftAndPrereleaseAreNeverOffered() {
        assertNull(UpdateChecker.parse(
                RELEASE.replace("\"tag_name\"", "\"draft\":true,\"tag_name\""),
                "1.1"));
        assertNull(UpdateChecker.parse(
                RELEASE.replace("\"tag_name\"",
                        "\"prerelease\":true,\"tag_name\""),
                "1.1"));
    }

    @Test
    public void nonVersionTagsAreIgnored() {
        assertNull(UpdateChecker.parse(
                RELEASE.replace("v1.2", "release-2026"), "1.1"));
        assertNull(UpdateChecker.parse(
                RELEASE.replace("v1.2", "v9.9-beta"), "1.1"));
    }

    @Test
    public void failureIsNotAnUpToDateAnswer() {
        assertFalse(UpdateChecker.parseResult("not json", "1.1").succeeded);
        assertFalse(UpdateChecker.parseResult("[1,2]", "1.1").succeeded);
        UpdateChecker.Result current =
                UpdateChecker.parseResult(RELEASE, "1.2");
        assertTrue(current.succeeded);
        assertNull(current.update);
        UpdateChecker.Result newer =
                UpdateChecker.parseResult(RELEASE, "1.1");
        assertTrue(newer.succeeded);
        assertNotNull(newer.update);
    }

    @Test
    public void versionComparisonIsNumeric() {
        assertTrue(UpdateChecker.compareVersions("v1.10", "1.9") > 0);
        assertTrue(UpdateChecker.compareVersions("1.0", "v1.0.0") == 0);
        assertTrue(UpdateChecker.compareVersions("v1.1", "1.2") < 0);
    }

    @Test
    public void garbageIsIgnored() {
        assertNull(UpdateChecker.parse("not json", "1.0"));
        assertNull(UpdateChecker.parse("{}", "1.0"));
    }
}
