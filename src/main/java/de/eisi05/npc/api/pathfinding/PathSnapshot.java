package de.eisi05.npc.api.pathfinding;

import de.eisi05.npc.api.pathfinding.algorithm.AbstractPathfinder;
import de.eisi05.npc.api.pathfinding.algorithm.GridSearch;
import de.eisi05.npc.api.pathfinding.movement.MoveType;
import de.eisi05.npc.api.pathfinding.movement.NavCapabilities;
import de.eisi05.npc.api.pathfinding.util.PathfindingUtils;
import org.bukkit.Location;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * A paused multi-waypoint pathfinding request. Created automatically when {@link PathfindingUtils} fails with {@link PathingResult#ITERATIONS_EXCEEDED} and
 * exposed through {@link PathfindingUtils.PathfindingException#getSnapshot()}; pass it to {@link PathfindingUtils#continuePath(PathSnapshot, int, BiConsumer)}
 * or {@link PathfindingUtils#continuePathAsync(PathSnapshot, int, BiConsumer)} to resume the search later and obtain the finished {@link Path}.
 * <p>
 * The snapshot stores everything the request needs: the paused segment search ({@link #searchSnapshot ()}), the pathfinder factory and parameters used, the
 * waypoints, the index of the segment that was being calculated, the path points accumulated so far and the iteration count. If the continuation exceeds the
 * iteration limit again, the new exception carries an updated snapshot, so continuations can be chained.
 */
public record PathSnapshot(GridSearch.Snapshot searchSnapshot, AbstractPathfinder.PathfinderFactory<?> factory, List<Location> waypoints, int maxIterations,
                           boolean allowDiagonalMovement, double entityHeight, double entityWidth, @Nullable NavCapabilities capabilities, int segmentIndex,
                           List<Location> points, List<MoveType> moves, int completedIterations)
{
    /**
     * Creates a snapshot of a paused pathfinding request. Normally obtained from {@link PathfindingUtils.PathfindingException#getSnapshot()} rather than
     * constructed directly.
     *
     * @param searchSnapshot        the paused segment search
     * @param factory               the pathfinder factory used for the request
     * @param waypoints             the waypoints of the request
     * @param maxIterations         the per-segment iteration limit
     * @param allowDiagonalMovement whether diagonal movement is allowed
     * @param entityHeight          the entity height
     * @param entityWidth           the entity width
     * @param capabilities          the navigation capabilities, or null
     * @param segmentIndex          the index of the waypoint segment that was being calculated when the limit was hit
     * @param points                the path points accumulated by the completed segments
     * @param moves                 the move types of the accumulated points
     * @param completedIterations   the iterations used by the completed segments
     */
    public PathSnapshot(@NotNull GridSearch.Snapshot searchSnapshot, @NotNull AbstractPathfinder.PathfinderFactory<?> factory,
                        @NotNull List<Location> waypoints, int maxIterations, boolean allowDiagonalMovement,
                        double entityHeight, double entityWidth, @Nullable NavCapabilities capabilities,
                        int segmentIndex, @NotNull List<Location> points, @NotNull List<MoveType> moves, int completedIterations)
    {
        this.searchSnapshot = searchSnapshot;
        this.factory = factory;
        this.waypoints = new ArrayList<>(waypoints);
        this.maxIterations = maxIterations;
        this.allowDiagonalMovement = allowDiagonalMovement;
        this.entityHeight = entityHeight;
        this.entityWidth = entityWidth;
        this.capabilities = capabilities;
        this.segmentIndex = segmentIndex;
        this.points = new ArrayList<>(points);
        this.moves = new ArrayList<>(moves);
        this.completedIterations = completedIterations;
    }

    /**
     * @return the paused segment search, to be resumed through {@link AbstractPathfinder#continueSearch(GridSearch.Snapshot, int, BiConsumer)}
     */
    @Override
    public @NotNull GridSearch.Snapshot searchSnapshot()
    {
        return searchSnapshot;
    }

    /**
     * @return the pathfinder factory used for the request
     */
    @Override
    public @NotNull AbstractPathfinder.PathfinderFactory<?> factory()
    {
        return factory;
    }

    /**
     * @return the waypoints of the request
     */
    @Override
    public @NotNull List<Location> waypoints()
    {
        return waypoints;
    }

    /**
     * @return the per-segment iteration limit of the request
     */
    @Override
    public int maxIterations()
    {
        return maxIterations;
    }

    /**
     * @return whether diagonal movement is allowed
     */
    @Override
    public boolean allowDiagonalMovement()
    {
        return allowDiagonalMovement;
    }

    /**
     * @return the entity height
     */
    @Override
    public double entityHeight()
    {
        return entityHeight;
    }

    /**
     * @return the entity width
     */
    @Override
    public double entityWidth()
    {
        return entityWidth;
    }

    /**
     * @return the navigation capabilities, or null
     */
    @Override
    public @Nullable NavCapabilities capabilities()
    {
        return capabilities;
    }

    /**
     * @return the index of the waypoint segment that was being calculated when the iteration limit was hit
     */
    @Override
    public int segmentIndex()
    {
        return segmentIndex;
    }

    /**
     * @return the path points accumulated by the completed segments
     */
    @Override
    public @NotNull List<Location> points()
    {
        return points;
    }

    /**
     * @return the move types of the accumulated points
     */
    @Override
    public @NotNull List<MoveType> moves()
    {
        return moves;
    }

    /**
     * @return the iterations used by the completed segments
     */
    @Override
    public int completedIterations()
    {
        return completedIterations;
    }
}
