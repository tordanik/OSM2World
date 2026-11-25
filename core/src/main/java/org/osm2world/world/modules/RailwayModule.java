package org.osm2world.world.modules;

import static java.util.Arrays.asList;
import static java.util.Collections.*;
import static org.osm2world.math.VectorXYZ.Y_UNIT;
import static org.osm2world.math.VectorXYZ.addYList;
import static org.osm2world.math.VectorXZ.NULL_VECTOR;
import static org.osm2world.math.algorithms.GeometryUtil.closeLoop;
import static org.osm2world.math.algorithms.GeometryUtil.equallyDistributePointsAlong;
import static org.osm2world.output.common.ExtrudeOption.END_CAP;
import static org.osm2world.scene.material.DefaultMaterials.*;
import static org.osm2world.scene.mesh.LevelOfDetail.*;
import static org.osm2world.scene.texcoord.NamedTexCoordFunction.GLOBAL_X_Z;
import static org.osm2world.scene.texcoord.TexCoordUtil.texCoordFunctions;
import static org.osm2world.world.modules.common.WorldModuleGeometryUtil.createLineBetween;
import static org.osm2world.world.modules.common.WorldModuleGeometryUtil.createLineBetweenXZ;
import static org.osm2world.world.modules.common.WorldModuleParseUtil.parseInt;
import static org.osm2world.world.network.NetworkUtil.getConnectedNetworkSegments;
import static org.osm2world.world.surfaces.SurfaceClaim.GROUND_SURFACE_TYPE;

import java.util.*;
import java.util.stream.Stream;

import javax.annotation.Nullable;

import org.apache.commons.collections4.ListUtils;
import org.osm2world.map_data.data.MapData;
import org.osm2world.map_data.data.MapNode;
import org.osm2world.map_data.data.MapWaySegment;
import org.osm2world.math.VectorXYZ;
import org.osm2world.math.VectorXZ;
import org.osm2world.math.algorithms.TriangleSurfaceUtil;
import org.osm2world.math.shapes.*;
import org.osm2world.output.common.ExtrudeOption;
import org.osm2world.scene.material.Material;
import org.osm2world.scene.material.Material.Interpolation;
import org.osm2world.scene.mesh.ExtrusionGeometry;
import org.osm2world.scene.mesh.LevelOfDetail;
import org.osm2world.scene.mesh.Mesh;
import org.osm2world.scene.mesh.TriangleGeometry;
import org.osm2world.scene.model.InstanceParameters;
import org.osm2world.scene.model.Model;
import org.osm2world.scene.model.ModelInstance;
import org.osm2world.scene.texcoord.StripPositionTexCoordFunction;
import org.osm2world.util.exception.InvalidGeometryException;
import org.osm2world.world.connectors.GroundState;
import org.osm2world.world.data.WorldObject;
import org.osm2world.world.modules.common.ConfigurableWorldModule;
import org.osm2world.world.network.AbstractNetworkWaySegmentWorldObject;
import org.osm2world.world.surfaces.SurfaceClaim;

import com.google.common.collect.Lists;

/**
 * adds rails to the world
 */
public class RailwayModule extends ConfigurableWorldModule {

	/** accepted values of the railway key */
	private static final List<String> RAILWAY_VALUES = asList(
			"rail", "light_rail", "tram", "subway", "disused");

	private static final int DEFAULT_GAUGE_MM = 1435;

	/** by how much the ballast goes beyond the ends of the sleeper (on each side) */
	private static final double GROUND_EXTRA_WIDTH = 0.2f;

	/** width of the low-priority buffer of ballast texture bed around the track's own ground strip (on each side) */
	private static final double BALLAST_EXTRA_WIDTH = 1.0;

	/** priority of the ballast bed around the track, see {@link WorldObject#getOverlapPriority()} */
	private static final int BALLAST_PRIORITY = 5;

	/** by how much the sleeper goes beyond the rail (on each side) */
	private static final double SLEEPER_EXTRA_WIDTH = 0.5f;

	private static final double SLEEPER_LENGTH = 0.26f;
	private static final double SLEEPER_HEIGHT = 0.16f * 0.4f; //extra factor to model sinking into the ballast

	private static final double SLEEPER_DISTANCE = 0.6f + SLEEPER_LENGTH;

	private static final float RAIL_HEAD_WIDTH = 0.067f; //must match RAIL_SHAPE
	private static final ShapeXZ RAIL_SHAPE;
	private static final ShapeXZ CLOSED_RAIL_SHAPE;

	static {

		List<VectorXZ> railShape = asList(
				new VectorXZ(0.45, 0), new VectorXZ(0.1, 0.1),
				new VectorXZ(0.1, 0.5), new VectorXZ(0.25, 0.55),
				new VectorXZ(0.25, 0.75), new VectorXZ(-0.25, 0.75),
				new VectorXZ(-0.25, 0.55), new VectorXZ(-0.1, 0.5),
				new VectorXZ(-0.1, 0.1), new VectorXZ(-0.45, 0));

		List<VectorXZ> simpleRailShape = asList(
				new VectorXZ(0.25, 0), new VectorXZ(0.25, 0.75),
				new VectorXZ(-0.25, 0.75), new VectorXZ(-0.25, 0));

		// the detailed shape is overkill for almost all purposes
		railShape = simpleRailShape;

		for (int i=0; i < railShape.size(); i++) {
			VectorXZ v = railShape.get(i);
			v = v.mult(0.1117f);
			railShape.set(i, v);
		}

		RAIL_SHAPE = new PolylineXZ(railShape);
		CLOSED_RAIL_SHAPE = new SimplePolygonXZ(closeLoop(railShape));

	}

	private record SleeperModel(double sleeperWidth, Material material) implements Model {

		@Override
		public List<Mesh> buildMeshes(InstanceParameters params) {

			VectorXYZ position = params.position();

			SimplePolygonShapeXZ box = new AxisAlignedRectangleXZ(NULL_VECTOR, sleeperWidth, SLEEPER_LENGTH);
			box = box.rotatedCW(params.direction());

			return List.of(new Mesh(new ExtrusionGeometry(box, List.of(position, position.addY(SLEEPER_HEIGHT)),
					null, null, null, EnumSet.of(END_CAP), material.textureDimensions()),
					material, LOD4));

		}
	}

	private final Map<Double, SleeperModel> sleeperModelByWidth = new HashMap<Double, SleeperModel>();

	@Override
	public void applyTo(MapData mapData) {

		for (MapWaySegment segment : mapData.getMapWaySegments()) {
			if (segment.getTags().containsAny(asList("railway"), RAILWAY_VALUES)) {
				segment.addRepresentation(new Rail(segment));
			}
		}

		for (MapNode node : mapData.getMapNodes()) {
			if (getConnectedNetworkSegments(node, Rail.class, null).size() > 2) {
				// node.addRepresentation(new RailJunction(node));
				// TODO: reactivate after implementing proper rendering for rail junctions
			}
		}

	}

	public class Rail extends AbstractNetworkWaySegmentWorldObject {

		final double gaugeMeters;
		final double railDist;

		final double sleeperWidth;
		final double groundWidth;

		final boolean ownGround;

		private @Nullable List<SurfaceClaim> surfaceClaims = null;

		/** the claim for the ballast bed around the track, null if there is none */
		private @Nullable SurfaceClaim ballastClaim = null;

		public Rail(MapWaySegment segment) {

			super(segment, false);

			gaugeMeters = parseInt(segment.getTags(), DEFAULT_GAUGE_MM, "gauge") / 1000.0f;
			railDist = gaugeMeters + 2 * (0.5f * RAIL_HEAD_WIDTH);

			sleeperWidth = gaugeMeters + 2 * RAIL_HEAD_WIDTH + 2 * SLEEPER_EXTRA_WIDTH;
			groundWidth = sleeperWidth + 2 * GROUND_EXTRA_WIDTH;

			if (!sleeperModelByWidth.containsKey(sleeperWidth)) {
				sleeperModelByWidth.put(sleeperWidth, new SleeperModel(sleeperWidth, WOOD.get(config)));
			}

			// tram is often part of a street, omit ground mesh
			ownGround = !segment.getTags().contains("railway", "tram");

		}

		@Override
		public GroundState getGroundState() {

			if (segment.getTags().contains("railway", "subway")
					&& !segment.getTags().contains("tunnel", "no")) {
				return GroundState.BELOW;
			} else if ( segment.getTags().contains("tunnel", "yes")) {
				return GroundState.BELOW;
			}

			return super.getGroundState();

		}

		/**
		 * rails with their own ground are rendered based on the triangulations of their {@link #getSurfaceClaims()},
		 * where possible. They share vertices and connectors with their neighbors.
		 * Trams are often part of a street, so they don't have their own ground.
		 */
		@Override
		protected boolean supportsSurfaceTriangulation() {
			return ownGround;
		}

		private List<TriangleXYZ> trackTriangles() {
			return getSurfaceClaims().get(0).getTriangulationXYZ();
		}

		@Override
		public List<Mesh> buildMeshes() {

			List<Mesh> result = new ArrayList<>();

			boolean onSurface = usesSurfaceTriangulation();

			/* build ground meshes */

			if (ownGround && onSurface) {

				List<TriangleXYZ> trackTriangles = trackTriangles();

				// just the ballast (sleepers will be rendered as separate models at this LOD)
				TriangleGeometry.Builder lod4GroundBuilder = new TriangleGeometry.Builder(
						texCoordFunctions(RAIL_BALLAST.get(config), GLOBAL_X_Z), null, Interpolation.SMOOTH);
				lod4GroundBuilder.addTriangles(trackTriangles);
				result.add(new Mesh(lod4GroundBuilder.build(), RAIL_BALLAST.get(config), LOD4));

				// repeating texture containing ballast, sleepers and rails
				TriangleGeometry.Builder lod3GroundBuilder = new TriangleGeometry.Builder(
						texCoordFunctions(RAILWAY.get(config),
								new StripPositionTexCoordFunction(getOutlineXZ(false), getOutlineXZ(true))),
						null, Interpolation.SMOOTH);
				lod3GroundBuilder.addTriangles(trackTriangles);
				result.add(new Mesh(lod3GroundBuilder.build(), RAILWAY.get(config), LOD0, LOD3));

				// the ballast bed around the track
				if (ballastClaim != null && !ballastClaim.getTriangulation().isEmpty()) {
					TriangleGeometry.Builder ballastBuilder = new TriangleGeometry.Builder(
							texCoordFunctions(RAIL_BALLAST.get(config), GLOBAL_X_Z), null, Interpolation.SMOOTH);
					ballastBuilder.addTriangles(ballastClaim.getTriangulationXYZ());
					result.add(new Mesh(ballastBuilder.build(), RAIL_BALLAST.get(config)));
				}

			}

			/* build rail meshes */

			List<List<VectorXYZ>> railLines;

			if (onSurface) {
				List<TriangleXYZ> trackTriangles = trackTriangles();
				railLines = Stream.of(
						createLineBetweenXZ(getOutlineXZ(false), getOutlineXZ(true), ((groundWidth - railDist) / groundWidth) / 2),
						createLineBetweenXZ(getOutlineXZ(false), getOutlineXZ(true), 1 - ((groundWidth - railDist) / groundWidth) / 2)
				).map(line -> TriangleSurfaceUtil.drape(trackTriangles, line)).toList();
			} else {
				railLines = List.of(
						createLineBetween(getOutline(false), getOutline(true), ((groundWidth - railDist) / groundWidth) / 2),
						createLineBetween(getOutline(false), getOutline(true), 1 - (groundWidth - railDist) / groundWidth / 2));
			}

			for (LevelOfDetail lod : asList(LOD3, LOD4)) {

				double yOffset = (lod == LOD4) ? SLEEPER_HEIGHT : 0;

				ShapeXZ shape = RAIL_SHAPE;

				Set<ExtrudeOption> extrudeOptions = new HashSet<>(2);
				if (countConnectedRailSegments(segment.getStartNode()) == 1) {
					extrudeOptions.add(ExtrudeOption.START_CAP);
					shape = CLOSED_RAIL_SHAPE;
				}
				if (countConnectedRailSegments(segment.getEndNode()) == 1) {
					extrudeOptions.add(ExtrudeOption.END_CAP);
					shape = CLOSED_RAIL_SHAPE;
				}

				for (List<VectorXYZ> railLine : railLines) {
					result.add(new Mesh(new ExtrusionGeometry(shape, addYList(railLine, yOffset),
							nCopies(railLine.size(), Y_UNIT), null, null, extrudeOptions, STEEL.get(config).textureDimensions()),
							STEEL.get(config), lod));
				}

			}

			return result;

		}

		@Override
		public List<ModelInstance> getSubModels() {

			if (segment.getTags().contains("railway", "tram")) return List.of();

			/* return railway ties/sleeper model instances (LOD4 only) */

			SleeperModel sleeperModel = sleeperModelByWidth.get(sleeperWidth);

			List<VectorXYZ> sleeperPositions;

			if (usesSurfaceTriangulation()) {
				List<TriangleXYZ> trackTriangles = trackTriangles();
				sleeperPositions = equallyDistributePointsAlong(SLEEPER_DISTANCE, false, getCenterlineXZ()).stream()
						.map(p -> p.xyz(TriangleSurfaceUtil.heightAt(trackTriangles, p)))
						.toList();
			} else {
				sleeperPositions = equallyDistributePointsAlong(SLEEPER_DISTANCE, false, getCenterline());
			}

			return sleeperPositions.stream()
					.map(it -> new ModelInstance(sleeperModel,
								new InstanceParameters(it, segment.getDirection().angle())))
					.toList();

		}

		@Override
		public double getWidth() {
			return groundWidth;
		}

		@Override
		public Collection<PolygonShapeXZ> getRawFootprint() {
			if (!ownGround || getOutlinePolygonXZ() == null) {
				return emptyList();
			} else {
				return singletonList(getOutlinePolygonXZ());
			}
		}

		/**
		 * returns a claim for the track itself and a wider, low-priority claim for the ballast bed around it.
		 * The ballast bed is only placed on the ground because it could otherwise extend beyond a bridge deck.
		 */
		@Override
		public List<SurfaceClaim> getSurfaceClaims() {

			if (surfaceClaims == null) {

				List<SurfaceClaim> claims = new ArrayList<>(super.getSurfaceClaims());

				if (!claims.isEmpty() && SurfaceClaim.defaultSurfaceTypes(this).equals(List.of(GROUND_SURFACE_TYPE))) {
					SimplePolygonXZ ballastPolygon = createBallastPolygon();
					if (ballastPolygon != null) {
						List<String> surfaceTypes = List.of(GROUND_SURFACE_TYPE);
						boolean hasConnectors = claimsHaveConnectors(surfaceTypes);
						ballastClaim = new SurfaceClaim(this, ballastPolygon, BALLAST_PRIORITY, surfaceTypes,
								hasConnectors, hasConnectors ? getClaimReferences() : List.of());
						claims.add(ballastClaim);
					}
				}

				surfaceClaims = List.copyOf(claims);

			}

			return surfaceClaims;

		}

		/**
		 * creates the outline of the ballast bed by widening the track's ground strip.
		 * The ends are placed on the same cut lines as the ends of the track,
		 * so the ballast beds of connected segments meet without gaps.
		 */
		private @Nullable SimplePolygonXZ createBallastPolygon() {

			if (getOutlinePolygonXZ() == null) return null;

			try {

				List<VectorXZ> leftOutline = getOutlineXZ(false);
				List<VectorXZ> rightOutline = getOutlineXZ(true);

				double relativeExtraWidth = BALLAST_EXTRA_WIDTH / groundWidth;
				List<VectorXZ> widenedLeft = createLineBetweenXZ(leftOutline, rightOutline, 0 - relativeExtraWidth);
				List<VectorXZ> widenedRight = createLineBetweenXZ(leftOutline, rightOutline, 1 + relativeExtraWidth);

				return new SimplePolygonXZ(closeLoop(ListUtils.union(widenedLeft, Lists.reverse(widenedRight))))
						.makeCounterclockwise();

			} catch (InvalidGeometryException e) {
				return null;
			}

		}

		private long countConnectedRailSegments(MapNode node) {
			return node.getConnectedWaySegments().stream()
					.filter(it -> it.getPrimaryRepresentation() instanceof Rail)
					.count();
		}

	}

}
