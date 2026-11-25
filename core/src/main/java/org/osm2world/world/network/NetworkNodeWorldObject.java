package org.osm2world.world.network;

import static java.util.stream.Collectors.toSet;
import static org.osm2world.world.surfaces.SurfaceClaim.GROUND_SURFACE_TYPE;

import java.util.*;
import java.util.function.Predicate;

import javax.annotation.Nullable;

import org.osm2world.map_data.data.MapNode;
import org.osm2world.math.VectorXYZ;
import org.osm2world.math.VectorXZ;
import org.osm2world.math.shapes.PolygonShapeXZ;
import org.osm2world.math.shapes.TriangleXYZ;
import org.osm2world.world.connectors.Connector;
import org.osm2world.world.connectors.ConnectorGroup;
import org.osm2world.world.connectors.GroundState;
import org.osm2world.world.data.OutlineNodeWorldObject;
import org.osm2world.world.data.WorldObject;
import org.osm2world.world.surfaces.SurfaceClaim;

/**
 * parent type for junctions and connectors between {@link NetworkWaySegmentWorldObject}s, see there for more info
 * @param <S>  the type of {@link NetworkWaySegmentWorldObject} connected by this network node
 */
public abstract class NetworkNodeWorldObject<S extends NetworkWaySegmentWorldObject> extends OutlineNodeWorldObject {

	private final Class<S> segmentType;

	protected NetworkNodeWorldObject(MapNode node, Class<S> segmentType) {
		super(node);
		this.segmentType = segmentType;
	}

	/** version of {@link #getConnectedNetworkSegments(Predicate)} without a filter */
	public List<S> getConnectedNetworkSegments() {
		return NetworkUtil.getConnectedNetworkSegments(node, segmentType, null);
	}

	/** @see NetworkUtil#getConnectedNetworkSegments(MapNode, Class, Predicate) */
	public List<S> getConnectedNetworkSegments(Predicate<? super S> filter) {
		return NetworkUtil.getConnectedNetworkSegments(node, segmentType, filter);
	}

	@Override
	public GroundState getGroundState() {

		Set<GroundState> connectedStates = getConnectedNetworkSegments()
			.stream()
			.map(WorldObject::getGroundState)
			.collect(toSet());

		if (connectedStates.size() == 1) {
			return connectedStates.iterator().next();
		} else {
			// transition between different states, must be ground level
			return GroundState.ON;
		}

	}

	/** cached result of {@link #getSurfaceClaims()} */
	private @Nullable List<SurfaceClaim> surfaceClaims = null;

	@Override
	public List<SurfaceClaim> getSurfaceClaims() {
		if (surfaceClaims == null) {
			boolean hasConnectors = supportsSurfaceTriangulation();
			surfaceClaims = SurfaceClaim.createDefaultClaims(this, getCompatibleSurfaceTypes(), hasConnectors,
					hasConnectors ? List.of(node) : List.of());
		}
		return surfaceClaims;
	}

	/**
	 * returns the surface types for this node's claims: its own default types and those of the connected segments,
	 * with the ground last. This places e.g. the parts of a connector at the end of a bridge on the bridge's deck.
	 */
	private List<String> getCompatibleSurfaceTypes() {

		List<String> result = new ArrayList<>(SurfaceClaim.defaultSurfaceTypes(this));

		for (S segment : getConnectedNetworkSegments()) {
			for (String type : SurfaceClaim.defaultSurfaceTypes(segment)) {
				if (!result.contains(type)) {
					result.add(type);
				}
			}
		}

		// the ground is the fallback for all other surfaces
		if (result.remove(GROUND_SURFACE_TYPE)) {
			result.add(GROUND_SURFACE_TYPE);
		}

		return result;

	}

	@Override
	public ConnectorGroup getConnectors() {
		if (usesSurfaceTriangulation()) {
			// the claims' connectors replace the outline connectors
			return ConnectorGroup.EMPTY;
		} else {
			return super.getConnectors();
		}
	}

	@Override
	protected VectorXYZ getPosXYZ(VectorXZ pos) {
		if (usesSurfaceTriangulation()) {
			return SurfaceClaim.getPosXYZ(getSurfaceClaims(), pos);
		} else {
			return super.getPosXYZ(pos);
		}
	}

	/**
	 * whether this object is rendered based on the triangulations of its {@link #getSurfaceClaims()}.
	 * This is the case if the object {@link #supportsSurfaceTriangulation()}
	 * and all its claims have been placed on the ground or another surface.
	 * <p>
	 * The claims' connectors then replace the outline connectors,
	 * and all elevations (e.g. of {@link #getOutlinePolygon()}) come from the claims.
	 * They connect to the neighbors on the same surface (see {@link SurfaceClaim.Placement#getConnectorReference()}),
	 * and to other objects at this object's node.
	 */
	protected final boolean usesSurfaceTriangulation() {
		List<SurfaceClaim> claims = getSurfaceClaims();
		return !claims.isEmpty() && claims.stream().allMatch(c -> c.hasConnectors() && c.isPlaced());
	}

	/**
	 * whether this type of object is rendered based on the triangulations of its claims where possible,
	 * see {@link #usesSurfaceTriangulation()}. If this is true, the object's claims have connectors.
	 * False by default.
	 */
	protected boolean supportsSurfaceTriangulation() {
		return false;
	}

	/**
	 * returns the 3D triangles of all claims' triangulations, with elevations from the connectors at their vertices.
	 * Only meaningful if this object {@link #usesSurfaceTriangulation()}, after elevations have been calculated.
	 */
	protected List<TriangleXYZ> getSurfaceTriangles() {
		return getSurfaceClaims().stream().flatMap(c -> c.getTriangulationXYZ().stream()).toList();
	}

	@Override
	public Collection<PolygonShapeXZ> getRawFootprint() {
		if (getOutlinePolygonXZ() == null) {
			return List.of();
		} else {
			return List.of(getOutlinePolygonXZ());
		}
	}

	@Override
	protected List<String> getAttachmentTypes() {

		List<String> types = new ArrayList<>(super.getAttachmentTypes());

		for (S segment : getConnectedNetworkSegments()) {

			Set<String> segmentTypes = null;

			for (Connector connector : segment.getConnectors()) {
				List<String> segmentConnectorTypes = connector.attachmentProperties == null ? List.of()
						: connector.attachmentProperties.compatibleSurfaceTypes();
				if (connector.originalPos.distanceToXZ(node.getPos()) < 0.5) {
					types.addAll(segmentConnectorTypes);
				}
				if (segmentTypes == null) {
					segmentTypes = new HashSet<>(segmentConnectorTypes);
				} else {
					segmentTypes.retainAll(segmentConnectorTypes);
				}
			}

			if (segmentTypes != null) {
				types.addAll(segmentTypes);
			}

		}

		return types;

	}
}
