package org.osm2world.world.surfaces;

import static java.lang.Math.ceil;
import static java.util.Collections.newSetFromMap;
import static org.osm2world.math.algorithms.JTSConversionUtil.*;
import static org.osm2world.math.shapes.AxisAlignedRectangleXZ.bbox;
import static org.osm2world.math.shapes.AxisAlignedRectangleXZ.bboxUnion;

import java.util.*;

import javax.annotation.Nullable;

import org.locationtech.jts.densify.Densifier;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.geom.PrecisionModel;
import org.locationtech.jts.geom.prep.PreparedGeometry;
import org.locationtech.jts.geom.prep.PreparedGeometryFactory;
import org.locationtech.jts.operation.overlayng.CoverageUnion;
import org.locationtech.jts.operation.overlayng.UnaryUnionNG;
import org.locationtech.jts.operation.polygonize.Polygonizer;
import org.osm2world.conversion.ConversionLog;
import org.osm2world.map_data.creation.EmptyTerrainBuilder;
import org.osm2world.math.VectorXZ;
import org.osm2world.math.algorithms.CAGUtil;
import org.osm2world.math.algorithms.JTSConversionUtil;
import org.osm2world.math.datastructures.IndexGrid;
import org.osm2world.math.shapes.AxisAlignedRectangleXZ;
import org.osm2world.math.shapes.FlatSimplePolygonShapeXYZ;
import org.osm2world.math.shapes.PolygonShapeXZ;
import org.osm2world.world.connectors.AttachmentSurface;
import org.osm2world.world.connectors.Connector;
import org.osm2world.world.surfaces.SurfaceClaim.Placement;

/**
 * divides surfaces between the {@link SurfaceClaim}s placed on them.
 * <p>
 * Where the {@link Placement}s of claims on the same surface overlap, the claim which ranks higher keeps the
 * contested area:
 * <ol>
 *     <li>the claim with the higher priority</li>
 *     <li>if the priorities are equal, the claim with the smaller raw footprint,
 *     which is typically the more detailed feature</li>
 *     <li>if the areas are equal as well, the claim which comes first</li>
 * </ol>
 * The ranking only depends on the claims, so it is the same for all surfaces a claim has been placed on.
 * Claims with priority {@link Integer#MAX_VALUE} are never reduced, even if they overlap each other.
 * Placements on different surfaces never affect each other.
 * <p>
 * The boundaries of all placements on a surface are noded together, with coordinates rounded to {@link #PRECISION}.
 * As a result, neighboring footprints share the vertices along their common boundary.
 * On the ground, boundary segments longer than {@link #GROUND_GRID_DISTANCE} are split after noding.
 *
 * @author Claude Opus 5.5
 */
public final class SurfacePartitionUtil {

	/** prevents instantiation */
	private SurfacePartitionUtil() {}

	/**
	 * the precision of the resulting footprints. This is the precision {@link Connector}s use to compare positions,
	 * so connectors at the footprints' vertices connect to those at the unrounded positions they were derived from.
	 */
	public static final PrecisionModel PRECISION = Connector.POSITION_PRECISION;

	/** distance (in m) between the points of the ground's regular grid, see {@link Placement#getTriangulation()} */
	public static final double GROUND_GRID_DISTANCE = EmptyTerrainBuilder.POINT_GRID_DIST;

	/**
	 * resolves overlaps between claims and sets the {@link Placement#getFootprint()} of each placement.
	 *
	 * @param claims  claims which have been assigned to surfaces, in a deterministic order
	 */
	public static void resolveOverlaps(List<SurfaceClaim> claims) {

		/* group the placements by surface */

		Map<AttachmentSurface, List<Placement>> placementsBySurface = new IdentityHashMap<>();
		List<Placement> groundPlacements = new ArrayList<>();

		for (SurfaceClaim claim : claims) {
			for (Placement placement : claim.getPlacements()) {
				if (placement.isOnGround()) {
					groundPlacements.add(placement);
				} else {
					placementsBySurface.computeIfAbsent(placement.getSurface(), s -> new ArrayList<>()).add(placement);
				}
			}
		}

		/* resolve overlaps on each surface */

		resolveOverlapsOnSurface(groundPlacements, null);
		placementsBySurface.forEach((surface, p) -> resolveOverlapsOnSurface(p, surface));

	}

	/**
	 * resolves overlaps between placements which are all on the same surface
	 *
	 * @param surface  the surface the placements are on, null for the ground
	 */
	private static void resolveOverlapsOnSurface(List<Placement> placements, @Nullable AttachmentSurface surface) {

		boolean ground = surface == null;

		if (placements.isEmpty()) return;

		Map<Placement, Integer> order = new IdentityHashMap<>();
		for (int i = 0; i < placements.size(); i++) {
			order.put(placements.get(i), i);
		}

		IndexGrid<Placement> index = new IndexGrid<>(bboxUnion(placements).pad(1), 50.0, 50.0);
		placements.forEach(index::insert);

		Map<Placement, List<PolygonShapeXZ>> footprints;

		try {
			footprints = partitionIntoFaces(placements, order, index,
					ground ? GROUND_GRID_DISTANCE : null,
					ground ? null : facesXZ(surface));
		} catch (Exception e) {
			ConversionLog.error("Could not build a noded partition, using a simpler fallback", e,
					placements.get(0).getClaim().getOwner());
			footprints = subtractHigherRankedPlacements(placements, order, index);
		}

		for (Placement placement : placements) {
			List<PolygonShapeXZ> footprint = footprints.get(placement);
			placement.setFootprint(footprint, ground ? groundGridPointsWithin(footprint) : List.of());
		}

	}

	/**
	 * returns the points of the ground's regular grid within the polygons.
	 * The grid is the same for all claims, so it is a property of the ground surface rather than of the objects on it.
	 */
	private static List<VectorXZ> groundGridPointsWithin(List<PolygonShapeXZ> polygons) {

		List<VectorXZ> result = new ArrayList<>();

		for (PolygonShapeXZ polygon : polygons) {

			PreparedGeometry prepared = PreparedGeometryFactory.prepare(toJTS(polygon));
			AxisAlignedRectangleXZ bbox = polygon.boundingBox();

			for (double x = ceil(bbox.minX / GROUND_GRID_DISTANCE) * GROUND_GRID_DISTANCE;
					x <= bbox.maxX; x += GROUND_GRID_DISTANCE) {
				for (double z = ceil(bbox.minZ / GROUND_GRID_DISTANCE) * GROUND_GRID_DISTANCE;
						z <= bbox.maxZ; z += GROUND_GRID_DISTANCE) {
					VectorXZ p = new VectorXZ(x, z);
					if (prepared.contains(GF.createPoint(toJTS(p)))) {
						result.add(p);
					}
				}
			}

		}

		return result;

	}

	/**
	 * returns the XZ projections of a surface's faces, omitting those with (almost) no area (e.g. vertical faces)
	 */
	private static List<Polygon> facesXZ(AttachmentSurface surface) {
		List<Polygon> result = new ArrayList<>();
		for (FlatSimplePolygonShapeXYZ face : surface.getFaces()) {
			Coordinate[] coords = face.vertices().stream().map(v -> toJTS(v.xz())).toArray(Coordinate[]::new);
			Polygon polygon = GF.createPolygon(coords);
			if (polygon.getArea() > 1e-6) {
				result.add(polygon);
			}
		}
		return result;
	}

	/**
	 * nodes the boundaries of all placements together, assigns each of the resulting faces to the placement(s)
	 * covering it, and combines the faces of each placement.
	 *
	 * @param maxSegmentLength  if not null, longer segments of the boundaries are split.
	 *                          This lets the boundaries follow the terrain as closely as the ground's grid points do.
	 * @param surfaceFaces      the XZ projections of the surface's faces, null for the ground.
	 *                          Each placement's footprint is split along the edges of these faces, so every part
	 *                          of it is within a single (flat) face of the surface. Parts outside the surface are
	 *                          omitted.
	 */
	private static Map<Placement, List<PolygonShapeXZ>> partitionIntoFaces(List<Placement> placements,
			Map<Placement, Integer> order, IndexGrid<Placement> index, @Nullable Double maxSegmentLength,
			@Nullable List<Polygon> surfaceFaces) {

		/* node the boundaries of all placements, and the edges of the surface's faces */

		List<Geometry> boundaries = new ArrayList<>(placements.size());
		for (Placement placement : placements) {
			for (PolygonShapeXZ polygon : placement.getRegion()) {
				boundaries.add(toJTS(polygon).getBoundary());
			}
		}
		if (surfaceFaces != null) {
			surfaceFaces.forEach(f -> boundaries.add(f.getBoundary()));
		}

		Geometry nodedLines = UnaryUnionNG.union(GF.buildGeometry(boundaries), PRECISION);

		if (maxSegmentLength != null) {
			// common boundaries are only present once in the noded lines, so neighbors share the new vertices.
			// The new vertices are on the existing segments, so this doesn't require noding the lines again.
			nodedLines = Densifier.densify(nodedLines, maxSegmentLength);
		}

		/* create the faces of the resulting planar subdivision */

		Polygonizer polygonizer = new Polygonizer();
		polygonizer.add(nodedLines);

		@SuppressWarnings("unchecked")
		Collection<Polygon> faces = polygonizer.getPolygons();

		/* assign each face to the placements it belongs to */

		AxisAlignedRectangleXZ placementBounds = bboxUnion(placements);

		Map<Placement, PreparedGeometry> preparedRegions = new IdentityHashMap<>();
		Map<Placement, Map<Integer, List<Polygon>>> facesByPlacement = new IdentityHashMap<>();

		for (Polygon face : faces) {

			Point interiorPoint = face.getInteriorPoint();
			VectorXZ p = fromJTS(interiorPoint.getCoordinate());

			if (!placementBounds.contains(p)) continue;

			/* find the surface face this face is part of (all faces are part of the ground) */

			int surfaceFaceIndex = 0;

			if (surfaceFaces != null) {
				surfaceFaceIndex = -1;
				for (int i = 0; i < surfaceFaces.size(); i++) {
					if (surfaceFaces.get(i).getEnvelopeInternal().contains(interiorPoint.getCoordinate())
							&& surfaceFaces.get(i).contains(interiorPoint)) {
						surfaceFaceIndex = i;
						break;
					}
				}
				if (surfaceFaceIndex < 0) continue; // outside the surface
			}

			Set<Placement> nearbyPlacements = newSetFromMap(new IdentityHashMap<>());
			index.probe(bbox(List.of(p))).forEach(nearbyPlacements::add);

			List<Placement> containingPlacements = new ArrayList<>();
			for (Placement placement : nearbyPlacements) {
				PreparedGeometry prepared = preparedRegions.computeIfAbsent(placement,
						pl -> PreparedGeometryFactory.prepare(regionToJTS(pl)));
				if (prepared.contains(interiorPoint)) {
					containingPlacements.add(placement);
				}
			}
			containingPlacements.sort(Comparator.comparing(order::get));

			for (Placement winner : selectWinners(containingPlacements, order)) {
				facesByPlacement.computeIfAbsent(winner, pl -> new TreeMap<>())
						.computeIfAbsent(surfaceFaceIndex, i -> new ArrayList<>()).add(face);
			}

		}

		/* combine the faces of each placement which are within the same face of the surface */

		Map<Placement, List<PolygonShapeXZ>> result = new IdentityHashMap<>();

		for (Placement placement : placements) {
			List<PolygonShapeXZ> footprint = new ArrayList<>();
			for (List<Polygon> placementFaces : facesByPlacement.getOrDefault(placement, Map.of()).values()) {
				Geometry union = CoverageUnion.union(GF.buildGeometry(placementFaces));
				footprint.addAll(polygonsFromJTS(union));
			}
			result.put(placement, List.copyOf(footprint));
		}

		return result;

	}

	/** returns a placement's region as a single (multi)polygon */
	private static Geometry regionToJTS(Placement placement) {
		List<PolygonShapeXZ> region = placement.getRegion();
		if (region.size() == 1) {
			return toJTS(region.get(0));
		} else {
			return GF.buildGeometry(region.stream().map(JTSConversionUtil::toJTS).toList());
		}
	}

	/**
	 * returns the placements which keep a face covered by all the given placements:
	 * all placements of claims with priority {@link Integer#MAX_VALUE} if there are any,
	 * the highest ranking placement otherwise
	 */
	private static Collection<Placement> selectWinners(List<Placement> containingPlacements,
			Map<Placement, Integer> order) {

		List<Placement> maxPriorityPlacements = containingPlacements.stream()
				.filter(p -> p.getClaim().getPriority() == Integer.MAX_VALUE)
				.toList();

		if (!maxPriorityPlacements.isEmpty()) {
			return maxPriorityPlacements;
		}

		Placement winner = null;
		for (Placement placement : containingPlacements) {
			if (winner == null || outranks(placement, winner, order)) {
				winner = placement;
			}
		}

		return winner == null ? List.of() : List.of(winner);

	}

	/**
	 * fallback which subtracts the regions of higher-ranked placements from each placement individually.
	 * Unlike {@link #partitionIntoFaces(List, Map, IndexGrid, Double, List)},
	 * this doesn't guarantee shared vertices along common boundaries.
	 */
	private static Map<Placement, List<PolygonShapeXZ>> subtractHigherRankedPlacements(List<Placement> placements,
			Map<Placement, Integer> order, IndexGrid<Placement> index) {

		Map<Placement, List<PolygonShapeXZ>> result = new IdentityHashMap<>();

		for (Placement placement : placements) {

			if (placement.getClaim().getPriority() == Integer.MAX_VALUE) {
				result.put(placement, placement.getRegion());
				continue;
			}

			Set<Placement> others = newSetFromMap(new IdentityHashMap<>());
			index.probe(placement).forEach(others::add);

			List<PolygonShapeXZ> subtractPolys = new ArrayList<>();
			for (Placement other : others) {
				if (other != placement && outranks(other, placement, order)
						&& other.boundingBox().overlaps(placement.boundingBox())) {
					subtractPolys.addAll(other.getRegion());
				}
			}

			List<PolygonShapeXZ> footprint = new ArrayList<>();
			for (PolygonShapeXZ polygon : placement.getRegion()) {
				footprint.addAll(subtract(polygon, subtractPolys, placement));
			}
			result.put(placement, List.copyOf(footprint));

		}

		return result;

	}

	private static List<PolygonShapeXZ> subtract(PolygonShapeXZ polygon, List<PolygonShapeXZ> subtractPolys,
			Placement placement) {

		if (subtractPolys.isEmpty()) {
			return List.of(polygon);
		}

		try {
			return List.copyOf(CAGUtil.subtractPolygons(polygon, subtractPolys));
		} catch (Exception e) {
			ConversionLog.error("Could not resolve overlaps, using the raw footprint", e,
					placement.getClaim().getOwner());
			return List.of(polygon);
		}

	}

	/** returns true if placement a keeps an area which it shares with placement b */
	static boolean outranks(Placement a, Placement b, @Nullable Map<Placement, Integer> order) {
		SurfaceClaim claimA = a.getClaim();
		SurfaceClaim claimB = b.getClaim();
		if (claimA.getPriority() != claimB.getPriority()) {
			return claimA.getPriority() > claimB.getPriority();
		}
		double areaA = claimA.getRawFootprint().getArea();
		double areaB = claimB.getRawFootprint().getArea();
		if (areaA != areaB) {
			return areaA < areaB;
		}
		return order != null && order.get(a) < order.get(b);
	}

}
