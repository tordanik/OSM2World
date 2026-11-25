package org.osm2world.world.surfaces;

import static org.junit.Assert.*;
import static org.osm2world.util.test.TestFileUtil.getTestFile;
import static org.osm2world.world.surfaces.SurfaceClaim.GROUND_SURFACE_TYPE;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.osm2world.O2WTestConverter;
import org.osm2world.conversion.ConversionLog;
import org.osm2world.conversion.ConversionLog.LogLevel;
import org.osm2world.map_data.data.MapElement;
import org.osm2world.osm.creation.OSMFileReader;
import org.osm2world.scene.Scene;
import org.osm2world.world.modules.BridgeModule.Bridge;
import org.osm2world.world.modules.building.BuildingPart;
import org.osm2world.world.surfaces.SurfaceClaim.Placement;

public class SurfaceAssignmentTest {

	private static final List<String> TEST_FILES = List.of(
			"bridge_humpback.osm",
			"bridge_humpback_connected.osm",
			"bridge_humpback_connected_water.osm",
			"overlap_rail_platform.osm",
			"overlap_road_landuse.osm",
			"overlap_road_landuse_sidewalks.osm",
			"overlap_rooftop_parking_helipad.osm",
			"overlap_rooftop_parking_overhang.osm",
			"overlap_surface_same_prio.osm"
	);

	@Test
	public void testGround() throws IOException {

		for (String testFile : List.of("overlap_road_landuse.osm", "overlap_road_landuse_sidewalks.osm")) {

			List<SurfaceClaim> claims = getAllClaims(convert(testFile));

			assertFalse(claims.isEmpty());
			for (SurfaceClaim claim : claims) {
				Placement placement = onlyPlacement(claim);
				assertTrue(claim.toString(), placement.isOnGround());
				assertNull(placement.getSurface());
			}

		}

	}

	@Test
	public void testRoof() throws IOException {

		Scene scene = convert("overlap_rooftop_parking_helipad.osm");

		for (String key : List.of("amenity", "aeroway")) {
			Placement placement = onlyPlacement(getOnlyClaim(scene, key));
			assertEquals("roof", placement.getSurfaceType());
			assertTrue(placement.getSurface().getWorldObject() instanceof BuildingPart);
			assertTrue(placement.getSurface().getPlacements().contains(placement));
		}

	}

	@Test
	public void testRoof_overhang() throws IOException {

		// the parking extends beyond the roof, but is still placed on it
		Placement placement = onlyPlacement(getOnlyClaim(convert("overlap_rooftop_parking_overhang.osm"), "amenity"));
		assertEquals("roof", placement.getSurfaceType());
		assertTrue(placement.getSurface().getWorldObject() instanceof BuildingPart);

	}

	@Test
	public void testBridge() throws IOException {

		Placement placement = onlyPlacement(getOnlyClaim(convert("bridge_humpback.osm"), "highway"));
		assertEquals("bridge-layer1", placement.getSurfaceType());
		assertTrue(placement.getSurface().getWorldObject() instanceof Bridge);
		assertEquals(List.of(placement), placement.getSurface().getPlacements());

	}

	@Test
	public void testBridge_connected() throws IOException {

		for (String testFile : List.of("bridge_humpback_connected.osm", "bridge_humpback_connected_water.osm")) {

			Scene scene = convert(testFile);

			int roadsOnBridge = 0;
			int roadsOnGround = 0;

			for (SurfaceClaim claim : getAllClaims(scene)) {
				MapElement element = claim.getOwner().getPrimaryMapElement();
				if (element == null || !element.getTags().containsKey("highway")) continue;
				Placement placement = onlyPlacement(claim);
				if (element.getTags().containsKey("bridge")) {
					assertEquals("bridge-layer1", placement.getSurfaceType());
					assertTrue(placement.getSurface().getWorldObject() instanceof Bridge);
					roadsOnBridge++;
				} else {
					assertTrue(claim.toString(), placement.isOnGround());
					roadsOnGround++;
				}
			}

			assertEquals(1, roadsOnBridge);
			assertEquals(2, roadsOnGround);

		}

	}

	/** checks that every claim in the test scenes has been placed on a compatible surface */
	@Test
	public void testAllClaimsAssigned() throws IOException {
		for (String testFile : TEST_FILES) {
			for (SurfaceClaim claim : getAllClaims(convert(testFile))) {
				assertTrue(testFile + ": " + claim, claim.isAssigned());
				assertTrue(testFile + ": " + claim, claim.isPlaced());
				for (Placement placement : claim.getPlacements()) {
					assertEquals(claim.toString(),
							GROUND_SURFACE_TYPE.equals(placement.getSurfaceType()), placement.getSurface() == null);
				}
			}
		}
	}

	private static Scene convert(String testFileName) throws IOException {

		ConversionLog.clear();

		Scene scene = new O2WTestConverter().convert(new OSMFileReader(getTestFile(testFileName)), null, null);

		for (ConversionLog.Entry entry : ConversionLog.getLog()) {
			if (entry.level() != LogLevel.WARNING) {
				fail(testFileName + ": " + entry);
			}
		}

		return scene;

	}

	private static Placement onlyPlacement(SurfaceClaim claim) {
		assertEquals(claim.toString(), 1, claim.getPlacements().size());
		return claim.getPlacements().get(0);
	}

	private static List<SurfaceClaim> getAllClaims(Scene scene) {
		List<SurfaceClaim> result = new ArrayList<>();
		scene.getWorldObjects().forEach(o -> result.addAll(o.getSurfaceClaims()));
		return result;
	}

	/** returns the only claim whose owner's primary element has a tag with the given key */
	private static SurfaceClaim getOnlyClaim(Scene scene, String key) {
		List<SurfaceClaim> result = getAllClaims(scene).stream()
				.filter(c -> c.getOwner().getPrimaryMapElement() != null)
				.filter(c -> c.getOwner().getPrimaryMapElement().getTags().containsKey(key))
				.toList();
		assertEquals("claims for key " + key + ": " + result, 1, result.size());
		return result.get(0);
	}

}
