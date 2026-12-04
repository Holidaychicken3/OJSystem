package com.ojsystem.client.student;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** 本地草稿：{@code ~/.ojsystem/drafts/<account>/<problemId>.java}，UTF-8 原子写。 */
public final class DraftStore {

    private final Path directory;

    public DraftStore(Path directory) {
        this.directory = directory;
    }

    public static DraftStore defaultLocation(String account) {
        String safe = account == null || account.isBlank()
                ? "anonymous" : account.replaceAll("[^A-Za-z0-9_.-]", "_");
        return new DraftStore(Path.of(System.getProperty("user.home"), ".ojsystem", "drafts", safe));
    }

    public String load(long problemId) {
        Path file = file(problemId);
        if (!Files.exists(file)) {
            return "";
        }
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    public void save(long problemId, String code) {
        Path file = file(problemId);
        try {
            Files.createDirectories(directory);
            Path temp = Files.createTempFile(directory, "draft-" + problemId + "-", ".tmp");
            Files.writeString(temp, code == null ? "" : code, StandardCharsets.UTF_8);
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new IllegalStateException("草稿保存失败", e);
        }
    }

    public Path file(long problemId) {
        return directory.resolve(problemId + ".java");
    }
}
