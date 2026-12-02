package org.osm2world.world.data;

import java.util.List;

import javax.annotation.Nonnull;

import org.osm2world.map_data.data.MapArea;
import org.osm2world.math.BoundedObject;
import org.osm2world.math.algorithms.TriangulationUtil;
import org.osm2world.math.shapes.AxisAlignedRectangleXZ;
import org.osm2world.math.shapes.PolygonWithHolesXZ;
import org.osm2world.math.shapes.TriangleXZ;
import org.osm2world.world.connectors.Connector;
import org.osm2world.world.connectors.GroundState;

/**
 * implementation of {@link AreaWorldObject} that offers some basic features:
 * <ul><li> providing the object outline based on the {@link MapArea}
 * </li><li> providing bounding geometry for intersection tests
 * </li><li> calculating a triangulation of the surface for rendering
 * </ul>
 */
public abstract class AbstractAreaWorldObject implements AreaWorldObject, BoundedObject {

	protected final MapArea area;

	private PolygonWithHolesXZ outlinePolygonXZ;

	public AbstractAreaWorldObject(MapArea area) {
		this.area = area;
	}

	@Override
	public GroundState getGroundState() {
		return GroundState.ON;
	}

	@Override
	public Iterable<Connector> getConnectors() {
		return List.of();
	}

	@Override
	public @Nonnull PolygonWithHolesXZ getOutlinePolygonXZ() {
		// cache the otherwise unchanged result
		if (outlinePolygonXZ == null) {
			this.outlinePolygonXZ = (PolygonWithHolesXZ) AreaWorldObject.super.getOutlinePolygonXZ();
		}
		return outlinePolygonXZ;
	}

	@Override
	public AxisAlignedRectangleXZ boundingBox() {
		return area.getOuterPolygon().boundingBox();
	}

	@Override
	public final MapArea getPrimaryMapElement() {
		return area;
	}

	/**
	 * decompose this area into counterclockwise triangles.
	 */
	protected List<TriangleXZ> getTriangulationXZ() {
		return TriangulationUtil.triangulate(getOutlinePolygonXZ());
	}

	@Override
	public String toString() {
		return this.getClass().getSimpleName() + "(" + area + ")";
	}

}
