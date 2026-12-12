package com.scrimmy.client.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

/** Local CSV directory and filenames used by the client diagnostics modules. */
public final class LocalCsvFiles {
    private LocalCsvFiles() {}

    public static Path directory(Path gameDirectory, String name) {
        return gameDirectory.resolve("scrimmyclient").resolve(name);
    }

    public static void createDirectory(Path directory) throws IOException {
        Files.createDirectories(directory);
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Report folder is not a directory: " + directory);
    }

    public static Path filename(Path directory, String prefix, long timeMillis) {
        String date = Instant.ofEpochMilli(timeMillis).toString().replace(':', '-');
        return directory.resolve(prefix + "-" + date + "-" + UUID.randomUUID() + ".csv");
    }
}
