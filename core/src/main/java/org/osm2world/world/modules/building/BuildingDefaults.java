package org.osm2world.world.modules.building;

import static org.osm2world.scene.material.DefaultMaterials.*;

import org.osm2world.map_data.data.TagSet;
import org.osm2world.scene.material.MaterialRef;

/** default properties for a particular building or building:part type. Immutable. */
public class BuildingDefaults {

	public static final double DEFAULT_HEIGHT_PER_LEVEL = 3.0;

	public final int levels;
	public final double heightPerLevel;
	public final String roofShape;
	public final MaterialRef materialWall;
	public final MaterialRef materialRoof;
	public final boolean hasWindows;
	public final boolean hasWalls;

	public BuildingDefaults(int levels, double heightPerLevel, String roofShape,
			MaterialRef materialWall, MaterialRef materialRoof, boolean hasWindows, boolean hasWalls) {
		this.levels = levels;
		this.heightPerLevel = heightPerLevel;
		this.roofShape = roofShape;
		this.materialWall = materialWall;
		this.materialRoof = materialRoof;
		this.hasWindows = hasWindows;
		this.hasWalls = hasWalls;
	}

	public static BuildingDefaults getDefaultsFor(TagSet tags) {

		String type = tags.getValue("building:part");
		if (type == null || "yes".equals(type)) {
			type = tags.getValue("building");
		}

		if (type == null) {
			throw new IllegalArgumentException("Tags do not contain a building type: " + tags);
		}

		/* determine defaults for building type */

		int levels = 3;
		double heightPerLevel = DEFAULT_HEIGHT_PER_LEVEL;
		MaterialRef materialWall = BUILDING_DEFAULT;
		MaterialRef materialRoof = ROOF_DEFAULT;
		boolean hasWindows = true;
		boolean hasWalls = true;
		String roofShape = "flat";

		switch (type) {

		case "greenhouse":
			levels = 1;
			materialWall = GLASS_WALL;
			materialRoof = GLASS_ROOF;
			hasWindows = false;
			break;

		case "garage":
		case "garages":
			levels = 1;
			materialWall = CONCRETE;
			materialRoof = CONCRETE;
			hasWindows = false;
			break;

		case "carport":
			levels = 1;
			materialWall = CONCRETE;
			materialRoof = CONCRETE;
			hasWindows = false;
			hasWalls = false;
			break;

		case "hut":
		case "shed":
			levels = 1;
			break;

		case "cabin":
			levels = 1;
			materialWall = WOOD_WALL;
			materialRoof = WOOD;
			break;

		case "roof":
			levels = 1;
			hasWindows = false;
			hasWalls = false;
			break;

		case "church":
		case "hangar":
		case "industrial":
			hasWindows = false;
			break;

		}

		/* handle other tags */

		if (tags.contains("parking", "multi-storey")) {
			levels = 5;
			hasWindows = false;
		}

		if (tags.contains("man_made", "chimney") || type.equals("chimney")) {
			roofShape = "chimney";
			levels = 1;
			heightPerLevel = 10;
			hasWindows = false;
			materialWall = BRICK;
			materialRoof = BRICK;
		}

		/* make flat roofs use concrete by default */

		if (tags.contains("roof:shape", "flat") && materialRoof == ROOF_DEFAULT) {
			materialRoof = CONCRETE;
		}

		/* return an object populated with the results */

    	return new BuildingDefaults(levels, heightPerLevel, roofShape,
    			materialWall, materialRoof, hasWindows, hasWalls);

	}

}
