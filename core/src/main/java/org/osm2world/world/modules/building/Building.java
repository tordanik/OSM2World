package org.osm2world.world.modules.building;

import static java.lang.Double.POSITIVE_INFINITY;
import static java.util.Arrays.asList;
import static org.osm2world.map_elevation.data.GroundState.ON;
import static org.osm2world.math.algorithms.CAGUtil.subtractPolygons;
import static org.osm2world.math.algorithms.GeometryUtil.roughlyContains;
import static org.osm2world.util.FaultTolerantIterationUtil.forEach;
import static org.osm2world.world.modules.building.BuildingPart.hasBuildingPartTags;

import java.util.*;

import javax.annotation.Nullable;

import org.osm2world.conversion.ConversionLog;
import org.osm2world.conversion.O2WConfig;
import org.osm2world.map_data.data.*;
import org.osm2world.map_data.data.MapRelation.Membership;
import org.osm2world.map_data.data.overlaps.MapOverlap;
import org.osm2world.map_elevation.creation.EleConstraintEnforcer;
import org.osm2world.map_elevation.data.EleConnector;
import org.osm2world.map_elevation.data.EleConnectorGroup;
import org.osm2world.map_elevation.data.GroundState;
import org.osm2world.math.shapes.LineSegmentXZ;
import org.osm2world.math.shapes.PolygonShapeXZ;
import org.osm2world.math.shapes.SimplePolygonXZ;
import org.osm2world.scene.mesh.LevelOfDetail;
import org.osm2world.world.attachment.AttachmentSurface;
import org.osm2world.world.data.AreaWorldObject;
import org.osm2world.world.data.CachingProceduralWorldObject;
import org.osm2world.world.modules.building.indoor.IndoorWall;

/**
 * a building. Rendering a building is implemented as rendering all of its {@link BuildingPart}s.
 */
public class Building extends CachingProceduralWorldObject implements AreaWorldObject {

	/** a {@link MapArea} or {@link MapMultipolygonRelation} (for a multipolygon with multiple outer rings) */
	private final MapRelationElement element;

	private final O2WConfig config;

	private final List<BuildingPart> parts = new ArrayList<>();

	private final EleConnectorGroup outlineConnectors;

	private Map<NodeWithLevelAndHeights, List<LineSegmentXZ>> wallNodePolygonSegments = new HashMap<>();

	public Building(MapRelationElement element, O2WConfig config) {

		this.element = element;
		this.config = config;

		Optional<MapRelation> buildingRelation = element.getMemberships().stream()
				.filter(it -> "outline".equals(it.getRole()))
				.map(Membership::getRelation)
				.filter(it -> it.getTags().contains("type", "building"))
				.findAny();

		List<MapArea> areas = element instanceof MapMultipolygonRelation r
				? r.getAreas() : List.of((MapArea) element);

		if (buildingRelation.isPresent()) {

			/* find building parts based on the relation */

			for (Membership member : buildingRelation.get().getMembers()) {
				if ("part".equals(member.getRole())) {
					if (!hasBuildingPartTags(member.getElement())) {
						ConversionLog.warn("'part' member isn't tagged as building part", member.getElement());
						if (config.strictMode()) continue;
					}
					if (member.getElement() instanceof MapArea area) {
						parts.add(BuildingPart.create(this, area, config));
					} else if (member.getElement() instanceof MapMultipolygonRelation mpRelation) {
						for (MapArea area : mpRelation.getAreas()) {
							parts.add(BuildingPart.create(this, area, config));
						}
					}
				}
			}

		} else {

			/* find building part areas geometrically contained within the building outline */

			for (MapArea area : areas) {
				forEach(area.getOverlaps(), (MapOverlap<?, ?> overlap) -> {
					MapElement other = overlap.getOther(area);
					if (other instanceof MapArea otherArea
							&& other.getTags().containsKey("building:part")) {

						if (otherArea.getMemberships().stream().anyMatch(m -> "part".equals(m.getRole())
								&& m.getRelation().getTags().contains("type", "building"))) {
							return; // belongs to another building's relation
						}

						if (roughlyContains(area.getPolygon(), otherArea.getPolygon())) {
							parts.add(BuildingPart.create(this, otherArea, config));
						}

					}
				});
			}

		}

		/* use the building itself as a part if no parts exist, or in certain cases of non-standard mapping */

		boolean useBuildingAsPart = parts.isEmpty();

		if (!config.strictMode()) {

			if (hasBuildingPartTags(element)) {
				// building is also tagged as a building part (non-standard mapping)
				useBuildingAsPart = true;
			}

			if (element instanceof MapArea area
					&& parts.stream().mapToDouble(p -> p.area.getPolygon().getArea()).sum() < 0.9 * area.getPolygon().getArea()) {
				var remainder = subtractPolygons(area.getPolygon(), parts.stream().map(p -> p.area.getPolygon()).toList());
				if (remainder.stream().mapToDouble(PolygonShapeXZ::getArea).sum() > 0.1 * area.getPolygon().getArea()) {
					// less than 90% of the building polygon is covered by building parts (non-standard mapping)
					useBuildingAsPart = true;
				}
			}

		}

		if (useBuildingAsPart) {
			areas.forEach(area -> parts.add(BuildingPart.create(this, area, config)));
		}

		/* create connectors along the outline.
		 * Because the ground around buildings is not necessarily plane,
		 * they aren't directly used for ele, but instead their minimum.
		 */

		outlineConnectors = new EleConnectorGroup();
		areas.forEach(area -> outlineConnectors.addConnectorsFor(area.getPolygon(), null, ON));

	}

	public List<BuildingPart> getParts() {
		return parts;
	}

	@Override
	public MapArea getPrimaryMapElement() {
		if (element instanceof MapArea a) {
			return a;
		} else if (element instanceof MapMultipolygonRelation r) {
			return r.getAreas().get(0);
		} else {
			throw new Error("unexpected element type: " + element.getClass().getSimpleName());
		}
	}

	@Override
	public String toString() {
		return "Building(" + element + ")";
	}

	@Override
	public GroundState getGroundState() {
		return GroundState.ON;
	}

	@Override
	public EleConnectorGroup getEleConnectors() {
		return outlineConnectors;
	}

	@Override
	public void defineEleConstraints(EleConstraintEnforcer enforcer) { }

	@Override
	public SimplePolygonXZ getOutlinePolygonXZ() {
		if (element instanceof MapArea area) {
			return area.getPolygon().getOuter().makeCounterclockwise();
		} else if (element instanceof MapMultipolygonRelation r) {
			var largestPolygon = r.getAreas().stream().map(MapArea::getPolygon).max(Comparator.comparingDouble(PolygonShapeXZ::getArea));
			assert largestPolygon.isPresent();
			return largestPolygon.get().getOuter().makeCounterclockwise();
		} else {
			throw new Error("unexpected element type: " + element.getClass().getSimpleName());
		}
	}

	public double getGroundLevelEle() {

		double minEle = POSITIVE_INFINITY;

		for (EleConnector c : outlineConnectors) {
			if (c.getPosXYZ().y < minEle) {
				minEle = c.getPosXYZ().y;
			}
		}

		return minEle;

	}

	@Override
	protected @Nullable LevelOfDetail getConfiguredLod() {
		return config.lod();
	}

	/** Decides whether to export level metadata for this building */
	protected boolean exportLevelMetadata() {
		return switch (config.exportLevels()) {
			case "true" -> true;
			case "indoor" -> this.getParts().stream().anyMatch(BuildingPart::hasIndoorFeatures);
			default -> false;
		};
	}

	/**
	 * Sets metadata to the target.
	 * Includes element metadata and, if {@link #exportLevelMetadata()} is true, level metadata.
	 *
	 * @param levels  list of {@link LevelAndHeightData.Level} objects or Integer values
	 */
	public void setLevelMetadataToTarget(Target target, List<?> levels, MapRelationElement... elements) {
		if (exportLevelMetadata()) {
			List<String> levelValues = levels.stream()
					.filter(l -> l instanceof LevelAndHeightData.Level || l instanceof Integer)
					.mapToInt(l -> l instanceof LevelAndHeightData.Level level ? level.level : (int) l)
					.mapToObj(Integer::toString)
					.toList();
			target.setCurrentMetadata(asList(elements), Map.of("level", String.join(";", levelValues)));
		} else {
			target.setCurrentMetadata(asList(elements), Map.of());
		}
	}

	@Override
	public void buildMeshesAndModels(Target target) {
		forEach(parts, part -> part.buildMeshesAndModels(target));
		IndoorWall.renderNodePolygons(target, wallNodePolygonSegments, config);
	}

	@Override
	public Collection<AttachmentSurface> getAttachmentSurfaces() {
		List<AttachmentSurface> result = new ArrayList<>(super.getAttachmentSurfaces());
		forEach(parts, part -> result.addAll(part.getAttachmentSurfaces()));
		return result;
	}

	@Override
	public Collection<PolygonShapeXZ> getRawGroundFootprint() {
		return List.of(); // BuildingParts return their own footprint if necessary
	}

	public record NodeWithLevelAndHeights(
			MapNode node, Integer level, double heightAboveGround, double ceilingHeightAboveGround, double roofHeightAboveGround
	) {}

	public void addLineSegmentToPolygonMap(MapNode node, Integer level, LineSegmentXZ line,
			double heightAboveGround, double ceilingHeightAboveGround, double roofHeightAboveGround) {
		var newNode = new NodeWithLevelAndHeights(node, level, heightAboveGround, ceilingHeightAboveGround, roofHeightAboveGround);
		if (wallNodePolygonSegments.get(newNode) != null) {
			wallNodePolygonSegments.get(newNode).add(line);
		} else {
			wallNodePolygonSegments.put(newNode, new ArrayList<>(List.of(line)));
		}
	}

}
