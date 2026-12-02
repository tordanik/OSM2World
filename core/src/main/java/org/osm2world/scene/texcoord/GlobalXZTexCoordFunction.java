package org.osm2world.scene.texcoord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import javax.annotation.Nullable;

import org.osm2world.math.Angle;
import org.osm2world.math.VectorXYZ;
import org.osm2world.math.VectorXZ;
import org.osm2world.math.shapes.LineSegmentXZ;
import org.osm2world.math.shapes.ShapeXZ;
import org.osm2world.scene.material.TextureDataDimensions;

/**
 * uses x and z vertex coords together with the texture's width and height
 * to place a texture. This function works for all geometries,
 * but steep inclines or even vertical walls produce odd-looking results.
 *
 * @param rotateAngle  optional angle by which the texture will be rotated in the plane
 */
public record GlobalXZTexCoordFunction(@Nullable Angle rotateAngle) implements TexCoordFunction {

	public GlobalXZTexCoordFunction() {
		this(null);
	}

	/** aligns rotation with the longest segment of a shape */
	public static GlobalXZTexCoordFunction alignedWith(ShapeXZ shape) {
		var longestSegment = Collections.max(shape.getSegments(),
				Comparator.comparingDouble(LineSegmentXZ::getLength));
		var angle = Angle.ofRadians(longestSegment.getDirection().angle());
		return new GlobalXZTexCoordFunction(angle);
	}

	@Override
	public List<VectorXZ> apply(TextureDataDimensions textureDimensions, List<VectorXYZ> vs) {

		List<VectorXZ> result = new ArrayList<>(vs.size());

		for (VectorXYZ v : vs) {
			if (rotateAngle != null) {
				v = v.rotateY(-rotateAngle.radians);
			}
			result.add(textureDimensions.applyPadding(new VectorXZ(
							v.x / textureDimensions.width(),
							v.z / textureDimensions.height())));
		}

		return result;

	}

}
