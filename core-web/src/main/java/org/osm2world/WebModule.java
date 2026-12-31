package org.osm2world;

import static java.util.Objects.requireNonNullElse;
import static org.osm2world.scene.mesh.NameUtil.getMaterialName;

import java.net.URI;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import javax.annotation.Nullable;

import org.osm2world.map_data.data.MapData;
import org.osm2world.map_data.data.MapRelation;
import org.osm2world.map_data.data.overlaps.MapElementId;
import org.osm2world.math.VectorXYZ;
import org.osm2world.math.VectorXZ;
import org.osm2world.osm.creation.JsonStringReader;
import org.osm2world.scene.Scene;
import org.osm2world.scene.color.Color;
import org.osm2world.scene.material.*;
import org.osm2world.scene.mesh.Mesh;
import org.osm2world.scene.mesh.MeshStore;
import org.osm2world.scene.mesh.MeshWithMetadata;
import org.osm2world.scene.mesh.TriangleGeometry;
import org.osm2world.util.platform.json.JsonImplementationBrowser;
import org.osm2world.util.platform.uri.HttpUriImplementationBrowser;
import org.osm2world.world.attachment.AttachmentConnector;
import org.osm2world.world.data.WorldObject;
import org.teavm.jso.*;
import org.teavm.jso.core.*;
import org.teavm.jso.function.JSConsumer;

/**
 * Contains the classes and functions which serve as the public interface of the web library.
 */
@JSExportClasses({ WebModule.O2WConverter.class })
public class WebModule {

	static {
		HttpUriImplementationBrowser.register();
		JsonImplementationBrowser.register();
	}

	@JSTopLevel
	public static class O2WConfig {

		private final org.osm2world.conversion.O2WConfig config;

		O2WConfig(org.osm2world.conversion.O2WConfig config) {
			this.config = config;
		}

		private org.osm2world.conversion.O2WConfig getConfig() {
			return config;
		}

		@JSExport
		public String getProperty(String key) {
			return config.getString(key);
		}

	}

	@JSTopLevel
	public static class O2WMesh {

		private final String name;
		private final String materialName;

		private final String baseColorTexture;
		private final String opacityTexture;
		private final String normalTexture;
		private final String ormTexture;
		private final String displacementTexture;

		private final boolean clampTextures;
		private final boolean transparency;
		private final float[] color;

		private final float[] positions;
		private final int[] indices;
		private final float[] normals;
		private final float[] uvs;

		private final @Nullable JSObject metadata;

		@JSExport
		public String name() {
			return name;
		}

		@JSExport
		public String materialName() {
			return materialName;
		}

		@JSExport
		public String baseColorTexture() {
			return baseColorTexture;
		}

		@JSExport
		public String opacityTexture() {
			return opacityTexture;
		}

		@JSExport
		public String normalTexture() {
			return normalTexture;
		}

		@JSExport
		public String ormTexture() {
			return ormTexture;
		}

		@JSExport
		public String displacementTexture() {
			return displacementTexture;
		}

		@JSExport
		public boolean clampTextures() {
			return clampTextures;
		}
		@JSExport
		public boolean transparency() {
			return transparency;
		}
		@JSExport
		public float[] color() {
			return color;
		}

		@JSExport
		public float[] positions() {
			return positions;
		}
		@JSExport
		public int[] indices() {
			return indices;
		}
		@JSExport
		public float[] normals() {
			return normals;
		}
		@JSExport
		public float[] uvs() {
			return uvs;
		}

		/**
		 * Returns a JavaScript object with metadata, such as the ids of the OSM elements this mesh represents.
		 * This is null if there is no metadata for this mesh.
		 */
		@JSExport
		public @Nullable JSObject metadata() {
			return metadata;
		}

		public O2WMesh(String name, String materialName, Material material, TriangleGeometry geom,
				Map<String, Object> metadata) {

			this.name = name;
			this.materialName = materialName;
			this.metadata = metadata.isEmpty() ? null : toJSObject(metadata);

			/* material fields */

			TextureLayer textureLayer = (!material.textureLayers().isEmpty())
					? material.textureLayers().get(0) : null;

			this.baseColorTexture = getTexturePath(textureLayer, l -> l.baseColorTexture);
			this.normalTexture = getTexturePath(textureLayer, l -> l.normalTexture);
			this.ormTexture = getTexturePath(textureLayer, l -> l.ormTexture);
			this.displacementTexture = getTexturePath(textureLayer, l -> l.displacementTexture);

			if (textureLayer != null && textureLayer.baseColorTexture instanceof CompositeTexture t
					&& t.mode == CompositeTexture.CompositeMode.ALPHA_FROM_A) {
				this.opacityTexture = getTexturePath(textureLayer, l -> t.textureA);
			} else {
				this.opacityTexture = null;
			}

			this.clampTextures = textureLayer != null && textureLayer.baseColorTexture.wrap != TextureData.Wrap.REPEAT;
			this.transparency = material.transparency() != Material.Transparency.FALSE;

			// like other outputs, only tint textures which are meant to be tinted
			Color color = (textureLayer != null && !textureLayer.colorable) ? Color.WHITE : material.color();
			this.color = color.getColorComponents(null);

			/* geometry fields */

			List<VectorXYZ> geomVertices = geom.vertices();
			List<VectorXYZ> geomNormals = geom.normalData.normals();
			List<List<VectorXZ>> geomTexCoords = geom.texCoords;

			this.positions = new float[geomVertices.size() * 3];
			this.indices = new int[geomVertices.size()];
			this.normals = new float[geomVertices.size() * 3];
			this.uvs = new float[geomVertices.size() * 2];

			for (int i = 0; i < geomVertices.size(); i++) {

				this.positions[i * 3] = (float) geomVertices.get(i).x;
				this.positions[i * 3 + 1] = (float) geomVertices.get(i).y;
				this.positions[i * 3 + 2] = (float) geomVertices.get(i).z;

				this.indices[i] = i;

				this.normals[i * 3] = (float) geomNormals.get(i).x;
				this.normals[i * 3 + 1] = (float) geomNormals.get(i).y;
				this.normals[i * 3 + 2] = (float) geomNormals.get(i).z;

				if (!geomTexCoords.isEmpty()) {
					this.uvs[i * 2] = (float) geomTexCoords.get(0).get(i).x;
					this.uvs[i * 2 + 1] = 1.0f - (float) geomTexCoords.get(0).get(i).z;
				}

			}

		}

		private @Nullable String getTexturePath(@Nullable TextureLayer textureLayer, Function<TextureLayer, TextureData> getTexture) {
			if (textureLayer != null) {
				TextureData texture = getTexture.apply(textureLayer);
				if (texture instanceof UriTexture t) {
					return t.getUri().toString();
				} else if (texture instanceof CompositeTexture t) {
					return getTexturePath(textureLayer, x -> t.textureB);
				}
			}
			return null;
		}

	}

	@JSTopLevel
	public static class O2WConverter {

		private O2WConfig config;

		@JSExport
		public O2WConverter() {
			config = null;
		}

		/**
		 * Sets an object with settings that control various aspects of OSM2World for subsequent conversions.
		 * If this method isn't called or the config is set to null, this converter will use default values.
		 *
		 * @param config  OSM2World configuration received from loadConfig, can be null
		 */
		@JSExport
		public void setConfig(@Nullable O2WConfig config) {
			this.config = config;
		}

		/**
		 * Converts OSM data in JSON format to 3D geometry.
		 * Uses the OSM JSON dialect supported by Overpass API.
		 *
		 * @param osmJson  a JSON string
		 * @param onSuccess  callback which will receive an array of WebMesh objects if the conversion succeeds
		 * @param onError   optional error callback, which receives an error message. Can be null or undefined.
		 * @param options   object with extra options. Can be null or undefined.
		 */
		@JSExport
		public void convertJson(String osmJson,
				JSConsumer<JSArray<O2WMesh>> onSuccess, @Nullable JSConsumer<JSString> onError,
				@Nullable JSObject options) {

			@Nullable JSConsumer<JSString> handleError = isNullOrUndefined(onError) ? null : onError;
			Map<String, ?> optionMap = isNullOrUndefined(options) ? Map.of() : jsObjectToMap(options);
			List<String> filterIds = optionMap.get("filterIds") instanceof List<?> l
					? l.stream().map(Object::toString).toList()
					: List.of();

			var osmReader = new JsonStringReader(osmJson);

			new Thread(() -> {

				O2WMesh[] meshArray;

				try {

					var o2wConfig = config != null ? config.getConfig()
							: new org.osm2world.conversion.O2WConfig(Map.of("lod", "3"));
					var o2w = new O2WConverterImpl(o2wConfig, List.of());

					Scene scene = o2w.convert(osmReader, null, null);

					meshArray = sceneToMeshArray(scene, filterIds, o2wConfig);

				} catch (Throwable e) {
					if (handleError != null) {
						handleError.accept(JSString.valueOf(errorMessage(e)));
					}
					return;
				}

				// outside the try block, so that exceptions from the callback don't cause another (error) callback
				onSuccess.accept(JSArray.of(meshArray));

			}).start();

		}

		private static O2WMesh[] sceneToMeshArray(Scene scene, List<String> filterIds,
				org.osm2world.conversion.O2WConfig config) {

			Predicate<WorldObject> objectFilter = null;

			if (!filterIds.isEmpty()) {
				List<String> expandedFilterIds = expandRelations(scene.getMapData(), filterIds);
				objectFilter = worldObject -> getAncestorsAndAttachmentTargets(worldObject).stream()
								.map(o -> o.getPrimaryMapElement().getElementWithId().toString())
								.anyMatch(expandedFilterIds::contains);
			}

			MeshStore meshStore = Scene.sceneToMeshes(scene, config, objectFilter, null);

			var mergeOptions = EnumSet.of(MeshStore.MergeMeshes.MergeOption.SINGLE_COLOR_MESHES);
			if (!config.keepOsmElements()) {
				mergeOptions.add(MeshStore.MergeMeshes.MergeOption.MERGE_ELEMENTS);
			}
			if ("false".equals(config.exportLevels())) {
				mergeOptions.add(MeshStore.MergeMeshes.MergeOption.MERGE_METADATA_PROPERTIES);
			}

			meshStore = meshStore.process(List.of(
					new MeshStore.EmulateDoubleSidedMaterials(),
					new MeshStore.EmulateTextureLayers(),
					new MeshStore.MergeMeshes(mergeOptions)
			));
			List<MeshWithMetadata> meshes = meshStore.meshesWithMetadata();

			List<O2WMesh> webMeshes = new ArrayList<>();

			for (int index = 0; index < meshes.size(); index++) {
				Mesh mesh = meshes.get(index).mesh();
				webMeshes.add(new O2WMesh("Mesh_" + index,
						requireNonNullElse(getMaterialName(mesh.material, config), "Material_" + index),
						mesh.material, mesh.geometry.asTriangles(),
						meshes.get(index).metadata().toJsonMap(config)));
			}

			return webMeshes.toArray(O2WMesh[]::new);

		}

		/**
		 * returns the input ids, plus the ids of relation members if the input contains relation ids
		 */
		private static List<String> expandRelations(MapData mapData, List<String> elementIds) {

			List<String> result = new ArrayList<>(elementIds);

			for (String elementId : elementIds) {
				MapElementId id = MapElementId.parse(elementId);
				if (id != null && mapData.getElement(id.string()) instanceof MapRelation relation) {
					for (var membership : relation.getMembers()) {
						result.add(membership.getElement().toString());
					}
				}
			}

			return result;

		}

		/**
		 * returns a set containing the world object itself, its ancestors (by reecursing through
		 * {@link WorldObject#getParent()}) and anything this object's {@link AttachmentConnector}s
		 * are attached to (again, recursively).
		 */
		private static Set<WorldObject> getAncestorsAndAttachmentTargets(WorldObject worldObject) {

			Set<WorldObject> result = new HashSet<>();

			Set<WorldObject> currentObjects = new HashSet<>();
			currentObjects.add(worldObject);

			while (!currentObjects.isEmpty()) {

				result.addAll(currentObjects);
				if (result.size() > 1000) throw new Error("Likely recursive loop detected");

				Set<WorldObject> nextObjects = new HashSet<>();

				for (WorldObject currentObject : currentObjects) {

					if (currentObject.getParent() != null) {
						nextObjects.add(currentObject.getParent());
					}

					for (AttachmentConnector connector : currentObject.getAttachmentConnectors()) {
						if (connector.isAttached()) {
							WorldObject attachmentTarget = connector.getAttachedSurface().getWorldObject();
							if (attachmentTarget != null) {
								nextObjects.add(attachmentTarget);
							}
						}
					}

					nextObjects.removeIf(result::contains);

				}

				currentObjects = nextObjects;

			}

			return result;

		}

	}

	@JSExport
	public static void loadO2WConfig(String uri, @Nullable JSObject extraProperties,
			JSConsumer<O2WConfig> onSuccess, @Nullable JSConsumer<JSString> onError) {

		Consumer<String> handleError = isNullOrUndefined(onError)
				? System.err::println
				: message -> onError.accept(JSString.valueOf(message));

		new Thread(() -> {

			O2WConfig config;

			try {
				Map<String, ?> properties = isNullOrUndefined(extraProperties)
						? Map.of()
						: configPropertiesToMap(extraProperties);
				// an absolute URI, so that texture URIs resolved against it are absolute as well
				URI absoluteUri = new URI(absoluteUrl(uri));
				config = new O2WConfig(new org.osm2world.conversion.O2WConfig(properties, absoluteUri));
			} catch (Throwable e) {
				handleError.accept(errorMessage(e));
				return;
			}

			// outside the try block, so that exceptions from the callback don't cause another (error) callback
			onSuccess.accept(config);

		}).start();

	}

	/**
	 * returns a message describing a {@link Throwable} for error callbacks, including the messages of its causes
	 * (e.g. the reason why a config file could not be loaded)
	 */
	private static String errorMessage(Throwable throwable) {
		List<String> messages = new ArrayList<>();
		for (Throwable t = throwable; t != null && messages.size() < 10; t = (t.getCause() != t) ? t.getCause() : null) {
			String message = t.getMessage();
			messages.add((message == null || message.isBlank()) ? t.getClass().getName() : message);
		}
		return String.join(": ", messages);
	}

	@JSBody(params = {"obj"}, script = "return Object.keys(obj);")
	private static native String[] getKeys(JSObject obj);

	@JSBody(params = {"obj", "key"}, script = "return obj[key];")
	private static native JSObject getProperty(JSObject obj, String key);

	@JSBody(params = {"obj", "key", "value"}, script = "obj[key] = value;")
	private static native void setProperty(JSObject obj, String key, JSObject value);

	@JSBody(params = {"value"}, script = "return Array.isArray(value);")
	private static native boolean isArray(JSObject value);

	/** Resolves a URL against the location of the page or worker, as fetch does */
	@JSBody(params = {"url"}, script = "try { return new URL(url, globalThis.location && globalThis.location.href).href; } catch (e) { return url; }")
	private static native String absoluteUrl(String url);

	/** whether a value from JavaScript is null or undefined (unlike a null check in Java, which misses undefined) */
	@JSBody(params = {"value"}, script = "return value == null;")
	private static native boolean isNullOrUndefined(@Nullable JSObject value);

	private static Map<String, Object> jsObjectToMap(JSObject obj) {
		Map<String, Object> map = new HashMap<>();
		for (String key : getKeys(obj)) {
			JSObject value = getProperty(obj, key);
			if (isArray(value)) {
				@SuppressWarnings("unchecked")
				JSArray<JSObject> jsArray = (JSArray<JSObject>) value;
				List<JSObject> list = new ArrayList<>();
				for (int i = 0; i < jsArray.getLength(); i++) {
					list.add(jsArray.get(i));
				}
				map.put(key, list);
			} else if (!isNullOrUndefined(value)) {
				map.put(key, value);
			}
		}
		return map;
	}

	/**
	 * converts configuration properties from JavaScript to a map.
	 * Arrays become strings with semicolon-separated values, the format of lists in configuration files.
	 */
	private static Map<String, Object> configPropertiesToMap(JSObject obj) {
		Map<String, Object> map = jsObjectToMap(obj);
		map.replaceAll((key, value) -> value instanceof List<?> list
				? String.join(";", list.stream().map(Object::toString).toList())
				: value);
		return map;
	}

	/** converts a JSON-like structure of maps, lists and simple values to the equivalent JavaScript value */
	private static @Nullable JSObject toJSObject(@Nullable Object value) {
		if (value == null) {
			return null;
		} else if (value instanceof Map<?, ?> map) {
			JSObject result = JSObjects.create();
			map.forEach((k, v) -> setProperty(result, k.toString(), toJSObject(v)));
			return result;
		} else if (value instanceof Collection<?> collection) {
			JSArray<JSObject> result = new JSArray<>();
			collection.forEach(it -> result.push(toJSObject(it)));
			return result;
		} else if (value instanceof Number n) {
			return JSNumber.valueOf(n.doubleValue());
		} else if (value instanceof Boolean b) {
			return JSBoolean.valueOf(b);
		} else {
			return JSString.valueOf(value.toString());
		}
	}

}
