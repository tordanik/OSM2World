package org.osm2world.world.surfaces;

import java.util.*;

import javax.annotation.Nullable;

import org.osm2world.map_data.data.MapElement;
import org.osm2world.math.BoundedObject;
import org.osm2world.math.VectorXYZ;
import org.osm2world.math.VectorXZ;
import org.osm2world.math.algorithms.TriangleSurfaceUtil;
import org.osm2world.math.algorithms.TriangulationUtil;
import org.osm2world.math.shapes.AxisAlignedRectangleXZ;
import org.osm2world.math.shapes.PolygonShapeXZ;
import org.osm2world.math.shapes.TriangleXYZ;
import org.osm2world.math.shapes.TriangleXZ;
import org.osm2world.world.connectors.AttachmentSurface;
import org.osm2world.world.connectors.AttachmentUtil;
import org.osm2world.world.connectors.Connector;
import org.osm2world.world.connectors.Connector.AttachmentProperties;
import org.osm2world.world.connectors.GroundState;
import org.osm2world.world.data.WorldObject;
import org.osm2world.world.modules.BridgeModule;
import org.osm2world.world.modules.TunnelModule;

/**
 * a claim by a {@link WorldObject} to part of a surface, such as the terrain, a roof or a bridge deck.
 * <p>
 * Where the raw footprints of several claims on the same surface overlap,
 * the claim with the highest priority keeps the contested area.
 * Similar to {@link org.osm2world.world.connectors.Connector}s, claims are created by their owner
 * and then updated during the conversion.
 * <p>
 * The result will be made available as {@link Placement}s on one or more surfaces.
 */
public class SurfaceClaim implements BoundedObject {

	/** surface type for the terrain */
	public static final String GROUND_SURFACE_TYPE = "ground";

	/** the {@link Placement#getConnectorReference()} for placements on the ground */
	private static final Object GROUND_CONNECTOR_REFERENCE = new Object() {
		@Override
		public String toString() {
			return "ground";
		}
	};

	private final WorldObject owner;
	private final PolygonShapeXZ rawFootprint;
	private final int priority;
	private final List<String> compatibleSurfaceTypes;
	private final boolean hasConnectors;
	private final List<Object> references;

	/** the result of {@link #assign(List)}, null if it hasn't been called yet */
	private @Nullable List<Placement> placements = null;

	/**
	 * @param owner                   the object which makes this claim
	 * @param rawFootprint            the area claimed in the XZ plane, before resolving overlaps with other claims
	 * @param priority                priority relative to other claims on the same surface,
	 *                                see {@link #getPriority()} for typical values
	 * @param compatibleSurfaceTypes  the types of surfaces this claim can be placed on, in order of preference.
	 *                                Uses the same type names as
	 *                                {@link AttachmentUtil#getCompatibleSurfaceTypes(MapElement)},
	 *                                plus {@link #GROUND_SURFACE_TYPE} for the terrain.
	 * @param hasConnectors           see {@link #hasConnectors()}
	 * @param references              additional {@link Connector#references} for the connectors at the vertices
	 *                                of the claim's triangulation, see {@link #getReferences()}.
	 *                                Must be empty if the claim has no connectors.
	 */
	public SurfaceClaim(WorldObject owner, PolygonShapeXZ rawFootprint, int priority,
			List<String> compatibleSurfaceTypes, boolean hasConnectors, Collection<?> references) {
		if (compatibleSurfaceTypes.isEmpty()) {
			throw new IllegalArgumentException("a surface claim needs at least one compatible surface type");
		} else if (!hasConnectors && !references.isEmpty()) {
			throw new IllegalArgumentException("references are only used for claims with connectors");
		}
		this.owner = owner;
		this.rawFootprint = rawFootprint;
		this.priority = priority;
		this.compatibleSurfaceTypes = List.copyOf(compatibleSurfaceTypes);
		this.hasConnectors = hasConnectors;
		this.references = List.copyOf(references);
	}

	/**
	 * variant of {@link #SurfaceClaim(WorldObject, PolygonShapeXZ, int, List, boolean, Collection)}
	 * for a claim without connectors
	 */
	public SurfaceClaim(WorldObject owner, PolygonShapeXZ rawFootprint, int priority,
			List<String> compatibleSurfaceTypes) {
		this(owner, rawFootprint, priority, compatibleSurfaceTypes, false, List.of());
	}

	public WorldObject getOwner() {
		return owner;
	}

	public PolygonShapeXZ getRawFootprint() {
		return rawFootprint;
	}

	/**
	 * returns the priority relative to other claims when it comes to resolving overlaps on the same surface.
	 * <p>
	 * Typical values:
	 * <ul>
	 * <li>MAX_VALUE: will always be left intact (e.g. linear roads)
	 * <li>50: highway polygons
	 * <li>30: surface areas with a distinct physical representation (e.g. car parking)
	 * <li>20: areas with explicitly mapped surface, landcover and similar features
	 * <li>10: areas with implied surface (e.g. parks)
	 * <li>5: implied surface around other features (e.g. ballast around rails)
	 * <li>MIN_VALUE: default terrain that is used to fill gaps where nothing has been mapped
	 * </ul>
	 */
	public int getPriority() {
		return priority;
	}

	public List<String> getCompatibleSurfaceTypes() {
		return compatibleSurfaceTypes;
	}

	/**
	 * returns whether this claim has a connector at each vertex of its triangulation, see {@link #getConnectors()}.
	 */
	public boolean hasConnectors() {
		return hasConnectors;
	}

	/**
	 * returns the additional references for the connectors which will be created if {@link #hasConnectors()} is true.
	 * Besides these, the connectors always reference the claim's owner and, if the claim has been placed,
	 * the surface ({@link Placement#getConnectorReference()}).
	 */
	public List<Object> getReferences() {
		return references;
	}

	/**
	 * places parts of this claim on surfaces. Only for use during the conversion.
	 *
	 * @param placements  the placements of this claim, at most one for each surface (including the ground).
	 *                    Empty if no compatible surface was found.
	 */
	public void assign(List<Placement> placements) {
		if (this.placements != null) {
			throw new IllegalStateException("this claim has already been assigned");
		}
		for (int i = 0; i < placements.size(); i++) {
			Placement p = placements.get(i);
			if (p.claim != this) {
				throw new IllegalArgumentException("placement belongs to a different claim");
			}
			for (int j = 0; j < i; j++) {
				if (placements.get(j).surface == p.surface) {
					throw new IllegalArgumentException("more than one placement on the same surface");
				}
			}
		}
		this.placements = List.copyOf(placements);
		for (Placement p : this.placements) {
			if (p.surface != null) {
				p.surface.addPlacement(p);
			}
		}
	}

	/**
	 * variant of {@link #assign(List)} which places the entire raw footprint on a single surface
	 *
	 * @param surface  the surface, null for {@link #GROUND_SURFACE_TYPE}
	 */
	public void assign(String surfaceType, @Nullable AttachmentSurface surface) {
		assign(List.of(new Placement(this, surfaceType, surface, List.of(rawFootprint))));
	}

	/** returns whether {@link #assign(List)} has been called */
	public boolean isAssigned() {
		return placements != null;
	}

	/**
	 * returns the placements of this claim on surfaces.
	 * Together, their regions cover the parts of the raw footprint which have been placed on a surface.
	 * Parts which don't fit on any compatible surface are omitted.
	 * Empty if no compatible surface was found.
	 *
	 * @throws IllegalStateException  if the claim has not been assigned yet
	 */
	public List<Placement> getPlacements() {
		if (placements == null) {
			throw new IllegalStateException("surfaces have not been assigned yet for " + this);
		}
		return placements;
	}

	/**
	 * returns whether this claim has been placed on the ground or another surface
	 *
	 * @throws IllegalStateException  if the claim has not been assigned yet
	 */
	public boolean isPlaced() {
		return !getPlacements().isEmpty();
	}

	/**
	 * returns the part of {@link #getRawFootprint()} which this claim keeps
	 * after overlaps with higher-priority claims on the same surfaces have been resolved.
	 * This combines the {@link Placement#getFootprint()}s of all placements.
	 *
	 * @return the footprint polygon(s), can be empty
	 * @throws IllegalStateException  if overlaps have not been resolved yet
	 */
	public List<PolygonShapeXZ> getFootprint() {
		if (placements == null) {
			throw new IllegalStateException("overlaps have not been resolved yet for " + this);
		} else if (placements.size() == 1) {
			return placements.get(0).getFootprint();
		} else {
			return placements.stream().flatMap(p -> p.getFootprint().stream()).toList();
		}
	}

	/**
	 * returns a triangulation of {@link #getFootprint()} into counterclockwise triangles.
	 * This combines the {@link Placement#getTriangulation()}s of all placements.
	 *
	 * @throws IllegalStateException  if overlaps have not been resolved yet
	 */
	public List<TriangleXZ> getTriangulation() {
		if (placements == null) {
			throw new IllegalStateException("overlaps have not been resolved yet for " + this);
		} else if (placements.size() == 1) {
			return placements.get(0).getTriangulation();
		} else {
			return placements.stream().flatMap(p -> p.getTriangulation().stream()).toList();
		}
	}

	/**
	 * returns the connectors at the vertices of {@link #getTriangulation()}.
	 * Where placements on different surfaces meet, there is a separate connector for each surface.
	 *
	 * @return  the connectors, empty if {@link #hasConnectors()} is false
	 * @throws IllegalStateException  if overlaps have not been resolved yet
	 */
	public List<Connector> getConnectors() {
		return getPlacements().stream().flatMap(p -> p.getConnectors().stream()).toList();
	}

	/**
	 * returns the 3D triangles of {@link #getTriangulation()},
	 * with elevations from the connectors at their vertices (see {@link #getConnectors()}).
	 * Only meaningful after elevations have been calculated.
	 *
	 * @throws IllegalStateException  if overlaps have not been resolved yet, or if the claim has no connectors
	 */
	public List<TriangleXYZ> getTriangulationXYZ() {
		return getPlacements().stream().flatMap(p -> p.getTriangulationXYZ().stream()).toList();
	}

	@Override
	public AxisAlignedRectangleXZ boundingBox() {
		return rawFootprint.boundingBox();
	}

	@Override
	public String toString() {
		return "SurfaceClaim{" + owner + ", " + compatibleSurfaceTypes + ", priority " + priority
				+ (placements != null ? ", on " + placements.stream().map(p -> p.surfaceType).toList() : "") + "}";
	}

	/**
	 * returns a position with the elevation of the claims' triangulations at that point,
	 * interpolated on the triangle which contains it.
	 * If no triangle contains the position, the elevation at the closest point of the triangulations is used.
	 * This happens e.g. for positions on the unrounded outline of a claim (see {@link Connector#POSITION_PRECISION}),
	 * or within parts of the raw footprint which other claims have taken over.
	 * Only meaningful after elevations have been calculated.
	 *
	 * @throws IllegalArgumentException  if the claims' triangulations are empty
	 * @throws IllegalStateException     if overlaps have not been resolved yet, or if a claim has no connectors
	 */
	public static VectorXYZ getPosXYZ(Collection<SurfaceClaim> claims, VectorXZ pos) {

		List<TriangleXYZ> triangles = claims.stream().flatMap(c -> c.getTriangulationXYZ().stream()).toList();

		if (triangles.isEmpty()) {
			throw new IllegalArgumentException("the claims' triangulations are empty: " + claims);
		}

		return pos.xyz(TriangleSurfaceUtil.heightAt(triangles, pos));

	}

	/**
	 * returns all {@link Connector}s of an object: its {@link WorldObject#getConnectors()}
	 * and the {@link #getConnectors()} of its {@link WorldObject#getSurfaceClaims()}.
	 * This is what the conversion uses to calculate elevations and attach connectors to surfaces.
	 * Only available once overlaps between claims have been resolved.
	 */
	public static Iterable<Connector> getAllConnectors(WorldObject object) {
		List<SurfaceClaim> claims = object.getSurfaceClaims();
		if (claims.stream().noneMatch(SurfaceClaim::hasConnectors)) {
			return object.getConnectors();
		} else {
			List<Connector> result = new ArrayList<>();
			object.getConnectors().forEach(result::add);
			claims.forEach(c -> result.addAll(c.getConnectors()));
			return result;
		}
	}

	/**
	 * variant of {@link #createClaimIfPossible(WorldObject, PolygonShapeXZ, int, List, boolean, Collection)}
	 * for a claim without connectors which uses the {@link #defaultSurfaceTypes(WorldObject)}
	 */
	public static List<SurfaceClaim> createDefaultClaim(WorldObject object, @Nullable PolygonShapeXZ rawFootprint,
			int priority) {
		return createClaimIfPossible(object, rawFootprint, priority, defaultSurfaceTypes(object), false, List.of());
	}

	/**
	 * creates a claim for a single polygon.
	 * Unlike the constructor, this takes care of objects which don't have a footprint (e.g. because it's broken)
	 * or can't be placed on any surface. No claim is created for them.
	 *
	 * @return  a list containing the claim, empty if no claim was created
	 */
	public static List<SurfaceClaim> createClaimIfPossible(WorldObject object, @Nullable PolygonShapeXZ rawFootprint,
			int priority, List<String> surfaceTypes, boolean hasConnectors, Collection<?> references) {
		if (rawFootprint == null || surfaceTypes.isEmpty()) {
			return List.of();
		} else {
			return List.of(new SurfaceClaim(object, rawFootprint, priority, surfaceTypes, hasConnectors, references));
		}
	}

	/**
	 * returns the compatible surface types for an object.
	 * These are the types from {@link AttachmentUtil#getCompatibleSurfaceTypes(MapElement)},
	 * followed by {@link #GROUND_SURFACE_TYPE} unless the element is on a bridge, a tunnel or a roof
	 * according to {@link WorldObject#getGroundState()} and its tags.
	 */
	public static List<String> defaultSurfaceTypes(WorldObject object) {

		MapElement element = object.getPrimaryMapElement();

		List<String> result = new ArrayList<>();

		if (element == null) {
    		result.add(GROUND_SURFACE_TYPE);
		} else {

			result.addAll(AttachmentUtil.getCompatibleSurfaceTypes(element));

			boolean onRoof = result.stream().anyMatch(type -> type.startsWith("roof"));

			if (!onRoof && !BridgeModule.isBridge(element.getTags()) && !TunnelModule.isTunnel(element.getTags())) {
				result.add(GROUND_SURFACE_TYPE);
			}

		}

		GroundState groundState = object.getGroundState();
		if (groundState == GroundState.ABOVE || groundState == GroundState.BELOW) {
			result.remove(GROUND_SURFACE_TYPE);
		}

		return result;

	}

	/**
	 * returns the references for the connectors of one of this claim's placements
	 *
	 * @param placementReference  the {@link Placement#getConnectorReference()}
	 */
	private List<Object> connectorReferences(Object placementReference) {
		List<Object> result = new ArrayList<>(references.size() + 2);
		result.add(placementReference);
		result.add(owner);
		result.addAll(references);
		return result;
	}

	/** creates a connector for each vertex of the triangulation, in a deterministic order */
	private static Map<VectorXZ, Connector> createConnectors(List<TriangleXZ> triangulation, List<Object> references,
			GroundState groundState, @Nullable AttachmentProperties ap, WorldObject owner) {
		Map<VectorXZ, Connector> result = new LinkedHashMap<>();
		for (TriangleXZ t : triangulation) {
			for (VectorXZ v : t.verticesNoDup()) {
				result.computeIfAbsent(v, pos -> Connector.withReferences(pos, references, groundState, ap, owner));
			}
		}
		return result;
	}

	/**
	 * returns a triangulation of the polygons into counterclockwise triangles, which includes the given points.
	 * No other vertices are added.
	 */
	private static List<TriangleXZ> triangulate(List<PolygonShapeXZ> polygons, List<VectorXZ> points) {
		List<TriangleXZ> result = new ArrayList<>();
		for (PolygonShapeXZ polygon : polygons) {
			AxisAlignedRectangleXZ bbox = polygon.boundingBox();
			List<VectorXZ> pointsInBbox = points.stream().filter(bbox::contains).toList();
			TriangulationUtil.triangulateWithoutAddingVertices(polygon, pointsInBbox)
					.forEach(t -> result.add(t.makeCounterclockwise()));
		}
		return List.copyOf(result);
	}

	/**
	 * the part of a {@link SurfaceClaim} which has been placed on one particular surface.
	 * Created when choosing the surfaces for a claim, and updated when resolving overlaps with other claims.
	 */
	public static final class Placement implements BoundedObject {

		private final SurfaceClaim claim;
		private final String surfaceType;
		private final @Nullable AttachmentSurface surface;
		private final List<PolygonShapeXZ> region;

		private @Nullable List<PolygonShapeXZ> footprint = null;
		private List<VectorXZ> surfacePoints = List.of();
		private @Nullable List<TriangleXZ> triangulation = null;
		private @Nullable Map<VectorXZ, Connector> connectors = null;

		/**
		 * @param claim        the claim this is a placement of
		 * @param surfaceType  the type from {@link SurfaceClaim#getCompatibleSurfaceTypes()}
		 *                     which was used to choose the surface
		 * @param surface      the chosen surface, null for {@link #GROUND_SURFACE_TYPE}
		 * @param region       the parts of the claim's raw footprint which are placed on this surface,
		 *                     before resolving overlaps with other claims.
		 *                     Parts outside the surface are omitted when resolving overlaps.
		 */
		public Placement(SurfaceClaim claim, String surfaceType, @Nullable AttachmentSurface surface,
				List<PolygonShapeXZ> region) {
			if (!claim.compatibleSurfaceTypes.contains(surfaceType)) {
				throw new IllegalArgumentException("incompatible surface type: " + surfaceType);
			} else if ((surface == null) != GROUND_SURFACE_TYPE.equals(surfaceType)) {
				throw new IllegalArgumentException("a surface is required for all types except the ground");
			} else if (region.isEmpty()) {
				throw new IllegalArgumentException("a placement needs a non-empty region");
			}
			this.claim = claim;
			this.surfaceType = surfaceType;
			this.surface = surface;
			this.region = List.copyOf(region);
		}

		public SurfaceClaim getClaim() {
			return claim;
		}

		/** returns the type which was used to choose the surface */
		public String getSurfaceType() {
			return surfaceType;
		}

		/** returns the surface, null for the ground */
		public @Nullable AttachmentSurface getSurface() {
			return surface;
		}

		public boolean isOnGround() {
			return surface == null;
		}

		/** returns the parts of the claim's raw footprint which are placed on this surface */
		public List<PolygonShapeXZ> getRegion() {
			return region;
		}

		/**
		 * sets the result of resolving overlaps with other claims. Only for use during the conversion.
		 *
		 * @param footprint      the part of {@link #getRegion()} which this placement keeps, can be empty
		 * @param surfacePoints  points within the footprint which are defined by the surface,
		 *                       such as a regular grid of points on the terrain. See {@link #getTriangulation()}.
		 */
		public void setFootprint(List<PolygonShapeXZ> footprint, List<VectorXZ> surfacePoints) {
			if (this.footprint != null) {
				throw new IllegalStateException("the footprint has already been set");
			}
			this.footprint = List.copyOf(footprint);
			this.surfacePoints = List.copyOf(surfacePoints);
		}

		/**
		 * returns the part of {@link #getRegion()} which this placement keeps
		 * after overlaps with higher-priority claims on the same surface have been resolved.
		 *
		 * @throws IllegalStateException  if overlaps have not been resolved yet
		 */
		public List<PolygonShapeXZ> getFootprint() {
			if (footprint == null) {
				throw new IllegalStateException("overlaps have not been resolved yet for " + this);
			}
			return footprint;
		}

		/**
		 * returns a triangulation of {@link #getFootprint()} into counterclockwise triangles,
		 * which includes the points defined by the surface.
		 * No other vertices are added. In particular, the footprint's outline isn't changed,
		 * so the triangulations of neighboring placements on the same surface fit together.
		 *
		 * @throws IllegalStateException  if overlaps have not been resolved yet
		 */
		public List<TriangleXZ> getTriangulation() {
			if (triangulation == null) {
				triangulation = triangulate(getFootprint(), surfacePoints);
			}
			return triangulation;
		}

		/**
		 * returns the connectors at the vertices of {@link #getTriangulation()}.
		 * They use {@link #getConnectorReference()}, the claim's owner and {@link SurfaceClaim#getReferences()}
		 * as their references. Empty if the claim doesn't {@link SurfaceClaim#hasConnectors()}.
		 *
		 * @throws IllegalStateException  if overlaps have not been resolved yet
		 */
		public Collection<Connector> getConnectors() {
			if (!claim.hasConnectors) {
				return List.of();
			} else if (connectors == null) {
				AttachmentProperties ap = isOnGround() ? null : AttachmentProperties.forSurface(surfaceType, surface);
				GroundState groundState = isOnGround() ? GroundState.ON : GroundState.ATTACHED;
				connectors = createConnectors(getTriangulation(), claim.connectorReferences(getConnectorReference()),
						groundState, ap, claim.owner);
			}
			return Collections.unmodifiableCollection(connectors.values());
		}

		/**
		 * returns the 3D triangles of {@link #getTriangulation()},
		 * with elevations from the connectors at their vertices (see {@link #getConnectors()}).
		 * Only meaningful after elevations have been calculated.
		 *
		 * @throws IllegalStateException  if overlaps have not been resolved yet
		 */
		public List<TriangleXYZ> getTriangulationXYZ() {
			requireConnectors();
			return getTriangulation().stream()
					.map(t -> t.xyz(v -> connectors.get(v).getPosXYZ()))
					.toList();
		}

		/** makes sure that {@link #connectors} has been initialized */
		private void requireConnectors() {
			if (!claim.hasConnectors) {
				throw new IllegalStateException("3D triangles are only available for claims with connectors: " + claim);
			}
			getConnectors();
		}

		/**
		 * returns the reference for connectors at the vertices of {@link #getTriangulation()}.
		 * Connectors with the same reference and position connect to each other (see {@link Connector#connectsTo}).
		 * Using this reference therefore connects the objects which share a vertex on the same surface.
		 *
		 * @return  an object representing this placement's surface
		 */
		public Object getConnectorReference() {
			return isOnGround() ? GROUND_CONNECTOR_REFERENCE : surface;
		}

		@Override
		public AxisAlignedRectangleXZ boundingBox() {
			return AxisAlignedRectangleXZ.bboxUnion(region);
		}

		@Override
		public String toString() {
			return "Placement{" + claim + " on " + surfaceType + "}";
		}

	}

}
