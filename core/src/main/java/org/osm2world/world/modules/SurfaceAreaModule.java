package org.osm2world.world.modules;

import static org.osm2world.map_data.creation.EmptyTerrainBuilder.EMPTY_SURFACE_VALUE;
import static org.osm2world.scene.texcoord.NamedTexCoordFunction.GLOBAL_X_Z;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.osm2world.conversion.O2WConfig;
import org.osm2world.map_data.data.MapArea;
import org.osm2world.map_data.data.Tag;
import org.osm2world.map_data.data.TagSet;
import org.osm2world.math.shapes.TriangleXYZ;
import org.osm2world.scene.material.DefaultMaterials;
import org.osm2world.scene.material.Material;
import org.osm2world.world.connectors.GroundState;
import org.osm2world.world.data.ProceduralWorldObject;
import org.osm2world.world.data.SurfaceAreaWorldObject;
import org.osm2world.world.modules.common.AbstractModule;
import org.osm2world.world.surfaces.SurfaceClaim;

/**
 * adds generic areas with surface information to the world.
 * Is based on surface information on otherwise unknown/unspecified areas.
 */
public class SurfaceAreaModule extends AbstractModule {

	/** assumptions about default surfaces for certain tags */
	public static final Map<Tag, String> defaultSurfaceMap = new HashMap<>();

	static {
		defaultSurfaceMap.put(new Tag("landcover", "grass"), "grass");
		defaultSurfaceMap.put(new Tag("landcover", "gravel"), "gravel");
		defaultSurfaceMap.put(new Tag("landcover", "ground"), "ground");
		defaultSurfaceMap.put(new Tag("landuse", "construction"), "ground");
		defaultSurfaceMap.put(new Tag("landuse", "grass"), "grass");
		defaultSurfaceMap.put(new Tag("landuse", "meadow"), "grass");
		defaultSurfaceMap.put(new Tag("leisure", "pitch"), "ground");
		defaultSurfaceMap.put(new Tag("natural", "bare_rock"), "rock");
		defaultSurfaceMap.put(new Tag("natural", "beach"), "sand");
		defaultSurfaceMap.put(new Tag("natural", "fell"), "grass");
		defaultSurfaceMap.put(new Tag("natural", "glacier"), "snow");
		defaultSurfaceMap.put(new Tag("natural", "grassland"), "grass");
		defaultSurfaceMap.put(new Tag("natural", "mud"), "ground");
		defaultSurfaceMap.put(new Tag("natural", "sand"), "sand");
		defaultSurfaceMap.put(new Tag("natural", "shingle"), "pebblestone");
		defaultSurfaceMap.put(new Tag("natural", "scree"), "scree");
		defaultSurfaceMap.put(new Tag("natural", "scrub"), "scrub");
	}

	@Override
	protected void applyToArea(MapArea area) {

		if (!area.getRepresentations().isEmpty()) return;

		TagSet tags = area.getTags();

		if (tags.containsKey("surface")) {
			if (!tags.contains("surface", EMPTY_SURFACE_VALUE)
					|| config.getBoolean("createTerrain", true)) {
				area.addRepresentation(new SurfaceArea(area, tags.getValue("surface"), config));
			}
		} else {

			for (Tag tagWithDefault : defaultSurfaceMap.keySet()) {
				if (tags.contains(tagWithDefault)) {
					area.addRepresentation(new SurfaceArea(
							area, defaultSurfaceMap.get(tagWithDefault), config));
				}
			}

		}

	}

	public static class SurfaceArea extends SurfaceAreaWorldObject
			implements ProceduralWorldObject {

		private final String surface;
		private final Material material;

		public SurfaceArea(MapArea area, String surface, O2WConfig config) {

			super(area);

			this.surface = surface;

			if (surface.equals(EMPTY_SURFACE_VALUE)) {
				this.material = DefaultMaterials.TERRAIN_DEFAULT.get(config);
			} else {
				this.material = DefaultMaterials.getSurfaceMaterial(surface, config).get(config);
			}

		}

		@Override
		public void buildMeshesAndModels(Target target) {

			if (material != null) {

				List<TriangleXYZ> triangles = getTriangulation();

				if (!triangles.isEmpty()) {
					target.drawTriangles(material, triangles, GLOBAL_X_Z);
				}

			}

		}

		@Override
		public GroundState getGroundState() {
			if (BridgeModule.isBridge(area.getTags())) {
				return GroundState.ABOVE;
			} else if (TunnelModule.isTunnel(area.getTags())) {
				return GroundState.BELOW;
			} else {
				return super.getGroundState();
			}
		}

		@Override
		protected List<SurfaceClaim> createSurfaceClaims() {
			return createOutlineClaims(surface.equals(EMPTY_SURFACE_VALUE) ? Integer.MIN_VALUE : 20);
		}

	}

}
