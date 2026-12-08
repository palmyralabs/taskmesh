package com.palmyralabs.taskmesh.max.pressure;

import java.util.Arrays;

final class SlowestReadings {

    private final int[] heap;
    private int count;

    SlowestReadings(int kept) {
        this.heap = new int[kept];
    }

    void add(int latency) {
        if (count < heap.length) {
            siftUp(count++, latency);
        } else if (latency > heap[0]) {
            siftDown(latency);
        }
    }

    int[] sorted() {
        int[] sorted = Arrays.copyOf(heap, count);
        Arrays.sort(sorted);
        return sorted;
    }

    private void siftUp(int i, int latency) {
        while (i > 0 && heap[(i - 1) / 2] > latency) {
            heap[i] = heap[(i - 1) / 2];
            i = (i - 1) / 2;
        }
        heap[i] = latency;
    }

    private void siftDown(int latency) {
        int i = 0;
        while (true) {
            int child = 2 * i + 1;
            if (child >= count) {
                break;
            }
            if (child + 1 < count && heap[child + 1] < heap[child]) {
                child++;
            }
            if (heap[child] >= latency) {
                break;
            }
            heap[i] = heap[child];
            i = child;
        }
        heap[i] = latency;
    }
}
