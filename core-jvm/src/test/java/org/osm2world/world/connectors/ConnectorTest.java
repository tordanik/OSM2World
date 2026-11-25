package org.osm2world.world.connectors;

import static org.junit.Assert.*;

import java.util.Arrays;

import org.junit.Test;
import org.osm2world.math.VectorXZ;

public class ConnectorTest {

	private static Connector connector(VectorXZ pos, Object... references) {
		return Connector.withReferences(pos, Arrays.asList(references), GroundState.ON, null, null);
	}

	@Test
	public void testConnectsTo_sharedReference() {

		Object r1 = new Object(), r2 = new Object(), r3 = new Object();
		var pos = new VectorXZ(1, 2);

		assertTrue(connector(pos, r1, r2).connectsTo(connector(pos, r3, r2)));
		assertFalse(connector(pos, r1, r2).connectsTo(connector(pos, r3)));
		assertFalse(connector(pos).connectsTo(connector(pos)));
		assertFalse(connector(pos, r1).connectsTo(connector(new VectorXZ(1, 3), r1)));

	}

	@Test
	public void testConnectsTo_roundedPosition() {

		Object r = new Object();
		VectorXZ pos = new VectorXZ(1.23456789, -9.87654321);

		// a position rounded like a claim's footprint connects to the unrounded position it was derived from
		assertEquals(new VectorXZ(1.235, -9.877), Connector.roundPos(pos));
		assertTrue(connector(pos, r).connectsTo(connector(Connector.roundPos(pos), r)));

		assertFalse(connector(pos, r).connectsTo(connector(pos.add(new VectorXZ(0.002, 0)), r)));

	}

}
