package net.akaritakai.stream.chat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

public class FortuneStore implements FortuneStoreMBean{

    private static final Logger LOG = LoggerFactory.getLogger(FortuneStore.class);


    private final List<File> _fortuneFiles;
    private final RandomGenerator _random;

    public FortuneStore() {
        _fortuneFiles = new ArrayList<>();
        try {
            _random = SecureRandom.getInstanceStrong();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        }
    }

    FortuneStore(RandomGenerator random) {
        _fortuneFiles = new ArrayList<>();
        _random = random;
    }

    @Override
    public boolean removeFile(File file) {
        return _fortuneFiles.remove(file);
    }

    @Override
    public boolean addFile(File file) {
        return _fortuneFiles.add(file);
    }

    @Override
    public List<String> randomFortune() {
        List<File> files = _fortuneFiles.stream().filter(file -> file.length() > 0).toList();
        if (files.isEmpty()) {
            return List.of();
        }
        long position = _random.nextLong(files.stream().mapToLong(File::length).sum());
        int first = 0;
        while (first < files.size() - 1 && position >= files.get(first).length()) {
            position -= files.get(first++).length();
        }
        List<String> saying = sayingAt(files.get(first), position);
        // Nothing from there to the end of the file: go on with the files after it, then back round to its own start
        for (int i = 1; saying.isEmpty() && i <= files.size(); i++) {
            saying = sayingAt(files.get((first + i) % files.size()), 0);
        }
        return saying;
    }

    /** The lines of the saying at position, or of the next one if that is blank; empty if none follows. */
    private static List<String> sayingAt(File file, long position) {
        List<String> lines = new ArrayList<>();
        try {
            byte[] text = Files.readAllBytes(file.toPath());
            int start = sayingStart(text, (int) Math.min(position, text.length));
            for (String line : new String(text, start, text.length - start, StandardCharsets.UTF_8).lines().toList()) {
                if (!isSeparator(line)) {
                    lines.add(line);
                } else if (isBlank(lines)) {
                    lines.clear();
                } else {
                    return lines;
                }
            }
        } catch (IOException ex) {
            LOG.warn("Failed to read fortune from {}", file, ex);
            return List.of();
        }
        return isBlank(lines) ? List.of() : lines;
    }

    /** Where the last % line at or before position starts, or 0. */
    private static int sayingStart(byte[] text, int position) {
        int end = position;
        while (end < text.length && text[end] != '\n') {
            end++;
        }
        while (end > 0) {
            int start = end;
            while (start > 0 && text[start - 1] != '\n') {
                start--;
            }
            if (isSeparator(new String(text, start, end - start, StandardCharsets.UTF_8))) {
                return start;
            }
            end = start - 1;
        }
        return 0;
    }

    private static boolean isSeparator(String line) {
        return line.trim().equals("%");
    }

    private static boolean isBlank(List<String> lines) {
        return lines.stream().allMatch(String::isBlank);
    }
}
