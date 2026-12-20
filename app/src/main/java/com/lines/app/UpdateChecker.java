package com.lines.app;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Quiet update check against the project's GitHub releases.
 *
 * The app asks the public GitHub API for the latest release of
 * entat/LinesApp (no key, no secret in the app) and compares its
 * tag, e.g. "v1.2", with the installed version name. When the
 * release is newer, the user is offered a download: the release's
 * APK asset when one is attached, otherwise the release page.
 * Installation itself stays with Android's normal installer, so
 * the user always confirms and the signing key must match.
 *
 * For this to ever fire, a release must be published on GitHub
 * with a higher version tag than the installed app and an APK
 * attached. Commits and pull requests alone do not trigger it.
 */
final class UpdateChecker {

    static final String LATEST_RELEASE_URL =
            "https://api.github.com/repos/entat/LinesApp/releases/latest";

    static final class Update {
        final String version;
        final String downloadUrl;

        Update(String version, String downloadUrl) {
            this.version = version;
            this.downloadUrl = downloadUrl;
        }
    }

    private UpdateChecker() {
    }

    /**
     * Returns the available update, or null when the installed
     * version is current, there is no release, or anything fails.
     * Never throws: an update check must not disturb the board.
     */
    static Update check(String installedVersion) {
        try {
            String json = HttpJsonClient.get(LATEST_RELEASE_URL, 10_000);
            return parse(json, installedVersion);
        } catch (Exception e) {
            return null;
        }
    }

    /** Visible for tests. */
    static Update parse(String json, String installedVersion) {
        try {
            JsonObject release = JsonParser.parseString(json)
                    .getAsJsonObject();
            String tag = asString(release.get("tag_name"));
            if (tag == null || compareVersions(tag, installedVersion) <= 0) {
                return null;
            }
            String url = null;
            JsonElement assets = release.get("assets");
            if (assets != null && assets.isJsonArray()) {
                JsonArray array = assets.getAsJsonArray();
                for (JsonElement element : array) {
                    if (!element.isJsonObject()) {
                        continue;
                    }
                    JsonObject asset = element.getAsJsonObject();
                    String name = asString(asset.get("name"));
                    if (name != null
                            && name.toLowerCase().endsWith(".apk")) {
                        url = asString(asset.get("browser_download_url"));
                        break;
                    }
                }
            }
            if (url == null) {
                url = asString(release.get("html_url"));
            }
            return url == null ? null
                    : new Update(normalize(tag), url);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Compares dotted versions like "v1.2" and "1.10.1". */
    static int compareVersions(String a, String b) {
        int[] left = parts(a);
        int[] right = parts(b);
        int length = Math.max(left.length, right.length);
        for (int i = 0; i < length; i++) {
            int x = i < left.length ? left[i] : 0;
            int y = i < right.length ? right[i] : 0;
            if (x != y) {
                return Integer.compare(x, y);
            }
        }
        return 0;
    }

    private static int[] parts(String version) {
        if (version == null) {
            return new int[0];
        }
        String[] split = normalize(version).split("[^0-9]+");
        java.util.List<Integer> numbers = new java.util.ArrayList<>();
        for (String piece : split) {
            if (!piece.isEmpty()) {
                try {
                    numbers.add(Integer.parseInt(piece));
                } catch (NumberFormatException ignored) {
                    // Skip anything that is not a plain number.
                }
            }
        }
        int[] result = new int[numbers.size()];
        for (int i = 0; i < numbers.size(); i++) {
            result[i] = numbers.get(i);
        }
        return result;
    }

    private static String normalize(String version) {
        String trimmed = version.trim();
        return trimmed.startsWith("v") || trimmed.startsWith("V")
                ? trimmed.substring(1) : trimmed;
    }

    private static String asString(JsonElement element) {
        return element != null && element.isJsonPrimitive()
                ? element.getAsString() : null;
    }
}
