package de.eisi05.npc.api.pathfinding.algorithm.internal;

import de.eisi05.npc.api.pathfinding.movement.MoveType;

/**
 * A single node of the {@link de.eisi05.npc.api.pathfinding.algorithm.GridSearch} A* search: a position on the search grid plus the pathfinding bookkeeping
 * (costs, parent chain, heap index).
 * <p>
 * Internal API - not part of the public pathfinding API, may change at any time.
 */
public final class Node
{
    public final int ix;
    public final int iz;
    public int iy;
    public double dirY;
    public final double x;
    public final double y;
    public final double z;
    public float g = Float.MAX_VALUE;
    public float h;
    public float f;
    public float local;
    public double dirX;
    public double dirZ;
    public double takeX = Double.NaN;
    public double takeZ = Double.NaN;
    public MoveType type = MoveType.WALK;
    public boolean water;
    public boolean deep;
    public boolean climb;
    public boolean closed;
    public int heapIndex = -1;
    public Node parent;

    public Node(int ix, int iz, double x, double y, double z)
    {
        this.ix = ix;
        this.iz = iz;
        this.x = x;
        this.y = y;
        this.z = z;
    }
}
