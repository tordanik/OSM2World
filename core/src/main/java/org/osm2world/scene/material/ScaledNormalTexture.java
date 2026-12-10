package org.osm2world.scene.material;

import java.awt.image.BufferedImage;
import java.util.Objects;

/**
 * a tangent-space normal map with a scale factor applied to the X and Y components of its normals.
 * This allows glTF's <code>normalTexture.scale</code> to be "baked" into the image, so that it works with all outputs.
 */
public class ScaledNormalTexture extends RuntimeTexture {

	public final TextureData normalTexture;
	public final double scale;

	private ScaledNormalTexture(TextureData normalTexture, double scale) {
		super(normalTexture.dimensions(), normalTexture.wrap, t -> normalTexture.coordFunction);
		this.normalTexture = normalTexture;
		this.scale = scale;
	}

	/**
	 * returns a normal texture with the scale applied.
	 * This is the original texture if the scale is 1.
	 */
	public static TextureData of(TextureData normalTexture, double scale) {
		if (scale == 1) {
			return normalTexture;
		} else {
			return new ScaledNormalTexture(normalTexture, scale);
		}
	}

	@Override
	public BufferedImage createBufferedImage() {

		BufferedImage image = normalTexture.getBufferedImage();
		boolean hasAlpha = image.getColorModel().hasAlpha();

		int width = image.getWidth();
		int height = image.getHeight();

		int[] pixels = image.getRGB(0, 0, width, height, null, 0, width);

		for (int i = 0; i < pixels.length; i++) {

			int argb = pixels[i];

			double x = (((argb >> 16) & 0xFF) / 255.0 * 2 - 1) * scale;
			double y = (((argb >> 8) & 0xFF) / 255.0 * 2 - 1) * scale;
			double z = ((argb & 0xFF) / 255.0 * 2 - 1);

			double length = Math.sqrt(x * x + y * y + z * z);
			if (length > 0) {
				x /= length;
				y /= length;
				z /= length;
			} else {
				x = 0;
				y = 0;
				z = 1;
			}

			pixels[i] = (argb & 0xFF000000) | (toChannel(x) << 16) | (toChannel(y) << 8) | toChannel(z);

		}

		var result = new BufferedImage(width, height,
				hasAlpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
		result.setRGB(0, 0, width, height, pixels, 0, width);
		return result;

	}

	private static int toChannel(double v) {
		return (int) Math.max(0, Math.min(255, Math.round((v + 1) / 2 * 255)));
	}

	@Override
	public String toString() {
		return "ScaledNormalTexture [" + normalTexture + ", scale " + scale + "]";
	}

	@Override
	public boolean equals(Object obj) {
		return obj instanceof ScaledNormalTexture other
				&& scale == other.scale
				&& normalTexture.equals(other.normalTexture);
	}

	@Override
	public int hashCode() {
		return Objects.hash(normalTexture, scale);
	}

}
