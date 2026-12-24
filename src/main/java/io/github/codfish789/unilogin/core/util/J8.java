package io.github.codfish789.unilogin.core.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Small Java 8 compatibility helpers. UniLogin targets Java 8 bytecode (class major 52) on every
 * loader, including Fabric 1.16.5; these helpers provide the immutable collection factories and
 * file/string conveniences that later JDKs added, with identical semantics.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public final class J8 {
    private J8() {
    }

    @SafeVarargs
    public static <T> List<T> list(T... items) {
        return Collections.unmodifiableList(new ArrayList<T>(Arrays.asList(items)));
    }

    @SafeVarargs
    public static <T> Set<T> set(T... items) {
        return Collections.unmodifiableSet(new LinkedHashSet<T>(Arrays.asList(items)));
    }

    /** Key/value pairs in order; throws IllegalArgumentException on an odd argument count. */
    public static <K, V> Map<K, V> map(Object... kv) {
        if ((kv.length & 1) != 0) {
            throw new IllegalArgumentException("Odd number of arguments for map");
        }
        Map<K, V> m = new LinkedHashMap<K, V>();
        for (int i = 0; i < kv.length; i += 2) {
            K key = (K) kv[i];
            if (m.containsKey(key)) {
                throw new IllegalArgumentException("Duplicate key: " + key);
            }
            m.put(key, (V) kv[i + 1]);
        }
        return Collections.unmodifiableMap(m);
    }

    public static <T> List<T> copyList(Collection<? extends T> source) {
        return Collections.unmodifiableList(new ArrayList<T>(source));
    }

    public static <T> Set<T> copySet(Collection<? extends T> source) {
        return Collections.unmodifiableSet(new LinkedHashSet<T>(source));
    }

    /** Equivalent of String.repeat (Java 11) on Java 8. */
    public static String repeat(String s, int count) {
        if (count < 0) {
            throw new IllegalArgumentException("count is negative: " + count);
        }
        if (count == 0 || s.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length() * count);
        for (int i = 0; i < count; i++) {
            sb.append(s);
        }
        return sb.toString();
    }

    /** Equivalent of Files.readString(Path, Charset) (Java 11) on Java 8. */
    public static String readString(Path path) throws IOException {
        return readString(path, StandardCharsets.UTF_8);
    }

    public static String readString(Path path, Charset charset) throws IOException {
        return new String(Files.readAllBytes(path), charset);
    }

    /** Equivalent of Files.writeString(Path, CharSequence, Charset) (Java 11) on Java 8. */
    public static Path writeString(Path path, CharSequence content) throws IOException {
        return writeString(path, content, StandardCharsets.UTF_8);
    }

    public static Path writeString(Path path, CharSequence content, Charset charset) throws IOException {
        Files.write(path, content.toString().getBytes(charset));
        return path;
    }

    public static Path path(String first, String... more) {
        return Paths.get(first, more);
    }

    /** Key set of a Gson JsonObject (JsonObject.keySet was added in Gson 2.8.2; MC 1.16.5 ships 2.8.0). */
    public static Set<String> keys(JsonObject obj) {
        Set<String> keys = new LinkedHashSet<String>();
        for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
            keys.add(e.getKey());
        }
        return keys;
    }

    /** Deep copy of a Gson element on Gson 2.8.0 (deepCopy was added in Gson 2.8.2). */
    @SuppressWarnings("unchecked")
    public static <T extends JsonElement> T deepCopy(T element) {
        if (element == null) {
            return null;
        }
        return (T) new JsonParser().parse(element.toString());
    }

    /** Java 8 equivalent of CompletableFuture.failedFuture (Java 9+). */
    public static <T> CompletableFuture<T> failedFuture(Throwable ex) {
        CompletableFuture<T> future = new CompletableFuture<T>();
        future.completeExceptionally(ex);
        return future;
    }

    /** Java 8 equivalent of CompletableFuture.completedFuture (exists in Java 8, kept for symmetry). */
    public static <T> CompletableFuture<T> completedFuture(T value) {
        return CompletableFuture.completedFuture(value);
    }

    /** Java 8 equivalent of String.strip() for ASCII whitespace trims used by upstream code. */
    public static String strip(String s) {
        return s == null ? null : s.trim();
    }

    /** Java 8 equivalent of List.of() etc. for immutable singleton. */
    public static <T> List<T> singletonList(T item) {
        return Collections.singletonList(item);
    }
}
