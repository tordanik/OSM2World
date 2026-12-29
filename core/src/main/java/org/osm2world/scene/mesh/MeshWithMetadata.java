package org.osm2world.scene.mesh;

import static com.google.common.base.Objects.equal;
import static java.util.stream.Collectors.toList;
import static org.osm2world.scene.mesh.Geometry.combine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.osm2world.conversion.O2WConfig;
import org.osm2world.map_data.data.MapRelationElement;
import org.osm2world.world.data.WorldObject;

public record MeshWithMetadata(@Nonnull Mesh mesh, @Nonnull MeshMetadata metadata) implements MeshOrMeshWithMetadata {

	/**
	 * Metadata related to the OSM elements a mesh was created from
	 *
	 * @param mapElement  the primary OSM element
	 * @param extraElements  additional OSM elements, ordered from parent to child (e.g. building part of a building)
	 * @param modelClass  the type of {@link WorldObject} this mesh belongs to
	 */
	public record ElementMetadata(
			@Nullable MapRelationElement mapElement,
			List<MapRelationElement> extraElements,
			@Nullable Class<? extends WorldObject> modelClass
	) {

		public ElementMetadata(@Nullable MapRelationElement mapElement,
				@Nullable Class<? extends WorldObject> modelClass) {
			this(mapElement, List.of(), modelClass);
		}

		public static ElementMetadata forWorldObject(WorldObject object) {
			return new ElementMetadata(object.getPrimaryMapElement().getElementWithId(), object.getClass());
		}

	}

	public record MeshMetadata(@Nullable ElementMetadata elementMetadata,
			@Nonnull Map<String, Object> extraProperties) {

		public MeshMetadata(@Nullable MapRelationElement mapElement,
				@Nullable Class<? extends WorldObject> modelClass,
				@Nonnull Map<String, Object> extraProperties) {
			this((mapElement == null && modelClass == null) ? null : new ElementMetadata(mapElement, modelClass),
					extraProperties);
		}

		public MeshMetadata(@Nullable MapRelationElement mapElement,
				@Nullable Class<? extends WorldObject> modelClass) {
			this(mapElement, modelClass, Map.of());
		}

		public @Nullable MapRelationElement mapElement() {
			return elementMetadata == null ? null : elementMetadata.mapElement();
		}

		public @Nullable Class<? extends WorldObject> modelClass() {
			return elementMetadata == null ? null : elementMetadata.modelClass();
		}

		@Override
		public @Nonnull String toString() {
			return "{" + mapElement() + ", "
					+ (modelClass() == null ? null : modelClass().getSimpleName())
					+ (extraProperties.isEmpty() ? "" : (", " + extraProperties)) + "}";
		}

		/**
		 * returns this metadata in a Map structure intended for conversion to JSON
		 *
		 * @param config  decides which metadata to include
		 */
		public @Nonnull Map<String, Object> toJsonMap(O2WConfig config) {

			Map<String, Object> extras = new HashMap<>();

			if (!"false".equals(config.exportLevels())
					&& extraProperties.containsKey("level")) {
				extras.put("level", extraProperties.get("level"));
			}

			if (elementMetadata != null) {
				List<MapRelationElement> elements = new ArrayList<>(elementMetadata.extraElements.size() + 1);
				if (elementMetadata.mapElement != null) { elements.add(elementMetadata.mapElement); }
				elements.addAll((elementMetadata.extraElements));
				extras.put("elements", elements.stream().map(Object::toString).toList());
			}

			return extras;

		}

	}

	public MeshWithMetadata(Mesh mesh, MeshMetadata metadata) {
		if (mesh == null || metadata == null) throw new NullPointerException();
		this.mesh = mesh;
		this.metadata = metadata;
	}

	public static MeshWithMetadata merge(List<MeshWithMetadata> meshes) {

		if (meshes.isEmpty()) throw new IllegalArgumentException();

		MeshWithMetadata m0 = meshes.get(0);

		var elementMetadata = meshes.stream().allMatch(m -> equal(m.metadata.elementMetadata, m0.metadata.elementMetadata))
				? m0.metadata.elementMetadata : null;
		Map<String, Object> extraProperties = meshes.stream().allMatch(m -> equal(m.metadata.extraProperties, m0.metadata.extraProperties))
				? m0.metadata.extraProperties : Map.of();

		MeshMetadata metadata = new MeshMetadata(elementMetadata, extraProperties);

		Geometry mergedGeometry = combine(meshes.stream().map(m -> m.mesh.geometry).collect(toList()));
		Mesh mergedMesh = new Mesh(mergedGeometry, m0.mesh.material);

		return new MeshWithMetadata(mergedMesh, metadata);

	}

}
