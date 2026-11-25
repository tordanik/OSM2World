package org.osm2world.world.modules.common;

import static java.lang.Math.toRadians;
import static java.util.Arrays.asList;
import static java.util.stream.Collectors.toList;
import static org.osm2world.math.algorithms.GeometryUtil.triangleVertexListFromTriangleStrip;
import static org.osm2world.math.algorithms.TriangulationUtil.triangulate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;

import javax.annotation.Nonnull;

import org.osm2world.math.VectorXYZ;
import org.osm2world.math.VectorXZ;
import org.osm2world.math.algorithms.GeometryUtil;
import org.osm2world.math.shapes.*;
import org.osm2world.util.exception.InvalidGeometryException;
import org.osm2world.world.creation.WorldModule;
import org.osm2world.world.data.WorldObject;

/**
 * offers some geometry-related utility functions for {@link WorldModule}s
 */
public final class WorldModuleGeometryUtil {

	private WorldModuleGeometryUtil() { }

	/**
	 * creates the vectors for a vertical triangle strip
	 * at a given elevation above a line of points
	 */
	public static final List<VectorXYZ> createVerticalTriangleStrip(
			List<? extends VectorXYZ> baseLine, double stripLowerYBound, double stripUpperYBound) {

		VectorXYZ[] result = new VectorXYZ[baseLine.size() * 2];

		for (int i = 0; i < baseLine.size(); i++) {

			VectorXYZ basePos = baseLine.get(i);

			result[i*2] = new VectorXYZ(
					basePos.getX(),
					basePos.getY() + stripLowerYBound,
					basePos.getZ());

			result[i*2+1] = new VectorXYZ(
					basePos.getX(),
					basePos.getY() + stripUpperYBound,
					basePos.getZ());

		}

		return asList(result);

	}

	/**
	 * creates a triangle strip between two outlines with identical number of vectors
	 * @param <V>  the vector type, e.g. {@link VectorXYZ}
	 */
	public static final <V> List<V> createTriangleStripBetween(
			List<V> leftOutline, List<V> rightOutline) {

		assert leftOutline.size() == rightOutline.size();

		@SuppressWarnings("unchecked")
		V[] vs = (V[])new Object[leftOutline.size() * 2];

		for (int i = 0; i < leftOutline.size(); i++) {
			vs[i*2] = leftOutline.get(i);
			vs[i*2+1] = rightOutline.get(i);
		}

		return asList(vs);

	}

	/**
	 * {@link VectorXZ} version of {@link #createLineBetween(List, List, double)}
	 */
	@Nonnull
	public static List<VectorXZ> createLineBetweenXZ(List<VectorXZ> left, List<VectorXZ> right, double ratio) {
		assert left.size() == right.size();
		List<VectorXZ> line = new ArrayList<>(left.size());
		for (int i = 0; i < left.size(); i++) {
			line.add(left.get(i).mult(1 - ratio).add(right.get(i).mult(ratio)));
		}
		return line;
	}

	/**
	 * @param ratio  0 is at left outline, 1 at right outline
	 */
	public static List<VectorXYZ> createLineBetween(List<VectorXYZ> left, List<VectorXYZ> right, double ratio) {
		assert left.size() == right.size();
		List<VectorXYZ> result = new ArrayList<>(left.size());
		for (int i = 0; i < left.size(); i++) {
			result.add(GeometryUtil.interpolateBetween(left.get(i), right.get(i), ratio));
		}
		return result;
	}

	/**
	 * creates an rotated version of a list of vectors
	 * by rotating them by the given angle around the parallel of the x axis
	 * defined by the given Y and Z coordinates
	 *
	 * @param angle  rotation angle in degrees
	 */
	public static final List<VectorXYZ> rotateShapeX(List<VectorXYZ> shape,
			double angle, double posY, double posZ) {

		VectorXYZ[] result = new VectorXYZ[shape.size()];

		for (int i = 0; i < shape.size(); ++i) {
			result[i] = shape.get(i).add(0f, -posY, -posZ);
			result[i] = result[i].rotateX(toRadians(angle));
			result[i] = result[i].add(0f, posY, posZ);
		}

		return asList(result);

	}

	/**
	 * moves a shape that was defined at the origin to a new position.
	 *
	 * For reference: The identity transformation is obtained by setting center
	 * to {@link VectorXYZ#NULL_VECTOR}, forward to {@link VectorXYZ#Z_UNIT},
	 * and up to {@link VectorXYZ#Y_UNIT}.
	 *
	 * @param center   new center coordinate
	 * @param forward  new forward direction (unit vector)
	 * @param up       new up direction (unit vector)
	 * @return         list of 3d vectors; same length as shape
	 */
	public static final List<VectorXYZ> transformShape(List<VectorXYZ> shape,
			VectorXYZ center, VectorXYZ forward, VectorXYZ up) {

		VectorXYZ[] result = new VectorXYZ[shape.size()];

		VectorXYZ right = up.cross(forward).normalize();

		final double[][] m = { //rotation matrix
				{right.x,   right.y,   right.z},
				{up.x,      up.y,      up.z},
				{forward.x, forward.y, forward.z}
		};

		for (int i = 0; i < shape.size(); i++) {

			VectorXYZ v = shape.get(i);

			v = new VectorXYZ(
					m[0][0] * v.x + m[1][0] * v.y + m[2][0] * v.z,
					m[0][1] * v.x + m[1][1] * v.y + m[2][1] * v.z,
					m[0][2] * v.x + m[1][2] * v.y + m[2][2] * v.z
					);

			v = v.add(center);

			result[i] = v;

		}

		return asList(result);

	}


	/**
	 * removes positions from a collection if they are on the area
	 * which is already covered by some {@link WorldObject}'s outline.
	 *
	 * This can be used to avoid placing trees, bridge pillars
	 * and other randomly distributed features on roads, rails
	 * or other similar places where they don't belong.
	 */
	public static final void filterWorldObjectCollisions(
			Collection<VectorXZ> positions,
			Collection<WorldObject> avoidedObjects) {

		//TODO: add support for avoiding a radius around the position, too.
		//this is easily possible once "inflating"/"shrinking" polygons is supported [would also be useful for water bodies etc.]

		/*
		 * prepare filter polygons.
		 * It improves performance to construct the outline polygons only once
		 * instead of doing this within the loop iterating over positions.
		 */

		List<PolygonShapeXZ> filterPolygons = new ArrayList<>();

		for (WorldObject avoidedObject : avoidedObjects) {
			try {
				PolygonShapeXZ outlinePolygonXZ = avoidedObject.getOutlinePolygonXZ();
				if (outlinePolygonXZ != null) {
					filterPolygons.add(outlinePolygonXZ);
				}
			} catch (InvalidGeometryException e) {
				//ignore this outline
			}
		}

		/* perform filtering of positions */

		List<AxisAlignedRectangleXZ> filterPolygonBbox = filterPolygons.stream().map(p -> p.boundingBox()).collect(toList());

		Iterator<VectorXZ> positionIterator = positions.iterator();

		while (positionIterator.hasNext()) {

			VectorXZ pos = positionIterator.next();

			for (int i = 0; i < filterPolygons.size(); i++) {
				if (filterPolygonBbox.get(i).contains(pos)
						&& filterPolygons.get(i).contains(pos)) {
					positionIterator.remove();
					break;
				}
			}

		}

	}

	/** triangulates the area between two lines with the same number of vectors. Omits degenerate triangles. */
	public static List<TriangleXYZ> triangulateBetween(List<VectorXYZ> left, List<VectorXYZ> right) {

		List<VectorXYZ> vs = triangleVertexListFromTriangleStrip(createTriangleStripBetween(left, right));

		List<TriangleXYZ> result = new ArrayList<>(vs.size() / 3);
		for (int i = 0; i + 2 < vs.size(); i += 3) {
			VectorXYZ v1 = vs.get(i), v2 = vs.get(i + 1), v3 = vs.get(i + 2);
			if (TriangleXYZ.getArea(v1, v2, v3) >= 1e-5) {
				result.add(new TriangleXYZ(v1, v2, v3));
			}
		}

		return result;

	}

	public static final Collection<TriangleXZ> triangulateAreaBetween(PolygonShapeXZ large, List<? extends PolygonShapeXZ> small) {

		List<TriangleXZ> result = new ArrayList<>();

		// to get the area between the two polygons:
		// - subtract small's outers and large's inners from large's outer
		// - subtract large's inners from small's inner's

		{
			List<SimplePolygonShapeXZ> smallOuters = small.stream().map(p -> p.getOuter()).collect(toList());
			List<SimplePolygonShapeXZ> holes = new ArrayList<>(large.getHoles());
			holes.addAll(smallOuters);
			result.addAll(triangulate(large.getOuter(), holes));
		} {
			List<SimplePolygonShapeXZ> smallInners = small.stream().flatMap(p -> p.getHoles().stream()).collect(toList());
			for (SimplePolygonShapeXZ smallInner : smallInners) {
				List<SimplePolygonShapeXZ> holes = large.getHoles().stream().filter(p -> smallInner.contains(p)).collect(toList());
				result.addAll(triangulate(smallInner, holes));
			}
		}

		return result;

	}

}
