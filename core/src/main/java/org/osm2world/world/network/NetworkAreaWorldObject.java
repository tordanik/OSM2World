package org.osm2world.world.network;

import java.util.List;

import org.osm2world.map_data.data.MapArea;
import org.osm2world.world.data.SurfaceAreaWorldObject;
import org.osm2world.world.surfaces.SurfaceClaim;

public abstract class NetworkAreaWorldObject extends SurfaceAreaWorldObject {

	public NetworkAreaWorldObject(MapArea area) {
		super(area);
	}

	@Override
	protected List<SurfaceClaim> createSurfaceClaims() {
		return createOutlineClaims(Integer.MAX_VALUE);
	}

}
