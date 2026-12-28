package org.osm2world.world.modules.building.indoor;

import static java.util.Collections.emptyList;
import static java.util.Collections.singleton;
import static org.osm2world.scene.texcoord.NamedTexCoordFunction.GLOBAL_X_Z;
import static org.osm2world.scene.texcoord.TexCoordUtil.triangleTexCoordLists;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.osm2world.math.algorithms.CAGUtil;
import org.osm2world.math.shapes.PolygonShapeXZ;
import org.osm2world.math.shapes.PolygonWithHolesXZ;
import org.osm2world.math.shapes.TriangleXYZ;
import org.osm2world.scene.material.Material;
import org.osm2world.world.attachment.AttachmentConnector;
import org.osm2world.world.attachment.AttachmentSurface;
import org.osm2world.world.data.ProceduralWorldObject;
import org.osm2world.world.modules.building.BuildingPart;

public class IndoorFloor {

    private final BuildingPart buildingPart;
    private final Material material;
    private final PolygonWithHolesXZ polygon;
    private final double floorHeight;
	final int level;
    private final Ceiling ceiling;

    private AttachmentSurface attachmentSurface;

    IndoorFloor(BuildingPart buildingPart, Material material, PolygonWithHolesXZ polygon, double floorHeightAboveBase, int level) {
        this.buildingPart = buildingPart;
        this.material = material;
        this.polygon = polygon;
        this.floorHeight = floorHeightAboveBase;
        this.level = level;
        this.ceiling = new Ceiling(buildingPart, material, polygon, floorHeightAboveBase, level - 1);
    }

    public Collection<AttachmentSurface> getAttachmentSurfaces() {

        if (polygon == null) {
            return emptyList();
        }

        if (attachmentSurface == null) {
			List<TriangleXYZ> triangles = triangulateFloorPolygons(singleton(polygon));
			attachmentSurface = new AttachmentSurface(List.of("floor" + this.level), buildingPart, triangles);
        }

		return List.of(attachmentSurface);

    }

    void renderTo(ProceduralWorldObject.Target target) {

		if (level != buildingPart.levelStructure.levels.get(0).level) {
            ceiling.renderTo(target);
        }

		buildingPart.getBuilding().setLevelMetadataToTarget(target, List.of(level),
				buildingPart.getPrimaryMapElement());

		if (polygon != null) {

    		/* subtract attached areas from the floor polygon */

    		List<PolygonShapeXZ> subtractPolys = new ArrayList<>();

    		if (attachmentSurface != null) {
    			for (AttachmentConnector connector : attachmentSurface.getAttachedConnectors()) {
					if (connector.object != null) {
    					subtractPolys.addAll(connector.object.getRawGroundFootprint());
    				}
    			}
    		}

    		Collection<? extends PolygonShapeXZ> polygons;

    		if (subtractPolys.isEmpty()) {
    			polygons = singleton(polygon);
    		} else {
    			subtractPolys.addAll(polygon.getHoles());
    			polygons = CAGUtil.subtractPolygons(polygon.getOuter(), subtractPolys);
    		}

    		/* triangulate and render the (remaining) floor polygons */

    		List<TriangleXYZ> trianglesXYZ = triangulateFloorPolygons(polygons);

            target.drawTriangles(material, trianglesXYZ,
                    triangleTexCoordLists(trianglesXYZ, material, GLOBAL_X_Z));

        }

		target.setCurrentMetadata(null, null);

    }

	private List<TriangleXYZ> triangulateFloorPolygons(Collection<? extends PolygonShapeXZ> polygons) {
		double floorEle = buildingPart.getBuilding().getGroundLevelEle() + floorHeight + 0.0001;
		return polygons.stream()
				.flatMap(p -> p.getTriangulation().stream())
				.map(t -> t.makeCounterclockwise().xyz(floorEle))
				.toList();
	}

}
