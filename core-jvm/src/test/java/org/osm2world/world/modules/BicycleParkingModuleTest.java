package org.osm2world.world.modules;

import static com.google.common.collect.Iterables.getOnlyElement;
import static org.junit.Assert.*;
import static org.osm2world.math.algorithms.GeometryUtil.closeLoop;

import java.io.IOException;
import java.util.List;

import org.junit.Test;
import org.osm2world.O2WTestConverter;
import org.osm2world.map_data.creation.MapDataBuilder;
import org.osm2world.map_data.data.MapNode;
import org.osm2world.map_data.data.TagSet;
import org.osm2world.math.VectorXZ;
import org.osm2world.math.shapes.PolygonShapeXZ;
import org.osm2world.math.shapes.TriangleXYZ;
import org.osm2world.scene.Scene;
import org.osm2world.world.modules.BicycleParkingModule.BicycleStandsArea;

public class BicycleParkingModuleTest {

	private static final TagSet STANDS = TagSet.of(
			"amenity", "bicycle_parking",
			"bicycle_parking", "stands");
	private static final TagSet STANDS_WITH_SURFACE = TagSet.of(
			"amenity", "bicycle_parking",
			"bicycle_parking", "stands",
			"surface", "asphalt");

	/** stands are not placed in the hole of a multipolygon */
	@Test
	public void testHole() throws IOException {

		for (TagSet tags : List.of(STANDS, STANDS_WITH_SURFACE)) {

			var builder = new MapDataBuilder();
			List<MapNode> outer = rectangle(builder, 0, 0, 20, 6);
			List<MapNode> inner = rectangle(builder, 5, 1, 10.2, 5);
			builder.createMultipolygonArea(outer, List.of(inner), tags);

			BicycleStandsArea stands = convert(builder);
			List<VectorXZ> positions = standPositions(stands);

			assertFalse(positions.isEmpty());
			assertTrue(positions.stream().allMatch(stands.getOutlinePolygonXZ()::contains));
			assertTrue(positions.stream().anyMatch(p -> p.x < 5));
			assertTrue(positions.stream().anyMatch(p -> p.x > 10.2));

		}

	}

	/** other objects reduce the surface, but not the number of stands */
	@Test
	public void testOverlap() throws IOException {

		for (TagSet tags : List.of(STANDS, STANDS_WITH_SURFACE)) {

			var builder = new MapDataBuilder();
			builder.createWayArea(rectangle(builder, 0, 0, 20, 6), tags);
			int expectedStands = standPositions(convert(builder)).size();

			builder = new MapDataBuilder();
			builder.createWayArea(rectangle(builder, 0, 0, 20, 6), tags);
			builder.createWay(List.of(builder.createNode(10, -20), builder.createNode(10, 20)),
					TagSet.of("highway", "footway"));
			BicycleStandsArea stands = convert(builder);

			assertEquals(expectedStands, standPositions(stands).size());

			if (tags == STANDS) {
				assertTrue(stands.buildMeshes().isEmpty());
			} else {
				double claimedArea = getOnlyElement(stands.getSurfaceClaims()).getFootprint().stream()
						.mapToDouble(PolygonShapeXZ::getArea).sum();
				double meshArea = getOnlyElement(stands.buildMeshes()).geometry.asTriangles().triangles.stream()
						.mapToDouble(TriangleXYZ::getArea).sum();
				assertTrue(claimedArea < 20 * 6 - 1);
				assertEquals(claimedArea, meshArea, 1e-2);
			}

		}

	}

	private static List<MapNode> rectangle(MapDataBuilder builder, double minX, double minZ, double maxX, double maxZ) {
		return closeLoop(
				builder.createNode(minX, minZ),
				builder.createNode(maxX, minZ),
				builder.createNode(maxX, maxZ),
				builder.createNode(minX, maxZ));
	}

	private static BicycleStandsArea convert(MapDataBuilder builder) throws IOException {
		Scene scene = new O2WTestConverter().convert(builder.build(), null);
		return getOnlyElement(scene.getWorldObjects(BicycleStandsArea.class));
	}

	private static List<VectorXZ> standPositions(BicycleStandsArea stands) {
		return stands.getSubModels().stream()
				.map(m -> m.params().position().xz())
				.toList();
	}

}
