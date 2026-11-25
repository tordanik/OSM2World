package org.osm2world.world.connectors;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;

import javax.annotation.Nullable;

import org.locationtech.jts.geom.PrecisionModel;
import org.osm2world.map_elevation.creation.EleCalculator;
import org.osm2world.math.Vector3D;
import org.osm2world.math.VectorXYZ;
import org.osm2world.math.VectorXZ;
import org.osm2world.world.data.WorldObject;

/**
 * A point which anchors a {@link WorldObject} in the world.
 * Connectors may connect to other connectors in the same location,
 * attach themselves to an {@link AttachmentSurface},
 * or simply be located on/above/below the ground.
 * <p>
 * Connectors start out with an initial location,
 * but may be moved both horizontally and vertically to properly attach to nearby objects,
 * and will often be moved again vertically to reflect terrain elevation.
 */
public class Connector {

	/**
	 * the precision used when comparing positions in {@link #connectsTo(Connector)}: coordinates are rounded to 1 mm.
	 * Geometry which is rounded to this precision model (such as the footprints of surface claims)
	 * therefore connects to connectors at the unrounded positions it was derived from.
	 */
	public static final PrecisionModel POSITION_PRECISION = new PrecisionModel(1000);

	/**
	 * Parameters for connectors which try to attach to an {@link AttachmentSurface}.
	 * This mechanism is used for many possible connections, such as traffic signs or waste baskets attaching to a pole,
	 * parking lots or roads attaching to a roof, furniture attaching to indoor floors, and many others.
	 *
	 * @param compatibleSurfaceTypes  acceptable surface types in order of preference
	 * @param changeXZ  whether the connector is allowed to be moved horizontally.
	 * This is sometimes desired (e.g. when attaching a traffic sign to a pole, where the two nodes tend to be some
	 * distance apart), and sometimes not (e.g. with indoor mapping, where connectors are only used to find the
	 * desired floor, i.e. vertical elevation).
	 * @param preferredHeight  preferred height above the surface's {@link AttachmentSurface#getBaseEleAt(VectorXZ)}
	 * @param requiredSurface  if not null, the connector only attaches to this surface.
	 */
	public record AttachmentProperties(
			List<String> compatibleSurfaceTypes,
			double preferredHeight,
			boolean changeXZ,
			Predicate<VectorXYZ> isAcceptableNormal,
			@Nullable AttachmentSurface requiredSurface
	) {

		public AttachmentProperties(List<String> compatibleSurfaceTypes, double preferredHeight, boolean changeXZ) {
			this(compatibleSurfaceTypes, preferredHeight, changeXZ, (v -> true));
		}

		public AttachmentProperties(List<String> compatibleSurfaceTypes, double preferredHeight, boolean changeXZ,
				Predicate<VectorXYZ> isAcceptableNormal) {
			this(compatibleSurfaceTypes, preferredHeight, changeXZ, isAcceptableNormal, null);
		}

		/** properties for a connector which attaches to a specific surface without moving horizontally */
		public static AttachmentProperties forSurface(String surfaceType, AttachmentSurface surface) {
			return new AttachmentProperties(List.of(surfaceType), 0, false, (v -> true), surface);
		}

		/** default value for {@link #maxDistanceXZ()} */
		private static final double DEFAULT_MAX_DISTANCE_XZ = 10;

		/**
		 * default value for {@link #maxDistanceXZ()} on connectors that are not supposed to be moved horizontally.
		 * Still allows for small horizontal movement in case of slight position errors.
		 */
		private static final double DEFAULT_IMMOBILE_MAX_DISTANCE_XZ = 0.01;

		/**
		 * the maximum horizontal distance a surface can be from the initial position and still allow attachment.
		 * May be set to 0 (or close to it) when only vertical movement is desired.
		 */
		public double maxDistanceXZ() {
			return changeXZ ? DEFAULT_MAX_DISTANCE_XZ : DEFAULT_IMMOBILE_MAX_DISTANCE_XZ;
		}

	}

	public final VectorXZ pos;
	public final VectorXYZ originalPos;

	/**
	 * indicates whether this connector should be connected to the terrain,
	 * or is instead above or below the terrain
	 */
	public final GroundState groundState;

	/** attachment information, null if the connector should not try to attach to {@link AttachmentSurface}s */
	public final @Nullable AttachmentProperties attachmentProperties;

	/** the object that has created this connector */
	public final @Nullable WorldObject object;

	/**
	 * objects identifying what this connector belongs to, such as a MapNode or a surface.
	 * Connectors at the same position connect if they share at least one reference, see {@link #connectsTo(Connector)}.
	 * Contains no nulls or duplicates (by identity), may be empty.
	 */
	public final List<Object> references;

	/** {@link #pos} rounded to {@link #POSITION_PRECISION}, used to decide whether connectors are at the same position */
	public final VectorXZ roundedPos;

	/** the current position of this connector, which is changed from {@link #originalPos} by various calculations */
	private VectorXYZ posXYZ;

	/** the terrain elevation at this connector's position, NaN if it has not been set yet */
	private double terrainEle = Double.NaN;

	private AttachmentSurface attachedSurface = null;
	private VectorXYZ attachedSurfaceNormal = null;

	/**
	 * creates a connector at the given coordinates.
	 * @param pos          final value for {@link #pos}; != null
	 * @param reference    the only element of {@link #references}; null for none
	 * @param groundState  final value for {@link #groundState}
	 */
	public Connector(VectorXZ pos, @Nullable Object reference, GroundState groundState) {
		this(pos, reference, groundState, null, null);
	}

	/**
	 * creates a connector with attachment information.
	 * @param reference  the only element of {@link #references}; null for none
	 */
	public Connector(Vector3D originalPos, @Nullable Object reference, GroundState groundState,
			@Nullable AttachmentProperties attachmentProperties, @Nullable WorldObject object) {
		this(originalPos, reference == null ? List.of() : List.of(reference), groundState,
				attachmentProperties, object);
	}

	/**
	 * creates a connector with any number of references.
	 * @param references  the {@link #references}; nulls and duplicates are ignored
	 */
	public static Connector withReferences(Vector3D originalPos, Collection<?> references, GroundState groundState,
			@Nullable AttachmentProperties attachmentProperties, @Nullable WorldObject object) {
		return new Connector(originalPos, references, groundState, attachmentProperties, object);
	}

	/**
	 * private so that a null reference passed to the public constructors can't select this overload,
	 * use {@link #withReferences(Vector3D, Collection, GroundState, AttachmentProperties, WorldObject)} instead
	 */
	private Connector(Vector3D originalPos, Collection<?> references, GroundState groundState,
			@Nullable AttachmentProperties attachmentProperties, @Nullable WorldObject object) {
		this.pos = originalPos.xz();
		this.roundedPos = roundPos(pos);
		this.originalPos = originalPos instanceof VectorXYZ vXYZ ? vXYZ : originalPos.xz().xyz(0);
		this.posXYZ = this.originalPos;
		this.groundState = groundState;
		this.attachmentProperties = attachmentProperties;
		this.object = object;
		this.references = distinctNonNull(references);
	}

	/**
	 * assigns the elevation that has been calculated for this connector.
	 * Only for use by an {@link EleCalculator} and related classes.
	 */
	public void setPosXYZ(VectorXYZ posXYZ) {
		this.posXYZ = posXYZ;
	}

	/**
	 * sets the terrain elevation at this connector's position.
	 * This is done before any other elevation calculations and does not change the connector's position.
	 */
	public void setTerrainEle(double terrainEle) {
		this.terrainEle = terrainEle;
	}

	/**
	 * returns the terrain elevation at this connector's position.
	 * Unlike {@link #getPosXYZ()}, this is not changed by elevation calculations.
	 *
	 * @return  the terrain elevation, or NaN if it has not been set yet
	 */
	public double getTerrainEle() {
		return terrainEle;
	}

	/**
	 * returns the 3d position.
	 * Starts out at {@link #originalPos}, but changes over the lifetime of an {@link Connector}.
	 */
	public VectorXYZ getPosXYZ() {
		return posXYZ;
	}

	/**
	 * Attach this connector to a surface. Must only be called once.
	 */
	public void attach(AttachmentSurface surface, VectorXYZ attachedPos, VectorXYZ attachedSurfaceNormal) {

		if (attachmentProperties == null) {
			throw new IllegalStateException("this connector is not intended for attachment");
		} else if (isAttached()) {
			throw new IllegalStateException("this connector has already been attached");
		} else if (attachedPos.distanceToXZ(originalPos) > attachmentProperties.maxDistanceXZ() + 0.001) {
			throw new IllegalArgumentException("this connector must not be moved horizontally more than "
					+ attachmentProperties.maxDistanceXZ());
		}

		this.setPosXYZ(attachedPos);

		this.attachedSurface = surface;
		this.attachedSurfaceNormal = attachedSurfaceNormal;

		attachedSurface.addAttachedConnector(this);

	}

	public boolean isAttached() {
		return attachedSurface != null;
	}

	public AttachmentSurface getAttachedSurface() {
		if (!isAttached()) throw new IllegalStateException("this connector is not attached to a surface");
		return attachedSurface;
	}

	public VectorXYZ getAttachedSurfaceNormal() {
		if (!isAttached()) throw new IllegalStateException("this connector is not attached to a surface");
		return attachedSurfaceNormal;
	}

	/** returns whether {@link #references} contains the object (compared by identity) */
	public boolean hasReference(Object reference) {
		for (Object r : references) {
			if (r == reference) return true;
		}
		return false;
	}

	/**
	 * returns true if this connector is to be joined with the other one.
	 * This is the case if both are at the same position (rounded to {@link #POSITION_PRECISION})
	 * and share at least one of their {@link #references}.
	 * Attachment through {@link #attachmentProperties} is a separate mechanism which disables this type of connection.
	 */
	public boolean connectsTo(Connector other) {
		return roundedPos.equals(other.roundedPos)
				&& !isAttached() && !other.isAttached()
				&& references.stream().anyMatch(other::hasReference);
	}

	@Override
	public String toString() {
		return String.format("(%s, %s, %s, %s)", originalPos, references, groundState, attachmentProperties);
	}

	/** rounds a position to {@link #POSITION_PRECISION} */
	public static VectorXZ roundPos(VectorXZ pos) {
		return new VectorXZ(POSITION_PRECISION.makePrecise(pos.x), POSITION_PRECISION.makePrecise(pos.z));
	}

	private static List<Object> distinctNonNull(Collection<?> references) {
		if (references.size() == 1 && references.iterator().next() != null) {
			return List.of(references.iterator().next());
		}
		List<Object> result = new ArrayList<>(references.size());
		for (Object r : references) {
			if (r != null && result.stream().noneMatch(it -> it == r)) {
				result.add(r);
			}
		}
		return List.copyOf(result);
	}

}
