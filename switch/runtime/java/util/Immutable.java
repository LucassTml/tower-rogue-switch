package java.util;

/** Behind List.of, Set.of and Map.of. Sets and maps keep the order they were written in. */
final class Immutable {
    private Immutable() {
    }

    static <E> List<E> list(Object[] a) {
        for (Object o : a) Objects.requireNonNull(o);
        return (List<E>) Collections.unmodifiableList(Arrays.asList(a));
    }

    static <E> Set<E> set(Object[] a) {
        LinkedHashSet<Object> s = new LinkedHashSet<>();
        for (Object o : a) if (!s.add(Objects.requireNonNull(o))) throw new IllegalArgumentException("duplicate element: " + o);
        return (Set<E>) Collections.unmodifiableSet(s);
    }

    static <K, V> Map<K, V> map(Object[] a) {
        LinkedHashMap<Object, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < a.length; i += 2)
            if (m.put(Objects.requireNonNull(a[i]), Objects.requireNonNull(a[i + 1])) != null) throw new IllegalArgumentException("duplicate key: " + a[i]);
        return (Map<K, V>) Collections.unmodifiableMap(m);
    }
}
