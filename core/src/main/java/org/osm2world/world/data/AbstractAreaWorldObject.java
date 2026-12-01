package org.osm2world.world.data;

import static org.osm2world.world.connectors.Connector.AttachmentProperties;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.osm2world.map_data.data.MapArea;
import org.osm2world.math.BoundedObject;
import org.osm2world.math.VectorXYZ;
import org.osm2world.math.VectorXZ;
import org.osm2world.math.algorithms.TriangleSurfaceUtil;
import org.osm2world.math.algorithms.TriangulationUtil;
import org.osm2world.math.shapes.*;
import org.osm2world.world.connectors.AttachmentUtil;
import org.osm2world.world.connectors.Connector;
import org.osm2world.world.connectors.ConnectorGroup;
import org.osm2world.world.connectors.GroundState;
import org.osm2world.world.surfaces.SurfaceClaim;


/**
 * implementation of {@link AreaWorldObject} that offers some basic features:
 * <ul><li> providing the object outline based on the {@link MapArea}
 * </li><li> providing bounding geometry for intersection tests
 * </li><li> calculating a triangulation of the surface for rendering
 * </ul>
 */
public abstract class AbstractAreaWorldObject implements AreaWorldObject, BoundedObject {

	protected final MapArea area;

	private PolygonWithHolesXZ outlinePolygonXZ;

	/** the connectors of areas without claims, null if they haven't been created yet */
	private ConnectorGroup connectors;

	protected AbstractAreaWorldObject(MapArea area) {
		this.area = area;
	}

	/**
	 * returns {@link GroundState#ATTACHED} if the area is on a surface other than the ground.
	 * For areas with claims, this is known once the claims have been placed,
	 * for other areas once their connectors have been attached.
	 */
	@Override
	public GroundState getGroundState() {
		if (surfaceClaims != null && !surfaceClaims.isEmpty()
				&& surfaceClaims.stream().allMatch(c -> c.hasConnectors() && c.isAssigned())) {
			// don't call getSurfaceClaims() here, it might depend on the ground state
			List<SurfaceClaim.Placement> placements = surfaceClaims.stream()
					.flatMap(c -> c.getPlacements().stream()).toList();
			return !placements.isEmpty() && placements.stream().noneMatch(SurfaceClaim.Placement::isOnGround)
					? GroundState.ATTACHED : GroundState.ON;
		} else if (connectors != null && connectors.stream().findAny().isPresent()
				&& connectors.stream().allMatch(Connector::isAttached)) {
			return GroundState.ATTACHED;
		} else {
			return GroundState.ON;
		}
	}

	/**
	 * returns connectors for areas without {@link #getSurfaceClaims()}.
	 * Areas with claims use their claims' connectors instead (see {@link SurfaceClaim#getAllConnectors(WorldObject)}),
	 * so they don't have any connectors of their own by default.
	 */
	@Override
	public ConnectorGroup getConnectors() {

		if (!getSurfaceClaims().isEmpty()) {

			return ConnectorGroup.EMPTY;

		} else if (connectors == null) {

			connectors = new ConnectorGroup();

			List<String> attachmentTypes = AttachmentUtil.getCompatibleSurfaceTypes(area);
			AttachmentProperties ap = attachmentTypes.isEmpty() ? null
					: new AttachmentProperties(attachmentTypes, 0, false);

			GroundState groundState = AttachmentUtil.getCompatibleSurfaceTypes(area).isEmpty()
					? GroundState.ON : GroundState.ATTACHED;

			connectors.addConnectorsForTriangulation(getTriangulationXZ(), null, groundState, ap, this);

		}

		return connectors;

	}

	@Override
	public @Nonnull PolygonWithHolesXZ getOutlinePolygonXZ() {
		// cache the otherwise unchanged result
		if (outlinePolygonXZ == null) {
			this.outlinePolygonXZ = (PolygonWithHolesXZ) AreaWorldObject.super.getOutlinePolygonXZ();
		}
		return outlinePolygonXZ;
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
	 * returns the position with its elevation, which is taken from the claims' triangulations
	 * or, for areas without claims, from the connector at the position.
	 * Only available after elevation calculation.
	 */
	protected VectorXYZ getPosXYZ(VectorXZ pos) {
		List<SurfaceClaim> claims = getSurfaceClaims();
		if (claims.isEmpty()) {
			return getConnectors().getPosXYZ(pos);
		} else if (claims.stream().allMatch(c -> c.getFootprint().isEmpty())) {
			return pos.xyz(0); // nothing is left of this area, e.g. if it fits on no surface
		} else {
			return SurfaceClaim.getPosXYZ(claims, pos);
		}
	}

	@Override
	public AxisAlignedRectangleXZ boundingBox() {
		return area.getOuterPolygon().boundingBox();
	}

	@Override
	public final MapArea getPrimaryMapElement() {
		return area;
	}

	/**
	 * decompose this area into counterclockwise triangles.
	 * For areas with {@link #getSurfaceClaims()}, this is based on the claims' triangulations.
	 */
	protected List<TriangleXZ> getTriangulationXZ() {
		List<SurfaceClaim> claims = getSurfaceClaims();
		if (claims.isEmpty()) {
			return TriangulationUtil.triangulate(getOutlinePolygonXZ());
		} else {
			return claims.stream().flatMap(c -> c.getTriangulation().stream()).toList();
		}
	}

	/**
	 * decompose this area into counterclockwise 3d triangles.
	 * Only available after elevation calculation.
	 */
	protected List<TriangleXYZ> getTriangulation() {
		List<SurfaceClaim> claims = getSurfaceClaims();
		if (!claims.isEmpty()) {
			return claims.stream().flatMap(c -> c.getTriangulationXYZ().stream()).toList();
		} else {
			return TriangulationUtil.triangulationXZtoXYZ(getTriangulationXZ(), getConnectors()::getPosXYZ);
		}
	}

	/**
	 * returns elevation at any point within the triangulation of this area.
	 * For points outside the triangulation, the elevation at its closest point is used.
	 */
	public double getEleAt(VectorXZ pos) {

		if (!getSurfaceClaims().isEmpty()) {
			return getPosXYZ(pos).y;
		}

		if (getConnectors().stream().allMatch(it -> it.getPosXYZ().y == 0.0)) {
			// fast case for disabled elevation
			return 0.0;
		}

		return TriangleSurfaceUtil.heightAt(getTriangulation(), pos);

	}

	/** cached result of {@link #getSurfaceClaims()} */
	private @Nullable List<SurfaceClaim> surfaceClaims = null;

	@Override
	public final List<SurfaceClaim> getSurfaceClaims() {
		if (surfaceClaims == null) {
			surfaceClaims = createSurfaceClaims();
		}
		return surfaceClaims;
	}

	/**
	 * creates the claims for {@link #getSurfaceClaims()}. Doesn't create any claims by default.
	 * Subclasses which claim their outline can use {@link #createOutlineClaims(int)}.
	 */
	protected List<SurfaceClaim> createSurfaceClaims() {
		return List.of();
	}

	/**
	 * creates the claims for an area which claims its entire {@link #getOutlinePolygonXZ()}
	 *
	 * @param priority  the {@link SurfaceClaim#getPriority()}
	 */
	protected final List<SurfaceClaim> createOutlineClaims(int priority) {
		return SurfaceClaim.createClaimIfPossible(this, getOutlinePolygonXZ(), priority,
				SurfaceClaim.defaultSurfaceTypes(this), supportsSurfaceTriangulation(), List.of());
	}

	/**
	 * whether this area is rendered based on the triangulations of its claims, which then have connectors.
	 * True by default. Subclasses which don't use the claims' triangulations or elevations
	 * (e.g. because they create their own connectors instead) can return false.
	 */
	protected boolean supportsSurfaceTriangulation() {
		return true;
	}

	@Override
	public String toString() {
		return this.getClass().getSimpleName() + "(" + area + ")";
	}

}
