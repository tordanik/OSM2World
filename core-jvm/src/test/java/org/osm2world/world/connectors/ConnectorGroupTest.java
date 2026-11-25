package org.osm2world.world.connectors;

import static org.junit.Assert.assertEquals;
import static org.osm2world.math.algorithms.GeometryUtil.closeLoop;

import java.util.List;

import org.junit.Test;
import org.osm2world.math.VectorXYZ;
import org.osm2world.math.VectorXZ;
import org.osm2world.math.shapes.PolygonWithHolesXYZ;
import org.osm2world.math.shapes.PolygonWithHolesXZ;
import org.osm2world.math.shapes.SimplePolygonXZ;

public class ConnectorGroupTest {

	@Test
	public void testGetPosXYZ_polygonWithHoles() {

		var outer = new SimplePolygonXZ(closeLoop(
				new VectorXZ(0, 0), new VectorXZ(10, 0), new VectorXZ(10, 10), new VectorXZ(0, 10)));
		var hole = new SimplePolygonXZ(closeLoop(
				new VectorXZ(4, 4), new VectorXZ(4, 6), new VectorXZ(6, 6), new VectorXZ(6, 4)));
		var polygon = new PolygonWithHolesXZ(outer, List.of(hole));

		var group = new ConnectorGroup();
		group.addConnectorsFor(polygon, null, GroundState.ON);
		group.forEach(c -> c.setPosXYZ(c.pos.xyz(c.pos.x + c.pos.z)));

		PolygonWithHolesXYZ result = group.getPosXYZ(polygon);

		assertEquals(outer.vertices(), xz(result.outer().vertices()));
		assertEquals(1, result.holes().size());
		assertEquals(hole.vertices(), xz(result.holes().get(0).vertices()));
		assertEquals(2, result.rings().size());
		assertEquals(10.0, result.holes().get(0).vertices().get(1).y, 1e-9);

	}

	private static List<VectorXZ> xz(List<VectorXYZ> vs) {
		return vs.stream().map(VectorXYZ::xz).toList();
	}

}
