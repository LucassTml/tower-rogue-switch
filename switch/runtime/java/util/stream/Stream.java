package java.util.stream;

import java.util.*;
import java.util.function.*;

/** Streams over a list in memory. Every step runs at once, which is all the game's short pipelines need. */
public final class Stream<T> implements AutoCloseable {
    private final List<T> items;

    private Stream(List<T> items) {
        this.items = items;
    }

    public static <T> Stream<T> over(Collection<? extends T> c) {
        return new Stream<>(new ArrayList<>(c));
    }

    public Stream<T> filter(Predicate<? super T> p) {
        List<T> out = new ArrayList<>();
        for (T t : items) if (p.test(t)) out.add(t);
        return new Stream<>(out);
    }

    public <R> Stream<R> map(Function<? super T, ? extends R> f) {
        List<R> out = new ArrayList<>(items.size());
        for (T t : items) out.add(f.apply(t));
        return new Stream<>(out);
    }

    public IntStream mapToInt(ToIntFunction<? super T> f) {
        int[] out = new int[items.size()];
        for (int i = 0; i < out.length; i++) out[i] = f.applyAsInt(items.get(i));
        return new IntStream(out);
    }

    public Stream<T> skip(long n) {
        return new Stream<>(items.subList((int) Math.min(n, items.size()), items.size()));
    }

    public Stream<T> limit(long n) {
        return new Stream<>(items.subList(0, (int) Math.min(n, items.size())));
    }

    public Stream<T> sorted(Comparator<? super T> c) {
        List<T> out = new ArrayList<>(items);
        Collections.sort(out, c);
        return new Stream<>(out);
    }

    public boolean anyMatch(Predicate<? super T> p) {
        for (T t : items) if (p.test(t)) return true;
        return false;
    }

    public boolean allMatch(Predicate<? super T> p) {
        for (T t : items) if (!p.test(t)) return false;
        return true;
    }

    public boolean noneMatch(Predicate<? super T> p) {
        return !anyMatch(p);
    }

    public Optional<T> findFirst() {
        return items.isEmpty() ? Optional.empty() : Optional.of(items.get(0));
    }

    public void forEach(Consumer<? super T> c) {
        for (T t : items) c.accept(t);
    }

    public long count() {
        return items.size();
    }

    public List<T> toList() {
        return Collections.unmodifiableList(new ArrayList<>(items));
    }

    @Override
    public void close() {
    }
}
