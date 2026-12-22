package java.util.concurrent;

import java.util.ArrayDeque;

/** A plain queue behind a lock: the game passes a few items per frame. */
public class ConcurrentLinkedQueue<E> {
    private final ArrayDeque<E> items = new ArrayDeque<>();

    public synchronized boolean add(E e) {
        return items.add(e);
    }

    public synchronized E poll() {
        return items.poll();
    }

    public synchronized void clear() {
        items.clear();
    }

    public synchronized int size() {
        return items.size();
    }
}
