package org.osm2world.math.algorithms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.osm2world.test.TestUtil.assertAlmostEquals;

import java.util.List;

import org.junit.Test;
import org.osm2world.math.VectorXYZ;
import org.osm2world.math.VectorXZ;
import org.osm2world.math.shapes.LineXZ;
import org.osm2world.math.shapes.TriangleXYZ;

public class TriangleSurfaceUtilTest {

	/** a square from (0,0) to (10,10), split along the diagonal, with a peak at (10,10) */
	private static final List<TriangleXYZ> SURFACE = List.of(
			new TriangleXYZ(new VectorXYZ(0, 0, 0), new VectorXYZ(10, 0, 0), new VectorXYZ(10, 5, 10)),
			new TriangleXYZ(new VectorXYZ(0, 0, 0), new VectorXYZ(10, 5, 10), new VectorXYZ(0, 0, 10)));

	@Test
	public void testHeightAt() {
		assertEquals(0, TriangleSurfaceUtil.heightAt(SURFACE, new VectorXZ(5, 0)), 1e-9);
		assertEquals(2.5, TriangleSurfaceUtil.heightAt(SURFACE, new VectorXZ(5, 5)), 1e-9);
		assertEquals(5, TriangleSurfaceUtil.heightAt(SURFACE, new VectorXZ(10, 10)), 1e-9);
		// slightly outside: uses the closest point on the surface
		assertEquals(0, TriangleSurfaceUtil.heightAt(SURFACE, new VectorXZ(5, -0.0001)), 1e-3);
	}

	@Test
	public void testHeightAtFarOutside() {
		// the closest triangle's plane would be at -5 here, but the closest point on its edges is at 0
		assertEquals(0, TriangleSurfaceUtil.heightAt(SURFACE, new VectorXZ(5, -10)), 1e-9);
		// beyond a vertex, the vertex's elevation is used
		assertEquals(5, TriangleSurfaceUtil.heightAt(SURFACE, new VectorXZ(20, 20)), 1e-9);
	}

	@Test
	public void testHeightAtIgnoresDegenerateTriangles() {
		// a triangle which is vertical (a line in the XZ plane) must not produce NaN
		var surface = List.of(
				new TriangleXYZ(new VectorXYZ(0, 0, 0), new VectorXYZ(10, 0, 0), new VectorXYZ(10, 100, 0)),
				SURFACE.get(0));
		assertEquals(0, TriangleSurfaceUtil.heightAt(surface, new VectorXZ(5, 0)), 1e-9);
	}

	@Test
	public void testDrape() {

		// a line crossing the diagonal edge at (5, 5)
		List<VectorXYZ> result = TriangleSurfaceUtil.drape(SURFACE, List.of(new VectorXZ(0, 10), new VectorXZ(10, 0)));

		assertEquals(3, result.size());
		assertEquals(new VectorXZ(0, 10), result.get(0).xz());
		assertAlmostEquals(5, 5, result.get(1).xz());
		assertEquals(new VectorXZ(10, 0), result.get(2).xz());

		for (VectorXYZ v : result) {
			assertEquals(TriangleSurfaceUtil.heightAt(SURFACE, v.xz()), v.y, 1e-9);
		}

	}

	@Test
	public void testSplit() {

		var line = new LineXZ(new VectorXZ(3, 0), new VectorXZ(3, 10));
		TriangleSurfaceUtil.SplitResult result = TriangleSurfaceUtil.split(SURFACE, line);

		assertEquals(30, areaXZ(result.left()), 1e-6);
		assertEquals(70, areaXZ(result.right()), 1e-6);

		for (TriangleXYZ t : result.left()) {
			assertTrue(t.verticesNoDup().stream().allMatch(v -> v.x < 3 + 1e-6));
		}
		for (TriangleXYZ t : result.right()) {
			assertTrue(t.verticesNoDup().stream().allMatch(v -> v.x > 3 - 1e-6));
		}

		/* the shape of the surface doesn't change */

		for (List<TriangleXYZ> triangles : List.of(result.left(), result.right())) {
			for (TriangleXYZ t : triangles) {
				assertEquals(SURFACE.get(0).getNormal().y > 0, t.getNormal().y > 0);
				for (VectorXYZ v : t.verticesNoDup()) {
					assertEquals(TriangleSurfaceUtil.heightAt(SURFACE, v.xz()), v.y, 1e-6);
				}
			}
		}

		/* reversing the line's direction swaps the sides */

		var reverseResult = TriangleSurfaceUtil.split(SURFACE, new LineXZ(line.p2(), line.p1()));

		assertEquals(70, areaXZ(reverseResult.left()), 1e-6);
		assertEquals(30, areaXZ(reverseResult.right()), 1e-6);

	}

	@Test
	public void testSplitOutside() {

		var line = new LineXZ(new VectorXZ(-5, 0), new VectorXZ(-5, 10));
		TriangleSurfaceUtil.SplitResult result = TriangleSurfaceUtil.split(SURFACE, line);

		assertEquals(List.of(), result.left());
		assertEquals(SURFACE, result.right());

	}

	private static double areaXZ(List<TriangleXYZ> triangles) {
		return triangles.stream().mapToDouble(t -> t.xz().getArea()).sum();
	}

}
