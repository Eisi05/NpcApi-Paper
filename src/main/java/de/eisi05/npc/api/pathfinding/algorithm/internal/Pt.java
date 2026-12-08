package de.eisi05.npc.api.pathfinding.algorithm.internal;

import de.eisi05.npc.api.pathfinding.movement.MoveType;

/**
 * A path point under construction: position, how it is reached, and (for gap jumps) the take-off position.
 * <p>
 * Internal API - not part of the public pathfinding API, may change at any time.
 */
public final class Pt
{
    public double x;
    public double y;
    public double z;
    public final MoveType type;
    public final double takeX;
    public final double takeZ;

    public Pt(double x, double y, double z, MoveType type, double takeX, double takeZ)
    {
        this.x = x;
        this.y = y;
        this.z = z;
        this.type = type;
        this.takeX = takeX;
        this.takeZ = takeZ;
    }
}
