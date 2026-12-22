#!/usr/bin/env python3
"""Copies Clearwing's Java runtime and adds what the game needs from newer Java versions.

usage: patch_runtime.py <clearwing-vm> <output source dir>
Whole new classes live in switch/runtime; this script only extends classes that already exist.
"""
import re, shutil, sys
from pathlib import Path

vm, out = Path(sys.argv[1]), Path(sys.argv[2])
if out.exists():
    shutil.rmtree(out)
shutil.copytree(vm / "runtime/src", out)
(out / "java/util/zip/ZipOutputStream.java").unlink(missing_ok=True)  # does not compile outside the JDK it came from


def add(name, code, imports=""):
    """Puts members before the last brace of the outer class."""
    p = out / name
    s = p.read_text()
    cut = s.rindex("}")
    s = s[:cut] + code + "\n}\n"
    if imports:
        s = re.sub(r"(package [\w.]+;)", lambda m: m.group(1) + "\n" + imports, s, count=1)
    p.write_text(s)


def sub(name, old, new, count=1):
    p = out / name
    s = p.read_text()
    if old not in s:
        raise SystemExit(f"{name}: nothing to replace for {old!r}")
    p.write_text(s.replace(old, new, count))


def params(n, t):
    return ", ".join(f"{t} e{i}" for i in range(n))


def args(n):
    return ", ".join(f"e{i}" for i in range(n))


of = lambda kind, make: "\n".join(
    f"    static <E> {kind}<E> of({params(n, 'E')}) {{ return {make}(new Object[]{{{args(n)}}}); }}" for n in range(0, 11))

add("java/util/List.java", of("List", "Immutable.list") + """
    @SafeVarargs static <E> List<E> of(E... a) { return Immutable.list(a.clone()); }
    static <E> List<E> copyOf(Collection<? extends E> c) { return Immutable.list(c.toArray()); }
""")
add("java/util/Set.java", of("Set", "Immutable.set") + """
    @SafeVarargs static <E> Set<E> of(E... a) { return Immutable.set(a); }
    static <E> Set<E> copyOf(Collection<? extends E> c) { return Immutable.set(new LinkedHashSet<E>(c).toArray()); }
""")
add("java/util/Map.java", "\n".join(
    "    static <K, V> Map<K, V> of(" + ", ".join(f"K k{i}, V v{i}" for i in range(n)) + ") { return Immutable.map(new Object[]{"
    + ", ".join(f"k{i}, v{i}" for i in range(n)) + "}); }" for n in range(0, 11)) + """
    static <K, V> Map<K, V> copyOf(Map<? extends K, ? extends V> m) {
        return (Map<K, V>) Collections.unmodifiableMap(new LinkedHashMap<K, V>(m));
    }
""")
sub("java/util/Map.java", "interface Entry<K,V> {", """interface Entry<K,V> {
        static <K, V> Comparator<Map.Entry<K, V>> comparingByValue(Comparator<? super V> c) {
            return (a, b) -> c.compare(a.getValue(), b.getValue());
        }
""")
add("java/util/Collection.java", """
    default java.util.stream.Stream<E> stream() { return java.util.stream.Stream.over(this); }
    default boolean removeIf(java.util.function.Predicate<? super E> filter) {
        boolean any = false;
        for (Iterator<E> i = iterator(); i.hasNext(); ) if (filter.test(i.next())) {
            i.remove();
            any = true;
        }
        return any;
    }
""")
add("java/util/Arrays.java", """
    public static <T> java.util.stream.Stream<T> stream(T[] a) { return java.util.stream.Stream.over(asList(a)); }
    public static java.util.stream.LongStream stream(long[] a) { return new java.util.stream.LongStream(a); }
""")

# --- numbers and text
add("java/lang/String.java", """
    public boolean isBlank() { return strip().isEmpty(); }
    public String strip() {
        int a = 0, b = length();
        while (a < b && Character.isWhitespace(charAt(a))) a++;
        while (b > a && Character.isWhitespace(charAt(b - 1))) b--;
        return a == 0 && b == length() ? this : substring(a, b);
    }
    public String repeat(int n) {
        StringBuilder s = new StringBuilder(Math.max(1, length() * n));
        for (int i = 0; i < n; i++) s.append(this);
        return s.toString();
    }
    public static String join(CharSequence by, Iterable<? extends CharSequence> parts) {
        StringBuilder s = new StringBuilder();
        boolean first = true;
        for (CharSequence p : parts) {
            if (!first) s.append(by);
            first = false;
            s.append(p);
        }
        return s.toString();
    }
    public static String join(CharSequence by, CharSequence... parts) { return join(by, java.util.Arrays.asList(parts)); }
    public java.util.stream.IntStream chars() {
        int[] c = new int[length()];
        for (int i = 0; i < c.length; i++) c[i] = charAt(i);
        return new java.util.stream.IntStream(c);
    }
    public String formatted(Object... args) { return format(this, args); }
""")
add("java/lang/StringBuilder.java", "    public boolean isEmpty() { return length() == 0; }")
sub("java/lang/String.java", "public native String replace(CharSequence a, CharSequence b);/*", """public String replace(CharSequence a, CharSequence b) {
        String from = a.toString(), to = b.toString();
        int at = indexOf(from);
        if (at < 0) return this;
        StringBuilder s = new StringBuilder();
        int done = 0;
        while (at >= 0) {
            s.append(substring(done, at)).append(to);
            done = at + from.length();
            if (from.isEmpty()) {
                if (at >= length()) break;
                s.append(charAt(at));
                done = at + 1;
                at = done;
            } else at = indexOf(from, done);
        }
        return done < length() ? s.append(substring(done)).toString() : s.toString();
    }/*""")

p = out / "java/lang/Double.java"
s = p.read_text()
i = s.index("public static java.lang.String toString(double d)")
k = s.index("native static java.lang.String toStringImpl", i)
s = s[:i] + "public static java.lang.String toString(double d) { return java.util.Numbers.text(d); }" + "\n    " + s[k:]
s = s.replace("return StringToReal.parseDouble(s);", "return java.util.Numbers.parse(s);")
p.write_text(s)
add("java/lang/Boolean.java", """
    public static boolean getBoolean(String key) { return "true".equalsIgnoreCase(System.getProperty(key)); }
""")

p = out / "java/util/Formatter.java"
p.write_text("""package java.util;

public class Formatter {
    private final StringBuilder out = new StringBuilder();

    public Formatter format(String f, Object... args) {
        out.append(Numbers.format(f, args));
        return this;
    }

    @Override
    public String toString() {
        return out.toString();
    }
}
""")

# --- system: the original clock has milliseconds only and the property cache mixes up keys
sub("java/lang/System.java", "public static native java.lang.String getProperty(java.lang.String key);", """private static final HashMap<String, String> PROPERTIES = new HashMap<>();
    private static native String platformProperty(String key);
    public static String getProperty(String key) {
        synchronized (PROPERTIES) {
            if (PROPERTIES.containsKey(key)) return PROPERTIES.get(key);
        }
        return platformProperty(key);
    }
    public static String setProperty(String key, String value) {
        synchronized (PROPERTIES) {
            String old = getProperty(key);
            PROPERTIES.put(key, value);
            return old;
        }
    }
    public static String clearProperty(String key) {
        synchronized (PROPERTIES) {
            String old = getProperty(key);
            PROPERTIES.remove(key);
            return old;
        }
    }""")
s = (out / "java/lang/System.java").read_text()
s = re.sub(r"public static long nanoTime\(\) \{[^}]*\}", "public static native long nanoTime();", s)
(out / "java/lang/System.java").write_text(s)

# --- Random: the same numbers as Java
sub("java/util/Random.java", "return nextInt() % 2 == 0;", "return next(1) != 0;")
add("java/util/Random.java", """
    private double spare;
    private boolean hasSpare;
    public double nextGaussian() {
        if (hasSpare) {
            hasSpare = false;
            return spare;
        }
        double a, b, s;
        do {
            a = 2 * nextDouble() - 1;
            b = 2 * nextDouble() - 1;
            s = a * a + b * b;
        } while (s >= 1 || s == 0);
        double k = Math.sqrt(-2 * Math.log(s) / s);
        spare = b * k;
        hasSpare = true;
        return a * k;
    }
""")

# --- enums: unknown names must throw, as Java does
sub("java/lang/Enum.java", "} catch (NoSuchFieldException | IllegalAccessException ignored) {}\n        return null;",
    "} catch (NoSuchFieldException | IllegalAccessException ignored) {}\n        throw new IllegalArgumentException(\"No enum constant \" + enumType.getName() + \".\" + name);")
s = (out / "java/lang/Enum.java").read_text()
s = re.sub(r"public final Class<E> getDeclaringClass\(\) \{\s*return null;",
           "public final Class<E> getDeclaringClass() {\n        Class c = getClass();\n        return c.getSuperclass() == Enum.class ? c : c.getSuperclass();", s)
(out / "java/lang/Enum.java").write_text(s)

# --- streams, files and resources
add("java/io/InputStream.java", """
    public byte[] readNBytes(int max) throws IOException {
        java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
        byte[] part = new byte[16384];
        int left = max;
        while (left > 0) {
            int n = read(part, 0, Math.min(left, part.length));
            if (n < 0) break;
            all.write(part, 0, n);
            left -= n;
        }
        return all.toByteArray();
    }
    public byte[] readAllBytes() throws IOException { return readNBytes(Integer.MAX_VALUE); }
    public int readNBytes(byte[] b, int off, int len) throws IOException {
        int done = 0;
        while (done < len) {
            int n = read(b, off + done, len - done);
            if (n < 0) break;
            done += n;
        }
        return done;
    }
""")
s = (out / "java/lang/Class.java").read_text()
s = re.sub(r"(public java\.io\.InputStream getResourceAsStream\([^)]*\)\s*\{)\s*return null;", r"\1 return java.nio.file.Files.resource(name);", s)
s = re.sub(r"(public java\.net\.URL getResource\([^)]*\)\s*\{)\s*return null;",
           r"\1 return java.nio.file.Files.hasResource(name) ? java.net.URL.PRESENT : null;", s)
(out / "java/lang/Class.java").write_text(s)
for p in (out / "java/net").glob("*.java"):
    if not p.name.startswith("URI"):
        p.unlink()
# printf kept one Formatter whose text grew with every call
f = out / "java/io/PrintStream.java"
t = f.read_text()
assert "print(formatter.format(format, args));" in t
f.write_text(t.replace("print(formatter.format(format, args));", "print(new Formatter().format(format, args));"))

(out / "java/net/InetAddress.java").write_text("package java.net;\n\n/** Only named by SecurityManager. */\npublic class InetAddress {\n}\n")
(out / "java/net/URL.java").write_text("""package java.net;

/** Only says that a resource exists; the game never opens one through it. */
public final class URL {
    public static final URL PRESENT = new URL();

    private URL() {
    }
}
""")
sub("java/security/MessageDigest.java", 'case "MD5":', 'case "SHA-256": return new Sha256();\n            case "MD5":')

# --- text: a Charset object is always supported, so these throw nothing
sub("java/lang/String.java", "public String(byte[] bytes, java.nio.charset.Charset charset) throws java.io.UnsupportedEncodingException {\n        this(bytes, 0, bytes.length, charset.displayName());",
    "public String(byte[] bytes, java.nio.charset.Charset charset) {\n        this(chars(bytes, 0, bytes.length, charset.displayName()));")
sub("java/lang/String.java", "int length, Charset charset) throws java.io.UnsupportedEncodingException {\n        this(bytes, offset, length, charset.displayName());",
    "int length, Charset charset) {\n        this(chars(bytes, offset, length, charset.displayName()));")
sub("java/lang/String.java", "public byte[] getBytes(Charset charset) throws java.io.UnsupportedEncodingException {\n        return getBytes(charset.displayName());",
    """private static char[] chars(byte[] b, int offset, int length, String encoding) {
        try {
            return new String(b, offset, length, encoding).toCharArray();
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalArgumentException(encoding);
        }
    }

    public byte[] getBytes(Charset charset) {
        try {
            return getBytes(charset.displayName());
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalArgumentException(charset.displayName());
        }""")
add("java/lang/IllegalStateException.java", """
    public IllegalStateException(String s, Throwable cause) { super(s, cause); }
    public IllegalStateException(Throwable cause) { super(cause); }
""")

shutil.copytree(Path(__file__).parent.parent / "runtime", out, dirs_exist_ok=True)
