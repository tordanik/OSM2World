// TypeScript declarations for osm2world-core-web.mjs, OSM2World's library for web browsers.
// See https://osm2world.org/docs/library-web/
//
// The library is compiled from Java (org.osm2world.WebModule) with TeaVM, which does not generate declarations.
// This file is written by hand: update it whenever the public interface in WebModule.java changes.
// It is copied next to osm2world-core-web.mjs during the build, where TypeScript finds it automatically.


/**
 * Loads an OSM2World configuration (a "style").
 *
 * @param uri  URL of a `.properties` file, may be relative.
 *   Relative paths in the file, e.g. of textures, are resolved against this URL.
 * @param extraProperties  properties which override those from the file, e.g. `{ lod: 3 }`, if any
 * @param onSuccess  called asynchronously with the configuration
 * @param onError  called asynchronously with an error message if the configuration cannot be loaded.
 *   If omitted, the message is printed to the console.
 */
export function loadO2WConfig(
	uri: string,
	extraProperties: O2WConfigProperties | null | undefined,
	onSuccess: (config: O2WConfig) => void,
	onError?: ((message: string) => void) | null
): void;


/**
 * Configuration properties, using the same names as OSM2World's configuration files.
 * Values are converted to strings. Lists of values can be arrays, or strings with semicolon-separated values.
 */
export type O2WConfigProperties = Record<string, O2WConfigValue | O2WConfigValue[] | undefined>;
export type O2WConfigValue = string | number | boolean;


/** A configuration loaded with {@link loadO2WConfig}. It cannot be created directly. */
export class O2WConfig {
	private constructor();
	/** Returns the value of a configuration property (lists as semicolon-separated values), or null if it isn't set. */
	getProperty(key: string): string | null;
}


/**
 * Converts OSM data to meshes.
 * A converter can be reused for several conversions.
 */
export class O2WConverter {

	constructor();

	/**
	 * Sets an object with settings that control various aspects of OSM2World for subsequent conversions.
	 * If this method isn't called or the config is set to null, this converter will use default values.
	 */
	setConfig(config: O2WConfig | null): void;

	/**
	 * Converts OSM data in JSON format to 3D geometry.
	 * Uses the OSM JSON dialect supported by Overpass API.
	 *
	 * @param osmJson  a JSON string
	 * @param onSuccess  called asynchronously with the meshes
	 * @param onError  called asynchronously with an error message if the conversion fails.
	 *   If omitted, the error is only logged to the console, as configured with `consoleLogLevels`.
	 * @param options  extra options, if any
	 */
	convertJson(
		osmJson: string,
		onSuccess: (meshes: O2WMesh[]) => void,
		onError?: ((message: string) => void) | null,
		options?: O2WConvertOptions | null
	): void;

}


export interface O2WConvertOptions {
	/**
	 * Typed IDs of OSM elements, such as `"w123"`, `"r-1"` or `"n42"`. If this isn't empty, only objects
	 * created from these elements are output, along with their child objects and objects attached to them.
	 */
	filterIds?: string[];
}


/**
 * A triangle mesh with a single material.
 * Meshes are only created by {@link O2WConverter.convertJson}.
 *
 * Coordinates are in meters, with the X axis pointing east, Y up and Z north
 * (i.e. a left-handed coordinate system). The origin depends on the input data.
 */
export class O2WMesh {

	private constructor();

	name(): string;

	/** The name of the mesh's material in the configuration, e.g. `"BRICK"` */
	materialName(): string;

	/** Flat array of vertex coordinates: x, y and z of the first vertex, then of the second one, ... */
	positions(): Float32Array;

	/** Indices of the vertices of each triangle, three per triangle. */
	indices(): Int32Array;

	/** Flat array of vertex normals, with x, y and z for each vertex */
	normals(): Float32Array;

	/** Flat array of texture coordinates, with u and v for each vertex. v is 0 at the top of the texture. */
	uvs(): Float32Array;

	/**
	 * The material's sRGB color, with components from 0 to 1.
	 * If the mesh has a base color texture, the texture's color is multiplied with this color.
	 */
	color(): Float32Array;

	/**
	 * URL of the base color texture, if any.
	 */
	baseColorTexture(): string | null;

	/**
	 * URL of a texture whose alpha channel is the material's opacity, if the material combines
	 * the base color texture with a separate texture for that. Only its alpha channel is used,
	 * in place of the base color texture's alpha channel.
	 */
	opacityTexture(): string | null;

	/** URL of the normal map, if any. This is a tangent space normal map as in glTF 2.0. */
	normalTexture(): string | null;

	/** URL of a texture with ambient occlusion (red), roughness (green) and metalness (blue), if any. */
	ormTexture(): string | null;

	/** URL of the displacement (height) map, if any */
	displacementTexture(): string | null;

	/** Whether all of the mesh's textures should be clamped to their edges rather than repeated */
	clampTextures(): boolean;

	/**
	 * Whether the material has transparent areas.
	 * The opacity is the alpha channel of the {@link O2WMesh.opacityTexture} if there is one,
	 * otherwise that of the {@link O2WMesh.baseColorTexture}. If this is false, ignore these alpha channels.
	 */
	transparency(): boolean;

	/** Metadata about this mesh */
	metadata(): O2WMeshMetadata | null;

}


export interface O2WMeshMetadata {
	/**
	 * Typed IDs of the OSM elements the mesh was created from, from parent to child,
	 * e.g. `["w1", "w2"]` for a building `w1` and one of its parts `w2`.
	 * Missing if the mesh was merged from several elements' geometry, see the configuration property `keepOsmElements`.
	 */
	elements?: string[];
	/**
	 * The building levels the mesh belongs to, separated by semicolons (e.g. `"1"` or `"1;2"`).
	 * Only present if enabled with the configuration property `exportLevels`.
	 */
	level?: string;
}

