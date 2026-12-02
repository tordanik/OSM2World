package org.osm2world.world.modules;

import static org.junit.Assert.assertEquals;
import static org.osm2world.world.modules.PoolModule.findWaterSlideChains;

import java.util.HashSet;
import java.util.List;

import org.junit.Test;
import org.osm2world.map_data.creation.MapDataBuilder;
import org.osm2world.map_data.data.MapNode;
import org.osm2world.map_data.data.MapWay;
import org.osm2world.map_data.data.TagSet;

public class PoolModuleTest {

	private static final TagSet SLIDE_TAGS = TagSet.of("attraction", "water_slide");

	@Test
	public void testFindWaterSlideChains_simpleChain() {

		var builder = new MapDataBuilder();
		MapNode n0 = builder.createNode(0, 0);
		MapNode n1 = builder.createNode(10, 0);
		MapNode n2 = builder.createNode(20, 0);
		MapNode n3 = builder.createNode(30, 0);

		MapWay wayA = builder.createWay(List.of(n0, n1), SLIDE_TAGS);
		MapWay wayB = builder.createWay(List.of(n1, n2), SLIDE_TAGS);
		MapWay wayC = builder.createWay(List.of(n2, n3), SLIDE_TAGS);

		List<List<MapWay>> result = findWaterSlideChains(List.of(wayC, wayA, wayB));

		assertEquals(List.of(List.of(wayA, wayB, wayC)), result);

	}

	@Test
	public void testFindWaterSlideChains_singleWays() {

		var builder = new MapDataBuilder();
		MapWay wayA = builder.createWay(List.of(builder.createNode(0, 0), builder.createNode(10, 0)), SLIDE_TAGS);
		MapWay wayB = builder.createWay(List.of(builder.createNode(0, 5), builder.createNode(10, 5)), SLIDE_TAGS);

		List<List<MapWay>> result = findWaterSlideChains(List.of(wayA, wayB));

		assertEquals(List.of(List.of(wayA), List.of(wayB)), result);

	}

	@Test
	public void testFindWaterSlideChains_branching() {

		var builder = new MapDataBuilder();
		MapNode n0 = builder.createNode(0, 0);
		MapNode n1 = builder.createNode(10, 0);
		MapNode n2 = builder.createNode(20, 0);
		MapNode n3 = builder.createNode(20, 10);

		MapWay wayA = builder.createWay(List.of(n0, n1), SLIDE_TAGS);
		MapWay wayB = builder.createWay(List.of(n1, n2), SLIDE_TAGS);
		MapWay wayC = builder.createWay(List.of(n1, n3), SLIDE_TAGS);

		List<List<MapWay>> result = findWaterSlideChains(List.of(wayA, wayB, wayC));

		assertEquals(3, result.size());
		assertEquals(new HashSet<>(List.of(List.of(wayA), List.of(wayB), List.of(wayC))), new HashSet<>(result));

	}

	@Test
	public void testFindWaterSlideChains_loop() {

		var builder = new MapDataBuilder();
		MapNode n0 = builder.createNode(0, 0);
		MapNode n1 = builder.createNode(10, 0);
		MapNode n2 = builder.createNode(10, 10);

		MapWay wayA = builder.createWay(List.of(n0, n1), SLIDE_TAGS);
		MapWay wayB = builder.createWay(List.of(n1, n2), SLIDE_TAGS);
		MapWay wayC = builder.createWay(List.of(n2, n0), SLIDE_TAGS);

		List<List<MapWay>> result = findWaterSlideChains(List.of(wayA, wayB, wayC));

		assertEquals(List.of(List.of(wayA, wayB, wayC)), result);

	}

}
