package org.osm2world.math.algorithms;

import static org.osm2world.math.algorithms.GeometryUtil.getTrueLineSegmentIntersection;
import static org.osm2world.math.algorithms.GeometryUtil.isRightOf;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

import org.osm2world.math.VectorXYZ;
import org.osm2world.math.VectorXZ;
import org.osm2world.math.shapes.LineSegmentXZ;
import org.osm2world.math.shapes.LineXZ;
import org.osm2world.math.shapes.TriangleXYZ;

/**
 * utility class for working with surfaces made of triangles, such as the terrain or a bridge deck
 */
public final class TriangleSurfaceUtil {

	/** points closer than this to each other are merged when draping a line */
	private static final double MIN_POINT_DISTANCE = 1e-4;

	private TriangleSurfaceUtil() {}

	/**
	 * returns the elevation of the surface at a point, interpolated on the triangle which contains it.
	 * If the point is outside the surface (e.g. due to rounding), the closest point on a triangle edge is used.
	 *
	 * @param surface  triangles which don't overlap in the XZ plane, must not be empty
	 *
	 * @author Claude Opus 5.5
	 */
	public static double heightAt(Collection<TriangleXYZ> surface, VectorXZ p) {

		double minDistance = Double.POSITIVE_INFINITY;
		double closestEle = Double.NaN;

		for (TriangleXYZ t : surface) {

			VectorXYZ v1 = t.v1, v2 = t.v2, v3 = t.v3;

			/* use the triangle if it contains the point (skipping triangles with zero area in the XZ plane) */

			double denom = (v2.z - v3.z) * (v1.x - v3.x) + (v3.x - v2.x) * (v1.z - v3.z);

			if (denom != 0) {
				double w1 = ((v2.z - v3.z) * (p.x - v3.x) + (v3.x - v2.x) * (p.z - v3.z)) / denom;
				double w2 = ((v3.z - v1.z) * (p.x - v3.x) + (v1.x - v3.x) * (p.z - v3.z)) / denom;
				double w3 = 1 - w1 - w2;
				if (w1 >= 0 && w2 >= 0 && w3 >= 0) {
					return w1 * v1.y + w2 * v2.y + w3 * v3.y;
				}
			}

			/* otherwise, remember the closest point on the triangle's edges */

			VectorXYZ[] vs = {v1, v2, v3};

			for (int i = 0; i < 3; i++) {
				VectorXYZ a = vs[i], b = vs[(i + 1) % 3];
				VectorXZ aXZ = a.xz();
				VectorXZ ab = b.xz().subtract(aXZ);
				double lengthSquared = ab.lengthSquared();
				double s = lengthSquared == 0 ? 0
						: Math.max(0, Math.min(1, p.subtract(aXZ).dot(ab) / lengthSquared));
				double distance = p.distanceTo(aXZ.add(ab.mult(s)));
				if (distance < minDistance) {
					minDistance = distance;
					closestEle = a.y + s * (b.y - a.y);
				}
			}

		}

		if (Double.isNaN(closestEle)) {
			throw new IllegalArgumentException("empty surface");
		}

		return closestEle;

	}

	/**
	 * places a line onto the surface. Vertices are added wherever the line crosses an edge of the surface's triangles,
	 * so the result follows the surface exactly.
	 *
	 * @param surface  triangles which don't overlap in the XZ plane, must not be empty
	 * @param line     the line's vertices in the XZ plane
	 *
	 * @author Claude Opus 5.5
	 */
	public static List<VectorXYZ> drape(Collection<TriangleXYZ> surface, List<VectorXZ> line) {

		List<LineSegmentXZ> edges = new ArrayList<>(surface.size() * 3);
		for (TriangleXYZ t : surface) {
			edges.addAll(t.xz().getSegments());
		}

		List<VectorXZ> points = new ArrayList<>();

		for (int i = 0; i + 1 < line.size(); i++) {

			VectorXZ a = line.get(i);
			VectorXZ b = line.get(i + 1);

			/* find the points where the line segment crosses edges of the surface */

			List<VectorXZ> segmentPoints = new ArrayList<>();
			segmentPoints.add(a);

			for (LineSegmentXZ edge : edges) {
				VectorXZ intersection = getTrueLineSegmentIntersection(a, b, edge.p1, edge.p2);
				if (intersection != null) {
					segmentPoints.add(intersection);
				}
			}

			segmentPoints.sort(Comparator.comparingDouble(p -> p.distanceTo(a)));

			for (VectorXZ p : segmentPoints) {
				if (points.isEmpty() || points.get(points.size() - 1).distanceTo(p) > MIN_POINT_DISTANCE) {
					points.add(p);
				}
			}

		}

		VectorXZ end = line.get(line.size() - 1);
		if (points.isEmpty() || points.get(points.size() - 1).distanceTo(end) > MIN_POINT_DISTANCE) {
			points.add(end);
		}

		return points.stream().map(p -> p.xyz(heightAt(surface, p))).toList();

	}

	/**
	 * the result of splitting a surface along a line, see {@link #split(Collection, LineXZ)}
	 *
	 * @param left   triangles to the left of the line
	 * @param right  triangles to the right of the line
	 */
	public record SplitResult(List<TriangleXYZ> left, List<TriangleXYZ> right) {}

	/**
	 * splits a surface along an infinite line. Triangles which cross the line are divided into multiple triangles.
	 *
	 * @return  the triangles on both sides of the line, each list can be empty
	 */
	public static SplitResult split(Collection<TriangleXYZ> surface, LineXZ line) {

		List<TriangleXYZ> left = new ArrayList<>();
		List<TriangleXYZ> right = new ArrayList<>();

		for (TriangleXYZ triangle : surface) {
			for (TriangleXYZ piece : triangle.split(line)) {
				if (isRightOf(piece.getCenter().xz(), line.p1(), line.p2())) {
					right.add(piece);
				} else {
					left.add(piece);
				}
			}
		}

		return new SplitResult(left, right);

	}

}
