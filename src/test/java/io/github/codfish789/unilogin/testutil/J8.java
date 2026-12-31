package io.github.codfish789.unilogin.testutil;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;

/**
 * Java 8 compatible replacements for the Java 11 convenience APIs used by the original test
 * suite (Files.readString/writeString, Path.of, String.repeat, Optional.orElseThrow(),
 * InputStream.readAllBytes). Main code targets Java 8 bytecode (class major 52), and this branch
 * compiles and runs its tests on JDK 8.
 */
public final class J8 {
    private J8() {
    }

    public static String readString(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    public static String readString(Path path, Charset charset) throws IOException {
        return new String(Files.readAllBytes(path), charset);
    }

    public static void writeString(Path path, CharSequence text) throws IOException {
        writeString(path, text, StandardCharsets.UTF_8);
    }

    public static void writeString(Path path, CharSequence text, Charset charset) throws IOException {
        Files.write(path, text.toString().getBytes(charset));
    }

    public static Path path(String first, String... more) {
        return Paths.get(first, more);
    }

    public static String repeat(String value, int count) {
        StringBuilder sb = new StringBuilder(value.length() * Math.max(0, count));
        for (int i = 0; i < count; i++) {
            sb.append(value);
        }
        return sb.toString();
    }

    public static <T> T orElseThrow(Optional<T> value) {
        return value.get();
    }

    public static boolean isEmpty(Optional<?> value) {
        return value == null || !value.isPresent();
    }

    public static byte[] readAllBytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
