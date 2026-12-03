package org.osm2world.world.modules;

import static com.google.common.collect.Lists.reverse;
import static java.lang.Math.min;
import static org.osm2world.math.algorithms.GeometryUtil.closeLoop;
import static org.osm2world.scene.material.DefaultMaterials.*;
import static org.osm2world.scene.texcoord.NamedTexCoordFunction.GLOBAL_X_Z;
import static org.osm2world.scene.texcoord.TexCoordUtil.triangleTexCoordLists;
import static org.osm2world.util.enums.LeftRight.LEFT;
import static org.osm2world.util.enums.LeftRight.RIGHT;
import static org.osm2world.world.modules.common.WorldModuleGeometryUtil.createLineBetweenXZ;
import static org.osm2world.world.modules.common.WorldModuleParseUtil.parseWidth;
import static org.osm2world.world.network.NetworkUtil.getConnectedNetworkSegments;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import org.apache.commons.collections4.ListUtils;
import org.osm2world.map_data.data.MapArea;
import org.osm2world.map_data.data.MapData;
import org.osm2world.map_data.data.MapNode;
import org.osm2world.map_data.data.MapWaySegment;
import org.osm2world.math.Angle;
import org.osm2world.math.VectorXYZ;
import org.osm2world.math.VectorXZ;
import org.osm2world.math.shapes.SimplePolygonXZ;
import org.osm2world.math.shapes.TriangleXYZ;
import org.osm2world.scene.material.Material;
import org.osm2world.scene.material.MaterialOrRef;
import org.osm2world.scene.material.TextureDataDimensions;
import org.osm2world.scene.material.TextureLayer;
import org.osm2world.scene.texcoord.GlobalXZTexCoordFunction;
import org.osm2world.scene.texcoord.StripPositionTexCoordFunction;
import org.osm2world.scene.texcoord.TexCoordFunction;
import org.osm2world.util.enums.LeftRight;
import org.osm2world.world.data.ProceduralWorldObject;
import org.osm2world.world.data.SurfaceAreaWorldObject;
import org.osm2world.world.modules.common.ConfigurableWorldModule;
import org.osm2world.world.network.AbstractNetworkWaySegmentWorldObject;
import org.osm2world.world.network.JunctionNodeWorldObject;
import org.osm2world.world.network.NetworkAreaWorldObject;
import org.osm2world.world.network.VisibleConnectorNodeWorldObject;
import org.osm2world.world.surfaces.SurfaceClaim;

/**
 * places runways, helipads and various other features related to air travel
 */
public class AerowayModule extends ConfigurableWorldModule {

	@Override
	public void applyTo(MapData mapData) {

		for (MapWaySegment segment : mapData.getMapWaySegments()) {
			if (segment.getTags().contains("aeroway", "runway")) {
				segment.addRepresentation(new Runway(segment));
			} else if (segment.getTags().contains("aeroway", "taxiway")) {
				segment.addRepresentation(new Taxiway(segment));
			}
		}

		for (MapArea area : mapData.getMapAreas()) {
			if (area.getTags().contains("aeroway", "helipad")) {
				area.addRepresentation(new Helipad(area));
			} else if (area.getTags().contains("aeroway", "apron")) {
				area.addRepresentation(new Apron(area));
			}
		}

		for (MapNode node : mapData.getMapNodes()) {

			List<AerowaySegment> connectedSegments = getConnectedNetworkSegments(node, AerowaySegment.class, null);

			if (connectedSegments.size() > 2) {
				if (connectedSegments.stream().allMatch(s -> s instanceof Runway)) {
					//TODO: remove this condition once junction polygon calculation produces better results
					node.addRepresentation(new AerowayJunction(node));
				}
			} else if (connectedSegments.size() == 2) {

				AerowaySegment s1 = connectedSegments.get(0);
				AerowaySegment s2 = connectedSegments.get(1);

				if (s1.getWidth() != s2.getWidth()) {
					node.addRepresentation(new AerowayConnector(node));
				}

			}

		}

	}

	/**
	 * comparable to {@link RoadModule#getSurfaceForNode}
	 */
	private static MaterialOrRef getSurfaceForNode(MapNode node) {
		if (node.getTags().containsKey("surface")) {
			return getSurfaceMaterialRef(node.getTags().getValue("surface"));
		} else {
			return getConnectedNetworkSegments(node, AerowaySegment.class, null).get(0).getSurface();
		}
	}

	public class Helipad extends SurfaceAreaWorldObject
			implements ProceduralWorldObject {

		protected Helipad(MapArea area) {
			super(area);
		}

		@Override
		protected List<SurfaceClaim> createSurfaceClaims() {
			return createOutlineClaims(Integer.MAX_VALUE);
		}

		@Override
		public void buildMeshesAndModels(Target target) {

			TexCoordFunction localXZTexCoordFunction = (TextureDataDimensions dimensions, List<VectorXYZ> vs) -> {
                var globalXZ = new GlobalXZTexCoordFunction();
                VectorXZ center = area.getOuterPolygon().getCentroid();
                VectorXZ shift = center.add(-dimensions.width() / 2, -dimensions.height() / 2);
                List<VectorXYZ> localCoords = vs.stream().map(v -> v.subtract(shift)).toList();
                return globalXZ.apply(dimensions, localCoords);
			};

			List<TriangleXYZ> triangles = getTriangulation();

			Material baseMaterial = getSurfaceMaterial(area.getTags().getValue("surface"), ASPHALT, config);
			List<List<VectorXZ>> baseTexCoords = triangleTexCoordLists(triangles, baseMaterial, GLOBAL_X_Z);

			Material fullMaterial = baseMaterial.withAddedLayers(HELIPAD_MARKING.get(config).textureLayers());
			List<List<VectorXZ>> texCoords = new ArrayList<>(baseTexCoords);
			texCoords.addAll(triangleTexCoordLists(triangles, HELIPAD_MARKING.get(config), localXZTexCoordFunction));

			target.drawTriangles(fullMaterial, triangles, texCoords);

		}

	}

	public class Apron extends NetworkAreaWorldObject
			implements ProceduralWorldObject {

		public Apron(MapArea area) {
			super(area);
		}

		@Override
		public void buildMeshesAndModels(Target target) {

			Material material = getSurfaceMaterial(area.getTags().getValue("surface"), ASPHALT, config);

			target.drawTriangles(material, getTriangulation(), GLOBAL_X_Z);

		}

	}

	/** some linear "road" on an airport, e.g. a runway or taxiway */
	public abstract class AerowaySegment extends AbstractNetworkWaySegmentWorldObject
		implements ProceduralWorldObject {

		final float centerlineWidthMeters;

		private final int surfacePriority;
		private final int markingPriority;

		/** the claim for the entire segment */
		private @Nullable SurfaceClaim surfaceClaim = null;

		/** the claim for the central marking */
		private @Nullable SurfaceClaim markingClaim = null;

		protected AerowaySegment(MapWaySegment segment, float centerlineWidthMeters,
				int surfacePriority, int markingPriority) {
			super(segment, false);
			this.centerlineWidthMeters = centerlineWidthMeters;
			this.surfacePriority = surfacePriority;
			this.markingPriority = markingPriority;
		}

		@Override
		protected boolean supportsSurfaceTriangulation() {
			return true;
		}

		@Override
		protected List<SurfaceClaim> createSurfaceClaims() {

			List<String> surfaceTypes = SurfaceClaim.defaultSurfaceTypes(this);

			if (surfaceTypes.isEmpty()) return List.of();

			surfaceClaim = new SurfaceClaim(this, getOutlinePolygonXZ(),
					surfacePriority, surfaceTypes, true, getClaimReferences());

			if (!hasPavedSurface()) {
				return List.of(surfaceClaim);
			}

			SimplePolygonXZ markingPolygon = new SimplePolygonXZ(closeLoop(
					ListUtils.union(centerlineBorder(LeftRight.LEFT), reverse(centerlineBorder(LeftRight.RIGHT)))))
					.makeCounterclockwise();

			markingClaim = new SurfaceClaim(this, markingPolygon, markingPriority, surfaceTypes,
					true, getClaimReferences());

			return List.of(surfaceClaim, markingClaim);

		}

		@Override
		public void buildMeshesAndModels(Target target) {

			if (surfaceClaim != null) {
				target.drawTriangles(getSurface().get(config), surfaceClaim.getTriangulationXYZ(), GLOBAL_X_Z);
			}

			if (markingClaim != null) {

				List<TriangleXYZ> triangles = markingClaim.getTriangulationXYZ();

				if (triangles.isEmpty()) return;

				Material base = getCenterlineBaseMaterial();
				Material marking = getCenterlineMarkingMaterial();

				if (marking == null) {
					target.drawTriangles(base, triangles, GLOBAL_X_Z);
					return;
				}

				// TODO remove these manual tex coord calculations once we can define TexCoordFunction by layer

				List<VectorXYZ> vs = new ArrayList<>(triangles.size() * 3);
				for (TriangleXYZ t : triangles) {
					vs.addAll(t.verticesNoDup());
				}

				var stripTexCoordFunction = new StripPositionTexCoordFunction(centerlineBorder(LEFT), centerlineBorder(RIGHT));

				List<List<VectorXZ>> texCoords = new ArrayList<>(triangleTexCoordLists(triangles, base, GLOBAL_X_Z));
				for (TextureLayer layer : marking.textureLayers()) {
					texCoords.add(stripTexCoordFunction.apply(layer.baseColorTexture.dimensions(), vs));
				}

				target.drawTriangles(base.withAddedLayers(marking.textureLayers()), triangles, texCoords);

			}

		}

		private List<VectorXZ> centerlineBorder(LeftRight side) {
			double relativeMarkingWidth = Math.min(centerlineWidthMeters / getWidth(), 0.2f);
			return createLineBetweenXZ(getOutlineXZ(false), getOutlineXZ(true),
					0.5 * (side == RIGHT ? 1 + relativeMarkingWidth : 1 - relativeMarkingWidth));
		}

		MaterialOrRef getSurface() {
			return getSurfaceMaterialRef(segment.getTags().getValue("surface"), ASPHALT);
		}

		/** returns whether the surface is paved. Only paved surfaces get a central marking. */
		boolean hasPavedSurface() {
			return List.of((MaterialOrRef)ASPHALT, CONCRETE).contains(getSurface());
		}

		abstract Material getCenterlineBaseMaterial();
		abstract @Nullable Material getCenterlineMarkingMaterial();

	}

	public class Runway extends AerowaySegment {

		protected Runway(MapWaySegment segment) {
			super(segment, 0.9f, Integer.MAX_VALUE - 3, Integer.MAX_VALUE - 1);
		}

		@Override
		public double getWidth() {
			return parseWidth(segment.getTags(), 20.0);
		}

		@Override
		Material getCenterlineBaseMaterial() {
			return getSurface().get(config);
		}

		@Override
		@Nullable Material getCenterlineMarkingMaterial() {
			return hasPavedSurface() ? RUNWAY_CENTER_MARKING.get(config) : null;
		}

	}

	public class Taxiway extends AerowaySegment {

		protected Taxiway(MapWaySegment segment) {
			super(segment, 0.15f, Integer.MAX_VALUE - 4, Integer.MAX_VALUE - 2);
		}

		@Override
		public double getWidth() {
			return parseWidth(segment.getTags(), 5.0);
		}

		@Override
		Material getCenterlineBaseMaterial() {
			return hasPavedSurface() ? TAXIWAY_CENTER_MARKING.get(config) : getSurface().get(config);
		}

		@Override
		@Nullable Material getCenterlineMarkingMaterial() {
			return null;
		}

	}

	public class AerowayJunction extends JunctionNodeWorldObject<AerowaySegment>
		implements ProceduralWorldObject {

		public AerowayJunction(MapNode node) {
			super(node, AerowaySegment.class);
		}

		@Override
		protected boolean supportsSurfaceTriangulation() {
			return true;
		}

		@Override
		public void buildMeshesAndModels(Target target) {

			Material material = getSurfaceForNode(node).get(config);

			target.drawTriangles(material, getSurfaceTriangles(), GLOBAL_X_Z);

		}

	}

	public class AerowayConnector extends VisibleConnectorNodeWorldObject<AerowaySegment>
		implements ProceduralWorldObject {

		public AerowayConnector(MapNode node) {
			super(node, AerowaySegment.class);
		}

		@Override
		protected boolean supportsSurfaceTriangulation() {
			return true;
		}

		@Override
		public double getLength() {
			// length is at most a third of the shorter segment's length
			return min(
					getConnectedNetworkSegments().get(0).segment.getLineSegment().getLength() / 3,
					getConnectedNetworkSegments().get(1).segment.getLineSegment().getLength() / 3);
		}

		@Override
		public void buildMeshesAndModels(Target target) {

			Material material = getSurfaceForNode(node).get(config);

			Angle textureAngle = Angle.ofRadians(startPos.angleTo(endPos));

			target.drawTriangles(material, getSurfaceTriangles(), new GlobalXZTexCoordFunction(textureAngle));

		}

	}

}
