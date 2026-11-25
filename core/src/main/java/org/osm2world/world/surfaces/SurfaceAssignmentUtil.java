package org.osm2world.world.surfaces;

import static java.util.Collections.newSetFromMap;
import static org.osm2world.math.algorithms.JTSConversionUtil.*;
import static org.osm2world.math.shapes.AxisAlignedRectangleXZ.bboxUnion;
import static org.osm2world.world.surfaces.SurfaceClaim.GROUND_SURFACE_TYPE;

import java.util.*;

import javax.annotation.Nullable;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.geom.TopologyException;
import org.locationtech.jts.operation.union.UnaryUnionOp;
import org.osm2world.conversion.ConversionLog;
import org.osm2world.math.BoundedObject;
import org.osm2world.math.VectorXYZ;
import org.osm2world.math.datastructures.IndexGrid;
import org.osm2world.math.shapes.FlatSimplePolygonShapeXYZ;
import org.osm2world.math.shapes.PolygonShapeXZ;
import org.osm2world.world.connectors.AttachmentSurface;
import org.osm2world.world.data.WorldObject;

/**
 * chooses the surface for each {@link SurfaceClaim}.
 * <p>
 * Surfaces are chosen based on their XZ geometry only, so this can happen before elevations are known.
 * This relies on the {@link AttachmentSurface}s not changing their XZ projection after they have been created,
 * only their heights.
 *
 * @author Claude Opus 5.5
 */
public final class SurfaceAssignmentUtil {

	/** prevents instantiation */
	private SurfaceAssignmentUtil() {}

	/**
	 * minimum normal Y component of the faces which can take claims.
	 * Excludes vertical faces such as walls and downward-facing ones such as ceilings.
	 */
	static final double MIN_NORMAL_Y = 0.1;

	/** minimum overlap of a claim's raw footprint with a surface for the surface to be considered (in m²) */
	static final double MIN_OVERLAP_AREA = 1e-4;

	/**
	 * minimum width of the parts of a claim outside its surface which are placed on another surface.
	 * Narrower parts are usually caused by rounding, e.g. for claims whose outline matches the surface's edge.
	 */
	static final double MIN_OUTSIDE_PART_WIDTH = 0.01;

	/**
	 * the surface chosen for a claim
	 *
	 * @param surfaceType  the type from {@link SurfaceClaim#getCompatibleSurfaceTypes()} which was used,
	 *                     null if no compatible surface was found
	 * @param surface      the chosen surface, null for {@link SurfaceClaim#GROUND_SURFACE_TYPE}
	 *                     or if no compatible surface was found
	 */
	public record Choice(@Nullable String surfaceType, @Nullable AttachmentSurface surface) {}

	/** returns the {@link SurfaceClaim}s of all the given objects */
	public static List<SurfaceClaim> collectClaims(Iterable<? extends WorldObject> objects) {

		List<SurfaceClaim> claims = new ArrayList<>();

		for (WorldObject object : objects) {
			try {
				claims.addAll(object.getSurfaceClaims());
			} catch (Exception e) {
				ConversionLog.error(e, object);
			}
		}

		return claims;

	}

	/**
	 * chooses the surfaces for each claim and assigns them using {@link SurfaceClaim#assign(List)}.
	 * <p>
	 * The raw footprint is placed on the surface returned by {@link #chooseSurfaces(List, Collection)}.
	 * The parts of it which are outside that surface are placed on the next compatible surface,
	 * i.e. another surface of the same type if one overlaps them, the next type in the order of preference otherwise.
	 * This repeats for the parts outside that surface, but a surface is not chosen again for parts of the area
	 * which have already been found to be outside it. Parts which don't fit on any compatible surface are omitted.
	 * Parts which end up on the same surface are combined into a single {@link SurfaceClaim.Placement}.
	 * If no part of a claim fits on any compatible surface, this is logged as a warning.
	 */
	public static void assignSurfaces(List<SurfaceClaim> claims, Collection<AttachmentSurface> surfaces) {

		SurfaceLookup lookup = new SurfaceLookup(surfaces, claims);

		for (SurfaceClaim claim : claims) {

			List<Region> regions = new ArrayList<>();
			collectRegions(claim, claim.getRawFootprint(), lookup, Set.of(), regions);

			if (regions.isEmpty()) {
				ConversionLog.warn("No compatible surface found, compatible types: "
						+ claim.getCompatibleSurfaceTypes(), claim.getOwner());
			}

			claim.assign(regions.stream()
					.map(r -> new SurfaceClaim.Placement(claim, r.choice.surfaceType(), r.choice.surface(), r.polygons))
					.toList());

		}

	}

	/** the parts of a claim's raw footprint which are placed on the same surface */
	private record Region(Choice choice, List<PolygonShapeXZ> polygons) {}

	/**
	 * chooses a surface for a part of a claim's raw footprint, adds that part to the region for that surface,
	 * and repeats this for the parts outside that surface
	 *
	 * @param excludedSurfaces  surfaces which have been chosen for larger parts which contained this part
	 * @param regions           the regions found so far, at most one for each surface
	 */
	private static void collectRegions(SurfaceClaim claim, PolygonShapeXZ part, SurfaceLookup lookup,
			Set<AttachmentSurface> excludedSurfaces, List<Region> regions) {

		Choice choice = choose(claim, part, lookup, excludedSurfaces);

		if (choice.surfaceType() == null) return;

		Region region = regions.stream()
				.filter(r -> r.choice.surface() == choice.surface())
				.findFirst().orElse(null);

		if (region == null) {
			region = new Region(choice, new ArrayList<>());
			regions.add(region);
		}

		region.polygons.add(part);

		if (choice.surface() == null) return;

		Set<AttachmentSurface> newExcludedSurfaces = newSetFromMap(new IdentityHashMap<>());
		newExcludedSurfaces.addAll(excludedSurfaces);
		newExcludedSurfaces.add(choice.surface());

		for (PolygonShapeXZ partOutside : lookup.partsOutside(choice.surface(), part, claim)) {
			collectRegions(claim, partOutside, lookup, newExcludedSurfaces, regions);
		}

	}

	/**
	 * chooses a surface for each claim, without modifying the claims or surfaces.
	 * For each claim, the compatible surface types are tried in order of preference.
	 * The first type with at least one surface of that type overlapping the claim's raw footprint is used.
	 * If several surfaces of that type overlap it, the one with the largest overlap is chosen.
	 *
	 * @param surfaces  all surfaces which might be chosen. Only faces which are not vertical or upside-down are used.
	 * @return  one choice for each claim, in the same order as the claims
	 */
	public static List<Choice> chooseSurfaces(List<SurfaceClaim> claims, Collection<AttachmentSurface> surfaces) {
		SurfaceLookup lookup = new SurfaceLookup(surfaces, claims);
		return claims.stream().map(claim -> choose(claim, claim.getRawFootprint(), lookup, Set.of())).toList();
	}

	/**
	 * @param part              the part of the claim's raw footprint to choose a surface for
	 * @param excludedSurfaces  surfaces which must not be chosen
	 */
	private static Choice choose(SurfaceClaim claim, PolygonShapeXZ part, SurfaceLookup lookup,
			Set<AttachmentSurface> excludedSurfaces) {

		Geometry footprint = toJTS(part);

		for (String surfaceType : claim.getCompatibleSurfaceTypes()) {

			if (GROUND_SURFACE_TYPE.equals(surfaceType)) {
				return new Choice(surfaceType, null);
			}

			AttachmentSurface bestSurface = null;
			double bestOverlap = MIN_OVERLAP_AREA;

			for (AttachmentSurface surface : lookup.candidates(part, surfaceType)) {
				if (excludedSurfaces.contains(surface)) continue;
				double overlap = lookup.overlapArea(surface, footprint);
				if (overlap > bestOverlap) {
					bestSurface = surface;
					bestOverlap = overlap;
				}
			}

			if (bestSurface != null) {
				return new Choice(surfaceType, bestSurface);
			}

		}

		return new Choice(null, null);

	}

	/** finds surfaces near a claim and calculates the overlap with their XZ projection */
	private static class SurfaceLookup {

		/** all surfaces with suitable faces, in their original order */
		private final List<AttachmentSurface> surfaces;
		private final @Nullable IndexGrid<AttachmentSurface> index;

		/** XZ projections of the suitable faces of each surface, calculated when needed */
		private final Map<AttachmentSurface, List<Polygon>> facesXZ = new IdentityHashMap<>();

		/** union of {@link #facesXZ} for each surface, calculated when needed */
		private final Map<AttachmentSurface, Geometry> unionXZ = new IdentityHashMap<>();

		SurfaceLookup(Collection<AttachmentSurface> allSurfaces, List<SurfaceClaim> claims) {

			surfaces = allSurfaces.stream()
					.filter(s -> s.getFaces().stream().anyMatch(SurfaceLookup::isSuitableFace))
					.toList();

			if (surfaces.isEmpty() || claims.isEmpty()) {
				index = null;
			} else {
				List<BoundedObject> boundedObjects = new ArrayList<>(surfaces);
				claims.forEach(c -> boundedObjects.add(c.getRawFootprint()));
				index = new IndexGrid<>(bboxUnion(boundedObjects).pad(1), 100.0, 100.0);
				surfaces.forEach(index::insert);
			}

		}

		/** returns the surfaces of the given type which might overlap the polygon, in their original order */
		List<AttachmentSurface> candidates(PolygonShapeXZ polygon, String surfaceType) {

			if (index == null) return List.of();

			Set<AttachmentSurface> nearby = Collections.newSetFromMap(new IdentityHashMap<>());
			index.probe(polygon).forEach(nearby::add);

			return surfaces.stream()
					.filter(nearby::contains)
					.filter(s -> s.getTypes().contains(surfaceType))
					.toList();

		}

		double overlapArea(AttachmentSurface surface, Geometry footprint) {
			double area = 0;
			for (Polygon face : facesXZ.computeIfAbsent(surface, SurfaceLookup::projectFaces)) {
				if (face.getEnvelopeInternal().intersects(footprint.getEnvelopeInternal())) {
					try {
						area += face.intersection(footprint).getArea();
					} catch (TopologyException e) {
						// skip faces with invalid geometry, e.g. degenerate triangles
					}
				}
			}
			return area;
		}

		/**
		 * returns the parts of a polygon which are outside the surface's XZ projection,
		 * omitting those narrower than {@link #MIN_OUTSIDE_PART_WIDTH}
		 *
		 * @param claim  the claim the polygon is part of, used for error reporting
		 */
		List<PolygonShapeXZ> partsOutside(AttachmentSurface surface, PolygonShapeXZ polygon, SurfaceClaim claim) {

			Geometry surfaceXZ = unionXZ.computeIfAbsent(surface, s -> UnaryUnionOp.union(
					facesXZ.computeIfAbsent(s, SurfaceLookup::projectFaces).stream().map(f -> (Geometry) f).toList()));

			if (surfaceXZ == null) return List.of();

			try {
				Geometry footprint = toJTS(polygon);
				if (surfaceXZ.covers(footprint)) return List.of();
				return polygonsFromJTS(footprint.difference(surfaceXZ)).stream()
						.filter(p -> !toJTS(p).buffer(-MIN_OUTSIDE_PART_WIDTH / 2).isEmpty())
						.map(p -> (PolygonShapeXZ) p)
						.toList();
			} catch (TopologyException e) {
				ConversionLog.error("Could not find the parts of a claim outside its surface", e, claim.getOwner());
				return List.of();
			}

		}

		private static List<Polygon> projectFaces(AttachmentSurface surface) {
			List<Polygon> result = new ArrayList<>();
			for (FlatSimplePolygonShapeXYZ face : surface.getFaces()) {
				if (isSuitableFace(face)) {
					Coordinate[] coords = face.vertices().stream()
							.map(v -> toJTS(v.xz()))
							.toArray(Coordinate[]::new);
					result.add(GF.createPolygon(coords));
				}
			}
			return result;
		}

		private static boolean isSuitableFace(FlatSimplePolygonShapeXYZ face) {
			VectorXYZ normal = face.getNormal();
			return normal.y > MIN_NORMAL_Y;
		}

	}

}
