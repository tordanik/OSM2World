package org.osm2world.world.modules.building;

import static org.osm2world.world.data.ProceduralWorldObject.Target;

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import org.osm2world.math.algorithms.TriangulationUtil;
import org.osm2world.math.shapes.LineSegmentXZ;
import org.osm2world.math.shapes.PolygonWithHolesXZ;
import org.osm2world.math.shapes.TriangleXYZ;
import org.osm2world.math.shapes.TriangleXZ;
import org.osm2world.scene.material.Material;
import org.osm2world.scene.texcoord.GlobalXZTexCoordFunction;

/** the underside of a {@link BuildingPart} */
class BuildingBottom {

	private final BuildingPart buildingPart;
	private final Material material;
	private final PolygonWithHolesXZ polygon;
	private final double floorHeight;

	public BuildingBottom(BuildingPart buildingPart, Material material, PolygonWithHolesXZ polygon, double floorHeight) {
		this.buildingPart = buildingPart;
		this.material = material;
		this.polygon = polygon;
		this.floorHeight = floorHeight;
	}

	public void renderTo(Target target) {

		double floorEle = buildingPart.building.getGroundLevelEle() + floorHeight - 0.01;

		Collection<TriangleXZ> triangles = TriangulationUtil.triangulate(polygon);

		List<TriangleXYZ> trianglesXYZ = triangles.stream()
				.map(t -> t.makeClockwise().xyz(floorEle))
				.toList();

		var longestSegment = Collections.max(polygon.getOuter().getSegments(),
				Comparator.comparingDouble(LineSegmentXZ::getLength));
		var texCoordFunction = GlobalXZTexCoordFunction.alignedWith(polygon);

		target.drawTriangles(material, trianglesXYZ, texCoordFunction);

	}

}
