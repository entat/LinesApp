package com.lines.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UpdateCheckerTest {

    private static final String RELEASE = "{"
            + "\"tag_name\":\"v1.2\","
            + "\"html_url\":\"https://github.com/entat/LinesApp/releases/tag/v1.2\","
            + "\"assets\":[{\"name\":\"LinesApp.apk\","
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
