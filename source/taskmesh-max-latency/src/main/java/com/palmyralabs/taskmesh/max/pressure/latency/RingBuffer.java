package com.palmyralabs.taskmesh.max.pressure.latency;

import java.util.ArrayList;
import java.util.List;

final class RingBuffer<T> {

    private final Object[] items;
    private final int positionMask;
    private long added;

    RingBuffer(int capacity) {
        if (capacity < 2 || Integer.bitCount(capacity) != 1) {
            throw new IllegalArgumentException("a ring buffer's capacity must be a power of two, got " + capacity);
        }
        this.items = new Object[capacity];
        this.positionMask = capacity - 1;
    }

    void add(T item) {
        items[position(added)] = item;
        added++;
    }

    int nextNumber() {
        return position(added) + 1;
    }

    int capacity() {
        return items.length;
    }

    int size() {
        return (int) Math.min(added, items.length);
    }

    boolean isEmpty() {
        return added == 0;
    }

    long added() {
        return added;
    }

    T newest() {
        return isEmpty() ? null : get(size() - 1);
    }

    @SuppressWarnings("unchecked")
    T get(int fromOldest) {
        if (fromOldest < 0 || fromOldest >= size()) {
            throw new IndexOutOfBoundsException(fromOldest + " of " + size());
        }
        return (T) items[position(added - size() + fromOldest)];
    }

    List<T> newest(int count) {
        int kept = Math.min(Math.max(0, count), size());
        List<T> out = new ArrayList<>(kept);
        for (int i = size() - kept; i < size(); i++) {
            out.add(get(i));
        }
        return out;
    }

    List<T> all() {
        return newest(size());
    }

    private int position(long count) {
        return (int) (count & positionMask);
    }
}
