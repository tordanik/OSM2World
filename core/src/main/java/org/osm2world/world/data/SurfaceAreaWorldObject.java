package org.osm2world.world.data;

import java.util.List;

import javax.annotation.Nullable;

import org.osm2world.map_data.data.MapArea;
import org.osm2world.math.VectorXYZ;
import org.osm2world.math.VectorXZ;
import org.osm2world.math.shapes.*;
import org.osm2world.world.connectors.GroundState;
import org.osm2world.world.surfaces.SurfaceClaim;

/**
 * An {@link AreaWorldObject} which creates {@link SurfaceClaim}s (usually for its outline polygon)
 * and is rendered based on the claims' triangulations.
 */
public abstract class SurfaceAreaWorldObject extends AbstractAreaWorldObject {

	protected SurfaceAreaWorldObject(MapArea area) {
		super(area);
	}

	/**
	 * returns {@link GroundState#ATTACHED} if the area is on a surface other than the ground.
	 * This is known once the claims have been placed.
	 */
	@Override
	public GroundState getGroundState() {
		if (surfaceClaims != null && !surfaceClaims.isEmpty()
				&& surfaceClaims.stream().allMatch(SurfaceClaim::isAssigned)) {
			// don't call getSurfaceClaims() here, it might depend on the ground state
			List<SurfaceClaim.Placement> placements = surfaceClaims.stream()
					.flatMap(c -> c.getPlacements().stream()).toList();
			return !placements.isEmpty() && placements.stream().noneMatch(SurfaceClaim.Placement::isOnGround)
					? GroundState.ATTACHED : GroundState.ON;
		} else {
			return super.getGroundState();
		}
	}

	public PolygonWithHolesXYZ getOutlinePolygon() {
		PolygonWithHolesXZ polygon = getOutlinePolygonXZ();
		return new PolygonWithHolesXYZ(getPosXYZ(polygon.getOuter()),
				polygon.getHoles().stream().map(this::getPosXYZ).toList());
	}

	private PolygonXYZ getPosXYZ(SimplePolygonXZ polygon) {
		return new PolygonXYZ(polygon.vertices().stream().map(this::getPosXYZ).toList());
	}

	/**
	 * returns the position with its elevation, which is taken from the claims' triangulations.
	 * Only available after elevation calculation.
	 */
	protected VectorXYZ getPosXYZ(VectorXZ pos) {
		List<SurfaceClaim> claims = getSurfaceClaims();
		if (claims.stream().allMatch(c -> c.getFootprint().isEmpty())) {
			return pos.xyz(0); // nothing is left of this area, e.g. if it fits on no surface
		} else {
			return SurfaceClaim.getPosXYZ(claims, pos);
		}
	}

	/**
	 * decompose this area into counterclockwise triangles.
	 * This is based on the claims' triangulations.
	 */
	@Override
	protected List<TriangleXZ> getTriangulationXZ() {
		return getSurfaceClaims().stream().flatMap(c -> c.getTriangulation().stream()).toList();
	}

	/**
	 * decompose this area into counterclockwise 3d triangles.
	 * Only available after elevation calculation.
	 */
	protected List<TriangleXYZ> getTriangulation() {
		return getSurfaceClaims().stream().flatMap(c -> c.getTriangulationXYZ().stream()).toList();
	}

	/** cached result of {@link #getSurfaceClaims()} */
	private @Nullable List<SurfaceClaim> surfaceClaims = null;

	@Override
	public final List<SurfaceClaim> getSurfaceClaims() {
		if (surfaceClaims == null) {
			List<SurfaceClaim> claims = createSurfaceClaims();
			if (!claims.stream().allMatch(SurfaceClaim::hasConnectors)) {
				throw new IllegalStateException("all claims of " + this + " must have connectors");
			}
			surfaceClaims = claims;
		}
		return surfaceClaims;
	}

	/**
	 * creates the claims for {@link #getSurfaceClaims()}. All claims must have connectors.
	 * Subclasses which claim their outline can use {@link #createOutlineClaims(int)}.
	 */
	protected abstract List<SurfaceClaim> createSurfaceClaims();

	/**
	 * creates the claims for an area which claims its entire {@link #getOutlinePolygonXZ()}
	 *
	 * @param priority  the {@link SurfaceClaim#getPriority()}
	 */
	protected final List<SurfaceClaim> createOutlineClaims(int priority) {
		return SurfaceClaim.createClaimIfPossible(this, getOutlinePolygonXZ(), priority,
				SurfaceClaim.defaultSurfaceTypes(this), true, List.of());
	}

}
