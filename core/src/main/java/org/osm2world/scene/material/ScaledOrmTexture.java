package org.osm2world.scene.material;

import java.awt.image.BufferedImage;
import java.util.Objects;

/**
 * an ORM (occlusion, roughness, metallic) texture with factors applied to its roughness and metallic channels.
 * This allows glTF's <code>roughnessFactor</code> and <code>metallicFactor</code> to be "baked" into the image,
 * so that they work with all outputs.
 */
public class ScaledOrmTexture extends RuntimeTexture {

	public final TextureData ormTexture;
	public final double roughnessFactor;
	public final double metallicFactor;

	private ScaledOrmTexture(TextureData ormTexture, double roughnessFactor, double metallicFactor) {
		super(ormTexture.dimensions(), ormTexture.wrap, t -> ormTexture.coordFunction);
		this.ormTexture = ormTexture;
		this.roughnessFactor = roughnessFactor;
		this.metallicFactor = metallicFactor;
	}

	/**
	 * returns an ORM texture with the factors applied.
	 * This is the original texture if both factors are 1.
	 */
	public static TextureData of(TextureData ormTexture, double roughnessFactor, double metallicFactor) {
		if (roughnessFactor == 1 && metallicFactor == 1) {
			return ormTexture;
		} else {
			return new ScaledOrmTexture(ormTexture, roughnessFactor, metallicFactor);
		}
	}

	@Override
	public BufferedImage createBufferedImage() {

		BufferedImage image = ormTexture.getBufferedImage();
		boolean hasAlpha = image.getColorModel().hasAlpha();

		int width = image.getWidth();
		int height = image.getHeight();

		int[] pixels = image.getRGB(0, 0, width, height, null, 0, width);

		for (int i = 0; i < pixels.length; i++) {
			int argb = pixels[i];
			int roughness = scaleChannel((argb >> 8) & 0xFF, roughnessFactor);
			int metallic = scaleChannel(argb & 0xFF, metallicFactor);
			pixels[i] = (argb & 0xFFFF0000) | (roughness << 8) | metallic;
		}

		var result = new BufferedImage(width, height,
				hasAlpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
		result.setRGB(0, 0, width, height, pixels, 0, width);
		return result;

	}

	private static int scaleChannel(int value, double factor) {
		return (int) Math.max(0, Math.min(255, Math.round(value * factor)));
	}

	@Override
	public String toString() {
		return "ScaledOrmTexture [" + ormTexture + ", roughness " + roughnessFactor + ", metallic " + metallicFactor + "]";
	}

	@Override
	public boolean equals(Object obj) {
		return obj instanceof ScaledOrmTexture other
				&& roughnessFactor == other.roughnessFactor
				&& metallicFactor == other.metallicFactor
				&& ormTexture.equals(other.ormTexture);
	}

	@Override
	public int hashCode() {
		return Objects.hash(ormTexture, roughnessFactor, metallicFactor);
	}

}
