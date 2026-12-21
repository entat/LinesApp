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

    /**
     * Outcome of one check. {@code succeeded} separates "GitHub
     * answered and there is no newer release" from "the check
     * itself failed" (offline, rate limited, broken response), so
     * a failure can be retried soon instead of being mistaken for
     * an up-to-date answer for a whole day.
     */
    static final class Result {
        final boolean succeeded;
        final Update update;

        private Result(boolean succeeded, Update update) {
            this.succeeded = succeeded;
            this.update = update;
        }

        static Result failure() {
            return new Result(false, null);
        }

        static Result answer(Update update) {
            return new Result(true, update);
        }
    }

    private UpdateChecker() {
    }

    /** Never throws: an update check must not disturb the board. */
    static Result check(String installedVersion) {
        try {
            String json = HttpJsonClient.get(LATEST_RELEASE_URL, 10_000);
            return parseResult(json, installedVersion);
        } catch (Exception e) {
            return Result.failure();
        }
    }

    /** Visible for tests. */
    static Update parse(String json, String installedVersion) {
        return parseResult(json, installedVersion).update;
    }

    /** Visible for tests. */
    static Result parseResult(String json, String installedVersion) {
        try {
            JsonElement root = JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                return Result.failure();
            }
            JsonObject release = root.getAsJsonObject();
            if (asBoolean(release.get("draft"))
                    || asBoolean(release.get("prerelease"))) {
                return Result.answer(null);
            }
            String tag = asString(release.get("tag_name"));
            if (!isVersionTag(tag)) {
                return Result.answer(null);
            }
            if (compareVersions(tag, installedVersion) <= 0) {
                return Result.answer(null);
            }
            String url = apkAssetUrl(release.get("assets"));
            if (url == null) {
                url = httpsUrl(asString(release.get("html_url")));
            }
            return Result.answer(url == null ? null
                    : new Update(normalize(tag), url));
        } catch (RuntimeException e) {
            return Result.failure();
        }
    }

    /**
     * Picks a usable APK asset: fully uploaded, non-empty, and
     * served over HTTPS. When several APKs are attached, the one
     * whose name mentions the app wins.
     */
    private static String apkAssetUrl(JsonElement assets) {
        if (assets == null || !assets.isJsonArray()) {
            return null;
        }
        String fallback = null;
        JsonArray array = assets.getAsJsonArray();
        for (JsonElement element : array) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject asset = element.getAsJsonObject();
            String name = asString(asset.get("name"));
            String state = asString(asset.get("state"));
            if (name == null || !name.toLowerCase().endsWith(".apk")
                    || (state != null && !"uploaded".equals(state))
                    || asLong(asset.get("size")) <= 0) {
                continue;
            }
            String url = httpsUrl(
                    asString(asset.get("browser_download_url")));
            if (url == null) {
                continue;
            }
            if (name.toLowerCase().contains("lines")) {
                return url;
            }
            if (fallback == null) {
                fallback = url;
            }
        }
        return fallback;
    }

    private static String httpsUrl(String url) {
        return url != null && url.startsWith("https://") ? url : null;
    }

    /** Tags must look like v1.2 or 1.2.3, nothing fancier. */
    static boolean isVersionTag(String tag) {
        return tag != null
                && tag.trim().matches("[vV]?\\d+(\\.\\d+){0,3}");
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
        if (!isVersionTag(version)) {
            return new int[0];
        }
        String[] split = normalize(version).split("\\.");
        int[] result = new int[split.length];
        for (int i = 0; i < split.length; i++) {
            try {
                result[i] = Integer.parseInt(split[i]);
            } catch (NumberFormatException ignored) {
                result[i] = 0;
            }
        }
        return result;
    }

    private static String normalize(String version) {
        String trimmed = version.trim();
        return trimmed.startsWith("v") || trimmed.startsWith("V")
                ? trimmed.substring(1) : trimmed;
    }

    private static String asString(JsonElement element) {
        try {
            return element != null && element.isJsonPrimitive()
                    ? element.getAsString() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean asBoolean(JsonElement element) {
        return element != null && element.isJsonPrimitive()
                && element.getAsJsonPrimitive().isBoolean()
                && element.getAsBoolean();
    }

    private static long asLong(JsonElement element) {
        try {
            return element != null && element.isJsonPrimitive()
                    ? element.getAsLong() : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }
}
