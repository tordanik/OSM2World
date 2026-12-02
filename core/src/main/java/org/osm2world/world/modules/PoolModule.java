package org.osm2world.world.modules;

import static java.util.Collections.nCopies;
import static java.util.stream.Collectors.toSet;
import static org.osm2world.math.VectorXYZ.Y_UNIT;
import static org.osm2world.math.VectorXYZ.addYList;
import static org.osm2world.math.algorithms.GeometryUtil.equallyDistributePointsAlong;
import static org.osm2world.scene.color.Color.ORANGE;
import static org.osm2world.scene.color.ColorNameDefinitions.CSS_COLORS;
import static org.osm2world.scene.material.DefaultMaterials.*;
import static org.osm2world.scene.texcoord.NamedTexCoordFunction.GLOBAL_X_Z;
import static org.osm2world.util.ListUtil.getLast;
import static org.osm2world.util.ValueParseUtil.parseColor;
import static org.osm2world.world.modules.common.WorldModuleParseUtil.parseHeight;

import java.util.*;
import java.util.function.Function;

import org.osm2world.map_data.data.*;
import org.osm2world.math.VectorXYZ;
import org.osm2world.math.VectorXZ;
import org.osm2world.math.shapes.*;
import org.osm2world.scene.color.Color;
import org.osm2world.scene.material.Material;
import org.osm2world.world.connectors.Connector;
import org.osm2world.world.connectors.GroundState;
import org.osm2world.world.data.AbstractAreaWorldObject;
import org.osm2world.world.data.ProceduralWorldObject;
import org.osm2world.world.data.WaySegmentWorldObject;
import org.osm2world.world.modules.common.ConfigurableWorldModule;
import org.osm2world.world.surfaces.SurfaceClaim;

/**
 * adds swimming pools and water parks to the world
 */
public class PoolModule extends ConfigurableWorldModule {

	@Override
	public void applyTo(MapData mapData) {

		for (MapArea area : mapData.getMapAreas()) {
			applyToArea(area);
		}

		List<MapWay> waterslideWays = mapData.getMapWays().stream()
				.filter(w -> w.getTags().contains("attraction", "water_slide"))
				.toList();

		for (List<MapWay> chain : findWaterSlideChains(waterslideWays)) {

			List<MapWaySegment> segments = chain.stream()
					.flatMap(w -> w.getWaySegments().stream())
					.toList();

			WaterSlide waterSlide = new WaterSlide(segments.get(0), segments);
			segments.forEach(s -> s.addRepresentation(waterSlide));

		}

	}

	protected void applyToArea(MapArea area) {
		if (area.getTags().contains("leisure", "swimming_pool")) {
			area.addRepresentation(new Pool(area));
		}
	}

	/**
	 * combines water slide ways into non-branching chains.
	 * Assumes that ways belonging to the same slide are oriented in the same direction.
	 *
	 * @return  chains of ways, each ordered from the start to the end of the slide
	 */
	static List<List<MapWay>> findWaterSlideChains(List<MapWay> waterslideWays) {

		Map<MapNode, List<MapWay>> waysByStartNode = new HashMap<>();
		Map<MapNode, List<MapWay>> waysByEndNode = new HashMap<>();

		for (MapWay way : waterslideWays) {
			waysByStartNode.computeIfAbsent(way.getNodes().get(0), n -> new ArrayList<>()).add(way);
			waysByEndNode.computeIfAbsent(getLast(way.getNodes()), n -> new ArrayList<>()).add(way);
		}

		/* returns the unique way continuing the chain at the end of a way, or null */
		Function<MapWay, MapWay> getSuccessor = way -> {
			MapNode node = getLast(way.getNodes());
			List<MapWay> starting = waysByStartNode.getOrDefault(node, List.of());
			List<MapWay> ending = waysByEndNode.getOrDefault(node, List.of());
			if (starting.size() == 1 && ending.size() == 1 && starting.get(0) != way) {
				return starting.get(0);
			} else {
				return null;
			}
		};

		Set<MapWay> successors = waterslideWays.stream()
				.map(getSuccessor).filter(Objects::nonNull)
				.collect(toSet());

		/* build chains from each way which doesn't have a predecessor.
		 * Ways that are part of a closed loop are handled afterward, starting at an arbitrary way. */

		List<List<MapWay>> result = new ArrayList<>();
		Set<MapWay> handledWays = new HashSet<>();

		List<MapWay> startCandidates = new ArrayList<>();
		waterslideWays.stream().filter(w -> !successors.contains(w)).forEach(startCandidates::add);
		startCandidates.addAll(waterslideWays);

		for (MapWay startWay : startCandidates) {

			if (handledWays.contains(startWay)) continue;

			List<MapWay> chain = new ArrayList<>();

			for (MapWay way = startWay; way != null && handledWays.add(way); way = getSuccessor.apply(way)) {
				chain.add(way);
			}

			result.add(chain);

		}

		return result;

	}

	public class Pool extends AbstractAreaWorldObject
			implements ProceduralWorldObject {

		public Pool(MapArea area) {
			super(area);
		}

		@Override
		protected List<SurfaceClaim> createSurfaceClaims() {
			return createOutlineClaims(Integer.MAX_VALUE);
		}

		@Override
		public void buildMeshesAndModels(Target target) {

			List<TriangleXYZ> triangles = getTriangulation();

			if (triangles.isEmpty()) return;

			/* render water */

			target.drawTriangles(WATER.get(config), triangles, GLOBAL_X_Z);

			/* draw a small area around the pool */

			double width=1;
			double height=0.1;

			ShapeXZ wallShape = new PolylineXZ(
					new VectorXZ(+width/2, 0),
					new VectorXZ(+width/2, height),
					new VectorXZ(-width/2, height),
					new VectorXZ(-width/2, 0)
			);

			List<VectorXYZ> path = getOutlinePolygon().outer().vertices();

			target.drawExtrudedShape(CONCRETE.get(config), wallShape, path, nCopies(path.size(), Y_UNIT), null, null);

		}
	}

	private class WaterSlide implements WaySegmentWorldObject, ProceduralWorldObject {

		private static final Color DEFAULT_COLOR = ORANGE;

		private static final PolylineXZ CROSS_SECTION_PIPE_OUTSIDE, CROSS_SECTION_PIPE_INSIDE;

		/** cross-section of the water running down the pipe */
		private static final ShapeXZ CROSS_SECTION_WATER;

		/** preferred distance between supporting pillars in meters */
		private static final double PILLAR_DISTANCE = 5.5;

		static {

			double height = 0.8;
			double waterHeight = 0.05;

			CircleXZ pipeCircle = new CircleXZ(new VectorXZ(0, height), height);

			List<VectorXZ> lowerHalf = new ArrayList<>();

			for (VectorXZ v : pipeCircle.vertices()) {
				if (v.z <= height + 1e-6) {
					lowerHalf.add(v);
				}
			}

			CROSS_SECTION_PIPE_OUTSIDE = new PolylineXZ(lowerHalf);
			CROSS_SECTION_PIPE_INSIDE = CROSS_SECTION_PIPE_OUTSIDE.reverse();

			//find the lowest pipe vertices above the intended water line

			VectorXZ lowestRightVertexAboveWater = null;

			for (VectorXZ v : pipeCircle.vertices()) {
				if (v.x > 0 && v.z >= waterHeight) {
					if (lowestRightVertexAboveWater == null || v.z < lowestRightVertexAboveWater.z) {
						lowestRightVertexAboveWater = v;
					}
				}
			}

			CROSS_SECTION_WATER = new LineSegmentXZ(lowestRightVertexAboveWater,
					new VectorXZ(-lowestRightVertexAboveWater.x, lowestRightVertexAboveWater.z));

		}

		private final MapWaySegment primarySegment;
		private final List<MapWaySegment> segments;

		private final List<VectorXYZ> path;
		private final List<VectorXYZ> pillarTopPoints;

		private final List<Connector> pillarConnectors;
		private final Connector endConnector;

		public WaterSlide(MapWaySegment primarySegment, List<MapWaySegment> segments) {

			this.primarySegment = primarySegment;
			this.segments = segments;

			this.path = calculatePath();
			this.endConnector = new Connector(getLast(path).xz(), getLast(segments).getEndNode(), GroundState.ON);

			/* define connectors and upper points of pillars */

			pillarTopPoints = new ArrayList<>();
			pillarConnectors = new ArrayList<>();

			for (VectorXYZ v : equallyDistributePointsAlong(PILLAR_DISTANCE, false, path)) {
				pillarTopPoints.add(v);
				pillarConnectors.add(new Connector(v.xz(), null, GroundState.ON));
			}

		}

		/** calculates the path of the slide (with elevations relative to the final point) */
		private List<VectorXYZ> calculatePath() {

			/* construct the baseline */

			List<VectorXZ> baseline = new ArrayList<>(segments.size() + 1);
			baseline.add(segments.get(0).getStartNode().getPos());
			segments.forEach(s -> baseline.add(s.getEndNode().getPos()));

			/* calculate plausible elevations by assuming constant incline */

			double totalLength = 0;

			for (MapWaySegment segment : segments) {
				totalLength += segment.getLineSegment().getLength();
			}

			double height = parseHeight(primarySegment.getTags(), (float)totalLength * 0.1f);

			List<VectorXYZ> path = new ArrayList<>(baseline.size());

			VectorXYZ previousVector = null;

			for (VectorXZ v : baseline) {

				VectorXYZ newPathVector;

				if (previousVector == null) {

					newPathVector = v.xyz(height);

				} else {

					newPathVector = v.xyz(previousVector.y
							- previousVector.distanceToXZ(v) / totalLength * height);

				}

				path.add(newPathVector);
				previousVector = newPathVector;

			}

			return path;

		}

		@Override
		public GroundState getGroundState() {
			return GroundState.ABOVE;
		}

		@Override
		public void buildMeshesAndModels(Target target) {

			//TODO parse material (e.g. for steel slides) and apply color to it
			Material material = PLASTIC.get(config);

			Color color = parseColor(primarySegment.getTags().getValue("color"), CSS_COLORS);

			if (color == null) {
				color = DEFAULT_COLOR;
			}

			material = material.makeSmooth().withColor(color);

			/* update elevations */

			double endEle = endConnector.getPosXYZ().y;

			List<VectorXYZ> path = addYList(this.path, endEle);
			List<VectorXYZ> pillarTopPoints = addYList(this.pillarTopPoints, endEle);

			/* draw the pipe and water using extrusion */

			List<VectorXYZ> up = nCopies(path.size(), Y_UNIT);

			target.drawExtrudedShape(material, CROSS_SECTION_PIPE_OUTSIDE, path, up, null, null);
			target.drawExtrudedShape(material, CROSS_SECTION_PIPE_INSIDE, path, up, null, null);
			target.drawExtrudedShape(WATER.get(config), CROSS_SECTION_WATER, path, up, null, null);

			/* draw supporting pillars */

			for (int i = 0; i < pillarTopPoints.size(); i++) {

				VectorXYZ top = pillarTopPoints.get(i);
				VectorXYZ bottom = pillarConnectors.get(i).getPosXYZ().addY(-0.25);

				target.drawColumn(STEEL.get(config), null, bottom,
						top.y - bottom.y, 0.15, 0.15, false, false);

			}

		}

		@Override
		public Iterable<Connector> getConnectors() {
			List<Connector> connectors = new ArrayList<>(pillarConnectors);
			connectors.add(endConnector);
			return connectors;
		}

		@Override
		public MapWaySegment getPrimaryMapElement() {
			return primarySegment;
		}

	}

}
