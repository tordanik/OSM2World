package org.osm2world.viewer.view.debug;

import static org.osm2world.math.VectorXZ.listXYZ;
import static org.osm2world.util.FaultTolerantIterationUtil.forEach;

import org.osm2world.math.shapes.SimplePolygonShapeXZ;
import org.osm2world.output.jogl.JOGLOutput;
import org.osm2world.scene.color.Color;
import org.osm2world.world.connectors.GroundState;
import org.osm2world.world.data.AreaWorldObject;
import org.osm2world.world.data.WaySegmentWorldObject;
import org.osm2world.world.surfaces.SurfaceClaim;

public class SurfaceClaimDebugView extends StaticDebugView {

	private static final Color NODE_BOUNDARY_COLOR = Color.YELLOW;
	private static final Color WAY_BOUNDARY_COLOR = Color.GREEN;
	private static final Color AREA_BOUNDARY_COLOR = new Color(0.65f, 0.65f, 1);

	public SurfaceClaimDebugView() {
		super("Surface claims", "draws surface claims defined by world objects");
	}

	@Override
	public void fillOutput(JOGLOutput output) {

		forEach(scene.getWorldObjects(), o -> {

			if (o.getGroundState() == GroundState.ON) {

				Color color = NODE_BOUNDARY_COLOR;

				if (o instanceof WaySegmentWorldObject) {
					color = WAY_BOUNDARY_COLOR;
				} else if (o instanceof AreaWorldObject) {
					color = AREA_BOUNDARY_COLOR;
				}

				for (SurfaceClaim s : o.getSurfaceClaims()) {
					for (SimplePolygonShapeXZ ring : s.getRawFootprint().getRings()) {
						output.drawLineLoop(color, 1, listXYZ(ring.vertices(), 0));
					}
				}

			}

		});

	}

}
