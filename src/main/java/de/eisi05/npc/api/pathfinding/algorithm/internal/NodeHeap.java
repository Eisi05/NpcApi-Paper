package de.eisi05.npc.api.pathfinding.algorithm.internal;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/**
 * Binary min-heap on {@code f} (ties broken towards the node closer to the goal) with O(log n) decrease-key.
 * <p>
 * Internal API - not part of the public pathfinding API, may change at any time.
 */
public final class NodeHeap
{
    public Node[] items = new Node[256];
    public int size;

    public void push(@NotNull Node n)
    {
        if(size == items.length)
            items = Arrays.copyOf(items, size * 2);
        items[size] = n;
        n.heapIndex = size;
        siftUp(size++);
    }

    public void pushOrUpdate(@NotNull Node n)
    {
        if(n.heapIndex < 0)
            push(n);
        else
            siftUp(n.heapIndex);
    }

    public @Nullable Node pop()
    {
        if(size == 0)
            return null;

        Node top = items[0];
        Node last = items[--size];
        items[size] = null;
        top.heapIndex = -1;

        if(size > 0)
        {
            items[0] = last;
            last.heapIndex = 0;
            siftDown(0);
        }
        return top;
    }

    private boolean less(@NotNull Node a, @NotNull Node b)
    {
        return a.f < b.f || (a.f == b.f && a.h < b.h);
    }

    private void siftUp(int i)
    {
        Node n = items[i];
        while(i > 0)
        {
            int parent = (i - 1) >>> 1;
            Node p = items[parent];
            if(!less(n, p))
                break;
            items[i] = p;
            p.heapIndex = i;
            i = parent;
        }
        items[i] = n;
        n.heapIndex = i;
    }

    private void siftDown(int i)
    {
        Node n = items[i];
        int half = size >>> 1;
        while(i < half)
        {
            int child = 2 * i + 1;
            Node c = items[child];
            int right = child + 1;
            if(right < size && less(items[right], c))
                c = items[child = right];
            if(!less(c, n))
                break;
            items[i] = c;
            c.heapIndex = i;
            i = child;
        }
        items[i] = n;
        n.heapIndex = i;
    }
}
